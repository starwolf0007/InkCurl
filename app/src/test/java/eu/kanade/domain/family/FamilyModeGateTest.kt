package eu.kanade.domain.family

import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.family.FamilyModePreferences
import tachiyomi.domain.family.SourceClassification
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.updates.model.UpdatesWithRelations
import java.util.Date

/**
 * The gate's history filtering used to resolve every distinct title with its
 * own database lookup. These tests pin the batched data path: one set query
 * per filter call, no per-title lookups, and unchanged fail-closed behaviour
 * for every caller (Library rail, History, Get New Stories, Thumb Deck
 * Resume, reading stats, Updates).
 */
class FamilyModeGateTest {

    /** A [MangaRepository] mock that counts single vs batch lookups. */
    private class CountingRepository(private val mangas: Map<Long, Manga>) {
        var byIdCalls = 0
            private set
        var batchCalls = 0
            private set
        val batchRequests = mutableListOf<List<Long>>()
        var batchFailure: Throwable? = null

        val repository: MangaRepository = mockk {
            coEvery { getMangaById(any()) } answers {
                byIdCalls++
                mangas[firstArg()] ?: throw IllegalStateException("No manga for id ${firstArg<Long>()}")
            }
            coEvery { getMangasByIds(any()) } answers {
                batchCalls++
                batchFailure?.let { throw it }
                val ids = firstArg<List<Long>>()
                batchRequests += ids
                ids.mapNotNull { mangas[it] }
            }
        }
    }

    private class Fixture(
        mangas: Map<Long, Manga>,
        approvedSourceIds: Set<Long> = emptySet(),
        approvedTitleIds: Set<Long> = emptySet(),
        gatedProfileIds: Set<String> = emptySet(),
        initialProfileId: String = ReaderProfile.DEFAULT_PROFILE_ID,
    ) {
        val store = FlowPreferenceStore()
        val preferences = FamilyModePreferences(store)
        val counting = CountingRepository(mangas)
        val activeProfileId = MutableStateFlow(initialProfileId)
        val extensions = MutableStateFlow(listOf(loadedExtension(SAFE_SOURCE_ID)))
        val gate: FamilyModeGate

        init {
            preferences.enabled.set(true)
            preferences.approvedSourceIds.set(approvedSourceIds)
            preferences.approvedTitleIds.set(approvedTitleIds)
            preferences.gatedProfileIds.set(gatedProfileIds)
            val extensionManager = mockk<ExtensionManager> {
                every { loadedExtensionsFlow } returns extensions
            }
            val profileStore = mockk<ReaderProfileStore> {
                every { activeProfileIdFlow } returns activeProfileId
            }
            gate = FamilyModeGate(preferences, extensionManager, GetManga(counting.repository), profileStore)
        }

        /** The gate's snapshot is assembled on a background scope; wait for it. */
        suspend fun awaitClassifications() {
            withTimeout(5_000) {
                while (gate.classificationOf(SAFE_SOURCE_ID) != SourceClassification.SAFE) {
                    delay(10)
                }
            }
        }
    }

    @Test
    fun `approved source without metadata stays visible in Library and History until revoked`(): Unit = runBlocking {
        val unrated = manga(1L, SAFE_SOURCE_ID).copy(genre = null, description = null)
        val fixture = Fixture(
            mangas = mapOf(1L to unrated),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()
        fixture.gate.filterVisible(listOf(unrated)) shouldBe listOf(unrated)
        fixture.gate.filterHistory(listOf(entry(1L, 11L))).map { it.mangaId } shouldBe listOf(1L)
        fixture.preferences.approvedSourceIds.set(emptySet())
        withTimeout(5_000) {
            while (fixture.gate.current().config.approvedSourceIds.isNotEmpty()) delay(10)
        }
        fixture.gate.filterVisible(listOf(unrated)) shouldBe emptyList()
        fixture.gate.filterHistory(listOf(entry(1L, 11L))) shouldBe emptyList()
    }

    @Test
    fun `filterHistory resolves every title with one batch query and no per-title lookups`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(1L to manga(1L, SAFE_SOURCE_ID), 2L to manga(2L, SAFE_SOURCE_ID)),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()

        val entries = listOf(entry(1L, 11L), entry(2L, 21L), entry(1L, 12L))
        val result = fixture.gate.filterHistory(entries)

        result shouldBe entries
        fixture.counting.batchCalls shouldBe 1
        fixture.counting.byIdCalls shouldBe 0
        fixture.counting.batchRequests.single().toSet() shouldBe setOf(1L, 2L)
    }

