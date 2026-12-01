package eu.kanade.domain.keep

import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.KeepBehavior
import tachiyomi.domain.library.service.KeepPreferences
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga

class KeepDownloadsTest {

    private fun createSubject(
        store: PreferenceStore = TestPreferenceStore(),
        getManga: GetManga = mockk(),
        getChaptersByMangaId: GetChaptersByMangaId = mockk(),
        downloadManager: DownloadManager = mockk(relaxed = true),
        downloadCache: DownloadCache = mockk(),
    ): Triple<KeepDownloads, KeepPreferences, DownloadPreferences> {
        val keepPrefs = KeepPreferences(store)
        val downloadPrefs = DownloadPreferences(store)
        val subject = KeepDownloads(
            getManga = getManga,
            getChaptersByMangaId = getChaptersByMangaId,
            downloadManager = downloadManager,
            downloadCache = downloadCache,
            keepPreferences = keepPrefs,
            downloadPreferences = downloadPrefs,
        )
        return Triple(subject, keepPrefs, downloadPrefs)
    }

    @Test
    fun recordChoiceRememberedDefaultSyncsExistingDownloadNewChaptersAndClearsOverride() {
        val (subject, keepPrefs, downloadPrefs) = createSubject()
        keepPrefs.setOverride(42L, KeepBehavior.DOWNLOAD_ALL)

        subject.recordChoice(42L, KeepBehavior.DOWNLOAD_NEXT, rememberDefault = true)

        assertEquals(KeepBehavior.DOWNLOAD_NEXT, keepPrefs.defaultBehavior())
        assertNull(keepPrefs.overrideFor(42L))
        assertTrue(downloadPrefs.downloadNewChapters.get())

        subject.recordChoice(42L, KeepBehavior.JUST_KEEP, rememberDefault = true)

        assertEquals(KeepBehavior.JUST_KEEP, keepPrefs.defaultBehavior())
        assertFalse(downloadPrefs.downloadNewChapters.get())
    }

    @Test
    fun recordChoicePerTitleWritesOverrideWithoutTouchingGlobalAutoDownload() {
        val (subject, keepPrefs, downloadPrefs) = createSubject()
        downloadPrefs.downloadNewChapters.set(false)

        subject.recordChoice(7L, KeepBehavior.DOWNLOAD_ALL, rememberDefault = false)

        assertNull(keepPrefs.defaultBehavior())
        assertEquals(KeepBehavior.DOWNLOAD_ALL, keepPrefs.overrideFor(7L))
        assertEquals(KeepBehavior.DOWNLOAD_ALL, keepPrefs.behaviorFor(7L))
        assertFalse(downloadPrefs.downloadNewChapters.get())
    }

    @Test
    fun downloadForBehaviorEnqueuesExpectedUnreadNonDownloadedChapters() = runTest {
        val manga = Manga.create().copy(id = 10L, source = 1L, title = "Sample Series")
        val chapters = (1..8).map { num ->
            Chapter.create().copy(
                id = num.toLong(),
                mangaId = 10L,
                sourceOrder = (9 - num).toLong(),
                url = "/ch/$num",
                name = "Ch. $num",
                chapterNumber = num.toDouble(),
                read = num == 1, // Ch. 1 already read
            )
        }

        val getManga = mockk<GetManga>()
        val getChapters = mockk<GetChaptersByMangaId>()
        val downloadManager = mockk<DownloadManager>(relaxed = true)
        val downloadCache = mockk<DownloadCache>()

        coEvery { getManga.await(10L) } returns manga
        coEvery { getChapters.await(10L, applyScanlatorFilter = true) } returns chapters
        // Ch. 2 already downloaded
        every { downloadCache.isChapterDownloaded(any(), any(), any(), any(), any()) } answers {
            arg<String>(2) == "/ch/2"
        }

        val (subject, _, _) = createSubject(
            getManga = getManga,
            getChaptersByMangaId = getChapters,
            downloadManager = downloadManager,
            downloadCache = downloadCache,
        )

        // JUST_KEEP must not enqueue anything
        subject.downloadForBehavior(10L, KeepBehavior.JUST_KEEP)
        coVerify(exactly = 0) { downloadManager.downloadChapters(any(), any()) }

        // DOWNLOAD_NEXT takes the next 5 unread, non-downloaded chapters (3, 4, 5, 6, 7)
        subject.downloadForBehavior(10L, KeepBehavior.DOWNLOAD_NEXT)
        coVerify(exactly = 1) {
            downloadManager.downloadChapters(
                manga,
                match { list -> list.map { it.id } == listOf(3L, 4L, 5L, 6L, 7L) },
            )
        }

        // DOWNLOAD_ALL enqueues every unread, non-downloaded chapter (3..8)
        subject.downloadForBehavior(10L, KeepBehavior.DOWNLOAD_ALL)
        coVerify(exactly = 1) {
            downloadManager.downloadChapters(
                manga,
                match { list -> list.map { it.id } == listOf(3L, 4L, 5L, 6L, 7L, 8L) },
            )
        }
    }

    private class TestPreferenceStore : PreferenceStore {
        private val values = mutableMapOf<String, Any?>()

        private inner class Mem<T>(
            private val key: String,
            private val default: T,
            private val read: (Any?) -> T,
            private val write: (T) -> Any?,
        ) : Preference<T> {
            override fun key(): String = key
            override fun get(): T = read(values[key])
            override fun set(value: T) {
                values[key] = write(value)
            }
            override fun isSet(): Boolean = values.containsKey(key)
            override fun delete() {
                values.remove(key)
            }
            override fun defaultValue(): T = default
            override fun changes(): Flow<T> = flowOf(get())
            override fun stateIn(scope: CoroutineScope): StateFlow<T> = MutableStateFlow(get())
        }

        override fun getString(key: String, defaultValue: String): Preference<String> =
            Mem(key, defaultValue, { it as? String ?: defaultValue }, { it })
        override fun getLong(key: String, defaultValue: Long): Preference<Long> =
            Mem(key, defaultValue, { it as? Long ?: defaultValue }, { it })
        override fun getInt(key: String, defaultValue: Int): Preference<Int> =
            Mem(key, defaultValue, { it as? Int ?: defaultValue }, { it })
        override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
            Mem(key, defaultValue, { it as? Float ?: defaultValue }, { it })
        override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
            Mem(key, defaultValue, { it as? Boolean ?: defaultValue }, { it })
        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
            Mem(key, defaultValue, { (it as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue }, { it })
        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> = Mem(key, defaultValue, {
            (it as? String)?.let(deserializer) ?: defaultValue
        }, { serializer(it) })
        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> = Mem(key, defaultValue, {
            (it as? Int)?.let(deserializer) ?: defaultValue
        }, { serializer(it) })
        override fun <T> getObjectSetFromStringSet(
            key: String,
            defaultValue: Set<T>,
            serializer: (T) -> String,
            deserializer: (String) -> T?,
        ): Preference<Set<T>> = Mem(
            key,
            defaultValue,
            { (it as? Set<*>)?.filterIsInstance<String>()?.mapNotNull(deserializer)?.toSet() ?: defaultValue },
            { set -> set.map(serializer).toSet() },
        )
        override fun getAll(): Map<String, *> = values.toMap()
    }
}
