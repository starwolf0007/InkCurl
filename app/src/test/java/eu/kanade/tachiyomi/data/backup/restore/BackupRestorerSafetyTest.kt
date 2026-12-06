package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.restore.restorers.CategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionStoreRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.sync.SyncManager
import io.kotest.assertions.throwables.shouldThrow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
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
        verify(exactly = 0) { backupDecoder.decode(any()) }
        coVerify(exactly = 0) { syncManager.reseedAfterRestore() }
    }

    @Test
    fun `a completed restore reseeds sync exactly once`() = runTest {
        every { backupDecoder.decode(any()) } returns Backup(backupManga = emptyList())

        restorer().restore(mockk(relaxed = true), NO_OPTIONS)

        coVerify(exactly = 1) { safetyBackup.takeSafetyBackup() }
        coVerify(exactly = 1) { syncManager.reseedAfterRestore() }
    }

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