    @Test
    fun `blocked titles never appear and visible order is preserved`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(
                1L to manga(1L, SAFE_SOURCE_ID),
                2L to manga(2L, SAFE_SOURCE_ID),
                3L to manga(3L, OTHER_SOURCE_ID),
            ),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()

        // Title 3 sits on an unapproved, unclassified source: hidden.
        val entries = listOf(entry(3L, 31L), entry(1L, 11L), entry(2L, 21L))
        val result = fixture.gate.filterHistory(entries)

        result.map { it.mangaId } shouldBe listOf(1L, 2L)
    }

    @Test
    fun `unresolvable titles drop fail-closed`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(1L to manga(1L, SAFE_SOURCE_ID)),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()

        // Title 99 is not in the repository at all.
        val result = fixture.gate.filterHistory(listOf(entry(99L, 991L), entry(1L, 11L)))

        result.map { it.mangaId } shouldBe listOf(1L)
    }

    @Test
    fun `a failed batch resolution drops everything fail-closed`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(1L to manga(1L, SAFE_SOURCE_ID)),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()
        fixture.counting.batchFailure = IllegalStateException("database gone")

        val result = fixture.gate.filterHistory(listOf(entry(1L, 11L)))

        result shouldBe emptyList()
    }

    @Test
    fun `disabled gate returns entries untouched and never queries`(): Unit = runBlocking {
        val fixture = Fixture(mangas = emptyMap())
        fixture.preferences.enabled.set(false)
        // The snapshot is assembled on a background scope; wait until the
        // disabled state is what the gate actually sees.
        withTimeout(5_000) {
            while (fixture.gate.isEnabled()) {
                delay(10)
            }
        }

        val entries = listOf(entry(1L, 11L), entry(2L, 21L))
        val result = fixture.gate.filterHistory(entries)

        result shouldBe entries
        fixture.counting.batchCalls shouldBe 0
        fixture.counting.byIdCalls shouldBe 0
    }

    @Test
    fun `a policy change re-filters live`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(1L to manga(1L, SAFE_SOURCE_ID)),
            approvedSourceIds = emptySet(),
        )
        fixture.awaitClassifications()

        // Source not yet approved: the title is hidden.
        fixture.gate.filterHistory(listOf(entry(1L, 11L))) shouldBe emptyList()

        // Parent approves the source mid-session; the same gate re-filters
        // without being rebuilt (this is what keeps the rail flash-free).
        fixture.preferences.approvedSourceIds.set(setOf(SAFE_SOURCE_ID))
        withTimeout(5_000) {
            while (SAFE_SOURCE_ID !in fixture.gate.current().config.approvedSourceIds) {
                delay(10)
            }
        }
        fixture.gate.filterHistory(listOf(entry(1L, 11L))).map { it.mangaId } shouldBe listOf(1L)
    }

    @Test
    fun `filterUpdates uses the same batched fail-closed path`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(
                1L to manga(1L, SAFE_SOURCE_ID),
                3L to manga(3L, OTHER_SOURCE_ID),
            ),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
        )
        fixture.awaitClassifications()

        val result = fixture.gate.filterUpdates(listOf(update(3L), update(1L), update(99L)))

        result.map { it.mangaId } shouldBe listOf(1L)
        fixture.counting.batchCalls shouldBe 1
        fixture.counting.byIdCalls shouldBe 0
    }

    @Test
    fun `profile scoping gates only gated profiles and reacts live on profile switch`(): Unit = runBlocking {
        val fixture = Fixture(
            mangas = mapOf(
                1L to manga(1L, SAFE_SOURCE_ID),
                3L to manga(3L, OTHER_SOURCE_ID),
            ),
            approvedSourceIds = setOf(SAFE_SOURCE_ID),
            gatedProfileIds = setOf(PATRICK_PROFILE_ID),
            initialProfileId = ReaderProfile.DEFAULT_PROFILE_ID,
        )
        fixture.awaitClassifications()

        // Bryan's profile (default) is ungated: all titles and history entries pass through.
        fixture.gate.isEnabled() shouldBe false
        fixture.gate.isVisible(manga(3L, OTHER_SOURCE_ID)) shouldBe true
        val entries = listOf(entry(1L, 11L), entry(3L, 31L))
        fixture.gate.filterHistory(entries).map { it.mangaId } shouldBe listOf(1L, 3L)

        // Switch to Patrick's profile: gate activates reactively and hides unapproved title 3.
        fixture.activeProfileId.value = PATRICK_PROFILE_ID
        withTimeout(5_000) {
            while (!fixture.gate.isEnabled()) {
                delay(10)
            }
        }
        fixture.gate.isVisible(manga(3L, OTHER_SOURCE_ID)) shouldBe false
        fixture.gate.filterHistory(entries).map { it.mangaId } shouldBe listOf(1L)

        // Switch back to Bryan's profile: ungated again.
        fixture.activeProfileId.value = ReaderProfile.DEFAULT_PROFILE_ID
        withTimeout(5_000) {
            while (fixture.gate.isEnabled()) {
                delay(10)
            }
        }
        fixture.gate.filterHistory(entries).map { it.mangaId } shouldBe listOf(1L, 3L)
    }

    @Test
    fun `unresolved profile stays gated and captured child policy cannot become parent policy`(): Unit = runBlocking {
        val hidden = manga(3L, OTHER_SOURCE_ID)
        val fixture = Fixture(
            mangas = mapOf(3L to hidden),
            gatedProfileIds = setOf(PATRICK_PROFILE_ID),
            initialProfileId = FamilyModePreferences.UNRESOLVED_PROFILE_ID,
        )
        fixture.gate.isEnabled() shouldBe true
        fixture.gate.isVisible(hidden) shouldBe false
        val policy = fixture.gate.snapshotForProfile(PATRICK_PROFILE_ID)
        fixture.activeProfileId.value = ReaderProfile.DEFAULT_PROFILE_ID
        fixture.gate.isVisible(hidden) shouldBe true
        fixture.gate.isVisibleForSnapshot(hidden, policy) shouldBe false
        fixture.gate.snapshotForProfile(PATRICK_PROFILE_ID).config.enabled shouldBe true
    }

    @Test
    fun `approvedTitleIds lets an individually approved network title appear in Library and History`(): Unit = runBlocking {
        val approvedManga = manga(3L, OTHER_SOURCE_ID)
        val unapprovedManga = manga(4L, OTHER_SOURCE_ID)
        val fixture = Fixture(
            mangas = mapOf(
                3L to approvedManga,
                4L to unapprovedManga,
            ),
            approvedSourceIds = emptySet(),
            approvedTitleIds = setOf(3L),
            gatedProfileIds = setOf(PATRICK_PROFILE_ID),
            initialProfileId = PATRICK_PROFILE_ID,
        )
        fixture.awaitClassifications()

        fixture.gate.isEnabled() shouldBe true
        // The approved title has an unresolved source until it is loaded.
        fixture.gate.isVisible(approvedManga) shouldBe false
        fixture.gate.filterHistory(listOf(entry(3L, 31L))) shouldBe emptyList()
        fixture.extensions.value = listOf(loadedExtension(SAFE_SOURCE_ID), loadedExtension(OTHER_SOURCE_ID))
        withTimeout(5_000) {
            while (fixture.gate.classificationOf(OTHER_SOURCE_ID) != SourceClassification.SAFE) {
                delay(10)
            }
        }
        fixture.gate.isVisible(approvedManga) shouldBe true
        fixture.gate.isVisible(unapprovedManga) shouldBe false
        fixture.gate.filterHistory(listOf(entry(3L, 31L), entry(4L, 41L))).map { it.mangaId } shouldBe listOf(3L)

        // Parent keyword block still beats approvedTitleIds.
        fixture.preferences.blockedKeywords.set(setOf("Title 3"))
        withTimeout(5_000) {
            while (fixture.gate.isVisible(approvedManga)) {
                delay(10)
            }
        }
        fixture.gate.filterHistory(listOf(entry(3L, 31L), entry(4L, 41L))) shouldBe emptyList()
    }
}

