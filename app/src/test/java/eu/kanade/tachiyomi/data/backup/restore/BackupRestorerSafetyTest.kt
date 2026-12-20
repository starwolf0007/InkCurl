package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.BackupProtoStream
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.restorers.CategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionStoreRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.sync.SyncManager
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * The two restore safeguards Bryan approved on Dec 2, at the restorer
 * seam: a restore never starts unless the safety backup of the current
 * state was taken first, and a completed restore reseeds sync so the
 * restored library is authoritative on the next pass.
 */
class BackupRestorerSafetyTest {

    private val notifier = mockk<BackupNotifier>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private val downloadCache = mockk<DownloadCache>(relaxed = true)
    private val categoriesRestorer = mockk<CategoriesRestorer>(relaxed = true)
    private val preferenceRestorer = mockk<PreferenceRestorer>(relaxed = true)
    private val extensionStoreRestorer = mockk<ExtensionStoreRestorer>(relaxed = true)
    private val mangaRestorer = mockk<MangaRestorer>(relaxed = true)
    private val backupDecoder = mockk<BackupDecoder>(relaxed = true)
    private val safetyBackup = mockk<PreRestoreSafetyBackup>(relaxed = true)
    private val syncManager = mockk<SyncManager>(relaxed = true)

    private fun restorer() = BackupRestorer(
        notifier = notifier,
        isSync = false,
        context = context,
        downloadCache = downloadCache,
        categoriesRestorer = categoriesRestorer,
        preferenceRestorer = preferenceRestorer,
        extensionStoreRestorer = extensionStoreRestorer,
        mangaRestorer = mangaRestorer,
        backupDecoder = backupDecoder,
        preRestoreSafetyBackup = safetyBackup,
        syncManager = syncManager,
        layoutPreferences = mockk(),
    )

    @Test
    fun `restore aborts before decoding anything when the safety backup fails`() = runTest {
        coEvery { safetyBackup.takeSafetyBackup() } throws
            SafetyBackupException(PreRestoreSafetyBackup.FAILURE_MESSAGE)

        shouldThrow<SafetyBackupException> {
            restorer().restore(mockk(relaxed = true), NO_OPTIONS)
        }

        // The destructive part never started, and no reseed happened.
        coVerify(exactly = 0) { backupDecoder.withRestorePayload(any(), any()) }
        coVerify(exactly = 0) { syncManager.reseedAfterRestore() }
    }

    @Test
    fun `a completed restore reseeds sync exactly once`() = runTest {
        val payload = mockk<BackupDecoder.RestorePayload>()
        every { payload.metadata } returns metadata(mangaCount = 0)
        coEvery { backupDecoder.withRestorePayload(any(), any()) } coAnswers {
            secondArg<suspend (BackupDecoder.RestorePayload) -> Unit>().invoke(payload)
        }

        restorer().restore(mockk(relaxed = true), NO_OPTIONS)

        coVerify(exactly = 1) { safetyBackup.takeSafetyBackup() }
        coVerify(exactly = 1) { syncManager.reseedAfterRestore() }
    }

    @Test
    fun `restore does not write categories or reseed sync when payload preflight fails`() = runTest {
        coEvery { backupDecoder.withRestorePayload(any(), any()) } throws BackupProtoStream.BackupSizeException()

        shouldThrow<BackupProtoStream.BackupSizeException> {
            restorer().restore(mockk(relaxed = true), NO_OPTIONS.copy(categories = true))
        }

        coVerify(exactly = 0) { categoriesRestorer(any()) }
        coVerify(exactly = 0) { syncManager.reseedAfterRestore() }
    }

    @Test
    fun `restore preserves title order and splits batches by record size`() = runTest {
        val mangas = listOf("existing", "new1", "new2").map { BackupManga(source = 1, url = it, title = it) }
        val payload = mockk<BackupDecoder.RestorePayload>()
        every { payload.metadata } returns metadata(mangaCount = mangas.size)
        coEvery { backupDecoder.withRestorePayload(any(), any()) } coAnswers {
            secondArg<suspend (BackupDecoder.RestorePayload) -> Unit>().invoke(payload)
        }
        coEvery { payload.forEachManga(any()) } coAnswers {
            val emit = firstArg<suspend (BackupManga, Long) -> Unit>()
            mangas.forEach { emit(it, 3L * 1024 * 1024) }
        }
        coEvery { mangaRestorer.getMangaUrlsBySourceId() } returns mapOf(1L to setOf("existing"))
        val batches = mutableListOf<List<String>>()
        coEvery { mangaRestorer.restore(any(), any()) } coAnswers {
            batches.add(firstArg<List<BackupManga>>().map { it.title })
        }

        restorer().restore(mockk(relaxed = true), NO_OPTIONS.copy(libraryEntries = true))

        batches shouldBe listOf(listOf("new1"), listOf("new2"), listOf("existing"))
    }

    private fun metadata(mangaCount: Int) = BackupProtoStream.MetadataResult(
        mangaCount = mangaCount,
        backupCategories = emptyList(),
        backupSources = emptyList(),
        backupPreferences = emptyList(),
        backupSourcePreferences = emptyList(),
        backupExtensionStores = emptyList(),
    )

    private companion object {
        /** A restore of nothing: exercises the seam without the restorers. */
        val NO_OPTIONS: RestoreOptions = RestoreOptions(
            libraryEntries = false,
            categories = false,
            appSettings = false,
            extensionStores = false,
            sourceSettings = false,
        )
    }
}
