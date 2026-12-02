package eu.kanade.tachiyomi.data.sync

import android.content.Context
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.Inject
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * Reads and writes the single sync file inside the user-picked folder.
 * Implementations must never throw: every failure is a [ReadResult] or a
 * `false` write, so a broken folder degrades sync to local-only.
 */
interface SyncFileStore {

    suspend fun read(): ReadResult

    /** Writes [text] as the new file contents, creating the file if needed. Returns success. */
    suspend fun write(text: String): Boolean

    sealed interface ReadResult {
        /** No folder has been picked yet — sync is simply not set up. */
        data object NoFolder : ReadResult

        /** Folder is reachable but holds no sync file yet (first sync). */
        data object NotFound : ReadResult

        /** The file's raw text. Parsing is the codec's job, not the store's. */
        data class Content(val text: String) : ReadResult

        /** A folder was picked but cannot be opened (permission lost, folder deleted, IO error). */
        data object Unavailable : ReadResult
    }

    companion object {
        const val FILE_NAME = "inkcurl-sync.json"
    }
}

/** [SyncFileStore] backed by the Storage Access Framework, via UniFile like the backup code. */
@Inject
class SafSyncFileStore(
    private val context: Context,
    private val preferences: SyncPreferences,
) : SyncFileStore {

    override suspend fun read(): SyncFileStore.ReadResult = withContext(Dispatchers.IO) {
        val folder = openFolder() ?: return@withContext folderUnavailableOrMissing()
        try {
            val file = folder.findFile(SyncFileStore.FILE_NAME)
                ?: return@withContext SyncFileStore.ReadResult.NotFound
            val text = file.openInputStream()?.use { it.readBytes().decodeToString() }
                ?: return@withContext SyncFileStore.ReadResult.Unavailable
            SyncFileStore.ReadResult.Content(text)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to read sync file" }
            SyncFileStore.ReadResult.Unavailable
        }
    }

    override suspend fun write(text: String): Boolean = withContext(Dispatchers.IO) {
        val folder = openFolder() ?: return@withContext false
        try {
            val file = folder.findFile(SyncFileStore.FILE_NAME)
                ?: folder.createFile(SyncFileStore.FILE_NAME)
                ?: return@withContext false
            val stream = file.openOutputStream() ?: return@withContext false
            stream.use {
                // Force overwrite of previous contents (same pattern as BackupCreator)
                (it as? FileOutputStream)?.channel?.truncate(0)
                it.write(text.encodeToByteArray())
                it.flush()
            }
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to write sync file" }
            false
        }
    }

    private fun folderUnavailableOrMissing(): SyncFileStore.ReadResult {
        return if (preferences.syncFolderUri.get().isBlank()) {
            SyncFileStore.ReadResult.NoFolder
        } else {
            SyncFileStore.ReadResult.Unavailable
        }
    }

    private fun openFolder(): UniFile? {
        val uriString = preferences.syncFolderUri.get()
        if (uriString.isBlank()) return null
        return try {
            UniFile.fromUri(context, uriString.toUri())?.takeIf { it.exists() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to open sync folder" }
            null
        }
    }
}