/** A [PreferenceStore] whose preferences emit live changes, for gate tests. */
private class FlowPreferenceStore : PreferenceStore {

    private val flows = mutableMapOf<String, MutableStateFlow<Any?>>()

    private fun flowFor(key: String): MutableStateFlow<Any?> = flows.getOrPut(key) { MutableStateFlow(null) }

    private inner class FlowPref<T>(
        private val key: String,
        private val default: T,
        private val read: (Any?) -> T,
        private val write: (T) -> Any?,
    ) : Preference<T> {
        override fun key(): String = key
        override fun get(): T = read(flowFor(key).value)
        override fun set(value: T) {
            flowFor(key).value = write(value)
        }
        override fun isSet(): Boolean = flowFor(key).value != null
        override fun delete() {
            flowFor(key).value = null
        }
        override fun defaultValue(): T = default
        override fun changes(): Flow<T> = flowFor(key).map { read(it) }.distinctUntilChanged()
        override fun stateIn(scope: CoroutineScope): StateFlow<T> = MutableStateFlow(get())
    }

    override fun getString(key: String, defaultValue: String): Preference<String> =
        FlowPref(key, defaultValue, { it as? String ?: defaultValue }, { it })

    override fun getLong(key: String, defaultValue: Long): Preference<Long> =
        FlowPref(key, defaultValue, { it as? Long ?: defaultValue }, { it })

