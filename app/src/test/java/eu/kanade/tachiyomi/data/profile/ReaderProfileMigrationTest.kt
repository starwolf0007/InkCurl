package eu.kanade.tachiyomi.data.profile

import android.util.AtomicFile
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import eu.kanade.tachiyomi.ui.stats.StatsViewModel
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.family.FamilyModePreferences
import tachiyomi.domain.manga.interactor.GetLibraryManga
import java.io.File
import java.io.IOException

class ReaderProfileMigrationTest {

    @TempDir
    lateinit var directory: File
    private val baseFile get() = File(directory, "reader_profile_v1.json")
    private val prefs = FamilyModePreferences(InMemoryPreferenceStore())

    @Test
    fun `legacy identity is persisted before selecting gated profile`() = runTest {
        baseFile.writeText("""{"displayName":"Reader","avatar":"book","totalXp":42,"future":"preserve"}""")
        prefs.enabled.set(true)
        val store = store()
        val profile = store.readAll().activeProfile
        val persistedBeforeGate = baseFile.readText()
        prefs.gatedProfileIds.set(setOf(profile.id))
        val reopened = store().readAll().activeProfile

        reopened shouldBe profile
        reopened.totalXp shouldBe 42L
        val saved = Json.parseToJsonElement(persistedBeforeGate) as JsonObject
        saved.containsKey("profiles") shouldBe true
        saved["future"].toString() shouldBe "\"preserve\""
        prefs.isEffectiveForProfile(reopened.id) shouldBe true
    }

    @Test
    fun `missing document is persisted before selecting gated profile`() = runTest {
        prefs.enabled.set(true)
        val profile = store().readAll().activeProfile
        val persistedBeforeGate = baseFile.exists()
        prefs.gatedProfileIds.set(setOf(profile.id))
        store().readAll().activeProfile shouldBe profile
        persistedBeforeGate shouldBe true
        prefs.isEffectiveForProfile(profile.id) shouldBe true
    }

    @Test
    fun `already locked legacy single gated identity can recover without ungating`() = runTest {
        baseFile.writeText("""{"displayName":"Reader","totalXp":42}""")
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf(ReaderProfile.DEFAULT_PROFILE_ID))
        val store = store()
        val profile = store.readAll().activeProfile
        profile.totalXp shouldBe 42L
        prefs.isEffectiveForProfile(profile.id) shouldBe true
        (Json.parseToJsonElement(baseFile.readText()) as JsonObject).containsKey("profiles") shouldBe true
    }

    @Test
    fun `already locked missing document with sole default gate stays gated`() = runTest {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf(ReaderProfile.DEFAULT_PROFILE_ID))
        val store = store()
        val profile = store.readAll().activeProfile
        prefs.isEffectiveForProfile(profile.id) shouldBe true
        baseFile.exists() shouldBe true
        store().readAll().activeProfile shouldBe profile
    }

    @Test
    fun `missing file with unrelated gated profile remains unresolved`() = runTest {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf("child"))
        val store = store()
        runCatching { store.readAll() }.isFailure shouldBe true
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        baseFile.exists() shouldBe false
    }

    @Test
    fun `malformed identity is never overwritten`() = runTest {
        baseFile.writeText("""{"profiles":[{"id":"child"}],"activeProfileId":"missing"}""")
        val original = baseFile.readText()
        prefs.enabled.set(true)
        val store = store()
        runCatching { store.readAll() }.isFailure shouldBe true
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        baseFile.readText() shouldBe original
    }

    @Test
    fun `editor gate mutation commits identity even without a previous read`() = runTest {
        prefs.enabled.set(true)
        val store = store()
        val defaultId = ReaderProfile.DEFAULT_PROFILE_ID
        store.setProfileGated(defaultId, true)
        prefs.gatedProfileIds.get() shouldBe setOf(defaultId)
        baseFile.exists() shouldBe true
        store().readAll().activeProfileId shouldBe defaultId
        prefs.isEffectiveForProfile(defaultId) shouldBe true
    }

    @Test
    fun `failed migration cannot publish gated IDs`() = runTest {
        prefs.enabled.set(true)
        val store = store(failMigration = true)
        runCatching { store.setProfileGated(ReaderProfile.DEFAULT_PROFILE_ID, true) }.isFailure shouldBe true
        prefs.gatedProfileIds.get() shouldBe emptySet<String>()
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        baseFile.exists() shouldBe false
    }

    @Test
    fun `disabled gate with unrelated missing identity cannot become ungated on re-enable`() = runTest {
        prefs.gatedProfileIds.set(setOf("child"))
        val store = store()
        runCatching { store.readAll() }.isFailure shouldBe true
        baseFile.exists() shouldBe false
        prefs.enabled.set(true)
        prefs.isEffectiveForProfile(store.activeProfileIdFlow.value) shouldBe true
    }

    @Test
    fun `stats with disabled gate and unrelated missing identity shows recoverable state`(): Unit = runBlocking {
        prefs.enabled.set(false)
        prefs.gatedProfileIds.set(setOf("child"))
        val store = store()
        assertStatsProfileUnavailable(store)
        baseFile.exists() shouldBe false
        prefs.gatedProfileIds.get() shouldBe setOf("child")
        prefs.enabled.set(true)
        prefs.isEffectiveForProfile(store.activeProfileIdFlow.value) shouldBe true
    }

    @Test
    fun `stats with failed migration write shows recoverable state`(): Unit = runBlocking {
        val store = store(failMigration = true)
        assertStatsProfileUnavailable(store)
        baseFile.exists() shouldBe false
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
    }

    private suspend fun assertStatsProfileUnavailable(store: ReaderProfileStore) {
        val library = mockk<GetLibraryManga>()
        val viewModel = StatsViewModel(
            downloadManager = mockk(),
            getLibraryManga = library,
            getTotalReadDuration = mockk(),
            getHistory = mockk(),
            getTracks = mockk(),
            preferences = mockk(),
            trackerManager = mockk(),
            familyModeGate = mockk(),
            profileStore = store,
        )
        withTimeout(5_000) {
            viewModel.state.first { it != StatsScreenState.Loading }
        } shouldBe StatsScreenState.ProfileUnavailable
        coVerify(exactly = 0) { library.await() }
    }

    private fun store(failMigration: Boolean = false): ReaderProfileStore {
        val staged = File(directory, "profile.staged")
        val file = mockk<AtomicFile> {
            every { baseFile } returns this@ReaderProfileMigrationTest.baseFile
            every { readFully() } answers { this@ReaderProfileMigrationTest.baseFile.readBytes() }
            every { startWrite() } answers {
                if (failMigration) throw IOException("migration failed")
                staged.outputStream()
            }
            every { finishWrite(any()) } answers {
                firstArg<java.io.FileOutputStream>().close()
                if (!staged.renameTo(this@ReaderProfileMigrationTest.baseFile)) throw IOException("commit failed")
            }
            every { failWrite(any()) } answers {
                firstArg<java.io.FileOutputStream>().close()
                staged.delete()
                Unit
            }
        }
        return ReaderProfileStore(file, File(directory, "avatars"), prefs)
    }
}
