package eu.kanade.tachiyomi.data.backup.restore

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.storage.service.StorageManager

/**
 * The restore was stopped before it began because the safety backup of the
 * current state could not be taken. The message is the plain failure the
 * restore job surfaces to the user.
 */
class SafetyBackupException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * Takes the pre-restore safety backup: a fresh full backup of the CURRENT
 * state, through the existing backup mechanism, before any restore is
 * allowed to overwrite anything.
 *
 * It uses the automatic-backup path of [BackupCreator] — a timestamped
 * file in the automatic backups directory — so a safety backup lives
 * exactly where the reader already looks for backups, and rotates with
 * them (the creator keeps the newest few). If the backup cannot be taken
 * (no backup folder, a write failure, anything), this throws
 * [SafetyBackupException] and the restore must not proceed: a destructive
 * restore never runs without its safety net.
 */
@Inject
@SingleIn(AppScope::class)
class PreRestoreSafetyBackup(
    private val backupCreatorFactory: BackupCreator.Factory,
    private val storageManager: StorageManager,
) {

    suspend fun takeSafetyBackup() {
        val directory = storageManager.getAutomaticBackupsDirectory()
            ?: throw SafetyBackupException(FAILURE_MESSAGE)
        try {
            backupCreatorFactory.create(isAutoBackup = true)
                .backup(directory.uri, BackupOptions())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SafetyBackupException(FAILURE_MESSAGE, e)
        }
    }

    companion object {
        const val FAILURE_MESSAGE =
            "Restore stopped: a safety backup of your current library couldn't be taken, " +
                "so nothing was changed. Check the backup folder and try again."
    }
}