    override fun getInt(key: String, defaultValue: Int): Preference<Int> =
        FlowPref(key, defaultValue, { it as? Int ?: defaultValue }, { it })

    override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
        FlowPref(key, defaultValue, { it as? Float ?: defaultValue }, { it })

    override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
        FlowPref(key, defaultValue, { it as? Boolean ?: defaultValue }, { it })

    override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
        FlowPref(
            key,
            defaultValue,
            { raw -> (raw as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue },
            { it },
        )

    override fun <T> getObjectFromString(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): Preference<T> = FlowPref(
        key,
        defaultValue,
        { raw ->
            when (raw) {
                null -> defaultValue
                is String -> deserializer(raw)
                else -> throw ClassCastException("stored ${raw::class} is not a String")
            }
        },
        { serializer(it) },
    )

    override fun <T> getObjectFromInt(
        key: String,
        defaultValue: T,
        serializer: (T) -> Int,
        deserializer: (Int) -> T,
    ): Preference<T> = FlowPref(
        key,
        defaultValue,
        { raw -> (raw as? Int)?.let(deserializer) ?: defaultValue },
        { serializer(it) },
    )

    override fun <T> getObjectSetFromStringSet(
        key: String,
        defaultValue: Set<T>,
        serializer: (T) -> String,
        deserializer: (String) -> T?,
    ): Preference<Set<T>> = FlowPref(
        key,
        defaultValue,
        { raw ->
            (raw as? Set<*>)?.filterIsInstance<String>()?.mapNotNull(deserializer)?.toSet()
                ?: defaultValue
        },
        { value -> value.map(serializer).toSet() },
    )

    override fun getAll(): Map<String, *> = flows.mapValues { it.value.value }
}

private const val SAFE_SOURCE_ID = 100L
private const val OTHER_SOURCE_ID = 200L
private const val PATRICK_PROFILE_ID = "profile_patrick"

private fun manga(id: Long, sourceId: Long): Manga = Manga.create().copy(
    id = id,
    source = sourceId,
    title = "Title $id",
    genre = listOf("Action"),
    description = "A description",
)

private fun entry(mangaId: Long, chapterId: Long): HistoryWithRelations = HistoryWithRelations(
    id = chapterId,
    chapterId = chapterId,
    mangaId = mangaId,
    title = "Title $mangaId",
    chapterNumber = 1.0,
    readAt = Date(1_700_000_000_000L + chapterId),
    readDuration = 0L,
    coverData = MangaCover(
        mangaId = mangaId,
        sourceId = 1L,
        isMangaFavorite = true,
        url = "",
        lastModified = 0L,
    ),
)

private fun update(mangaId: Long): UpdatesWithRelations = UpdatesWithRelations(
    mangaId = mangaId,
    mangaTitle = "Title $mangaId",
    chapterId = mangaId * 10,
    chapterName = "Chapter 1",
    scanlator = null,
    chapterUrl = "",
    read = false,
    bookmark = false,
    lastPageRead = 0L,
    sourceId = SAFE_SOURCE_ID,
    dateFetch = 0L,
    coverData = MangaCover(
        mangaId = mangaId,
        sourceId = 1L,
        isMangaFavorite = true,
        url = "",
        lastModified = 0L,
    ),
)

private fun loadedExtension(sourceId: Long): Extension.Loaded = Extension.Loaded(
    name = "Test extension",
    pkgName = "eu.test.extension",
    versionName = "1.0",
    versionCode = 1,
    libVersion = 1.0,
    lang = "en",
    contentWarning = ContentWarning.SAFE,
    isShared = false,
    signatures = emptyList(),
    pkgFactory = null,
    sources = listOf(StubSource(id = sourceId, lang = "en", name = "Test source")),
    icon = null,
)
