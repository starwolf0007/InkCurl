package eu.kanade.tachiyomi.data.sync

import dev.zacsweers.metro.Inject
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

/**
 * [SyncFileStore] backed by the Storage Access Framework.
 *
 * The store owns its provider calls through [SyncDocumentProvider] instead
 * of creating the file via UniFile: UniFile's `createFile` passes only the
 * base name ("inkcurl-sync") to the provider, and Google Drive's provider
 * answers that create with an empty folder of that name — so S1's writes
 * never landed and every attempt minted another folder. Here the file is
 * created with its full name, the created document is verified before use,
 * its URI is remembered in [SyncPreferences.syncFileUri], and every write
 * is read back before it counts as success.
 */
@Inject
class SafSyncFileStore(
    private val preferences: SyncPreferences,
    private val provider: SyncDocumentProvider,
) : SyncFileStore {

    override suspend fun read(): SyncFileStore.ReadResult = withContext(Dispatchers.IO) {
        val treeUri = preferences.syncFolderUri.get()
        if (treeUri.isBlank()) return@withContext SyncFileStore.ReadResult.NoFolder
        try {
            if (provider.queryTreeRoot(treeUri) == null) {
                return@withContext SyncFileStore.ReadResult.Unavailable
            }
            val fileUri = resolveFileUri(treeUri, create = false)
                ?: return@withContext SyncFileStore.ReadResult.NotFound
            val text = provider.openInputStream(fileUri)?.use { it.readBytes().decodeToString() }
                ?: return@withContext SyncFileStore.ReadResult.Unavailable
            SyncFileStore.ReadResult.Content(text)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to read sync file" }
            SyncFileStore.ReadResult.Unavailable
        }
    }

    override suspend fun write(text: String): Boolean = withContext(Dispatchers.IO) {
        val treeUri = preferences.syncFolderUri.get()
        if (treeUri.isBlank()) return@withContext false
        try {
            if (provider.queryTreeRoot(treeUri) == null) return@withContext false
            val fileUri = resolveFileUri(treeUri, create = true) ?: return@withContext false
            val bytes = text.encodeToByteArray()
            val stream = provider.openOutputStream(fileUri) ?: return@withContext false
            stream.use {
                it.write(bytes)
                it.flush()
            }
            // Verify the write actually landed: read the bytes back through
            // the same document. Only a matching read-back is a success —
            // a provider that minted the wrong item or dropped the write
            // must surface as a failure, not silence.
            val readBack = provider.openInputStream(fileUri)?.use { it.readBytes() }
                ?: return@withContext false
            readBack.contentEquals(bytes)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to write sync file" }
            false
        }
    }

    /**
     * Finds the sync file inside the picked folder, creating it when
     * [create] is set. Returns the file's document URI, or null.
     *
     * Resolution order: the remembered URI from [SyncPreferences] (checked
     * directly — child listings can lag behind a create), then a listing of
     * the folder's children matched by exact name, files only. With
     * [create], a missing file is created with its full display name and
     * verified; if the provider minted the wrong thing (a directory, a
     * different name), that one item is deleted again and resolution fails
     * rather than writing into it or minting a second one.
     */
    private fun resolveFileUri(treeUri: String, create: Boolean): String? {
        val remembered = preferences.syncFileUri.get()
        if (remembered.isNotBlank()) {
            val doc = provider.queryDocument(remembered)
            if (doc != null && doc.displayName == SyncFileStore.FILE_NAME && !doc.isDirectory) {
                return remembered
            }
        }

        val matches = provider.listChildren(treeUri)
            .filter { it.displayName == SyncFileStore.FILE_NAME && !it.isDirectory }
        // Duplicates can exist (other tools, older bugs): the most recently
        // modified wins, deterministically. The rest are left untouched —
        // deleting the user's files is not this fix's business.
        val chosen = matches.maxWithOrNull(compareBy({ it.lastModified }, { it.uri }))
        if (chosen != null) {
            preferences.syncFileUri.set(chosen.uri)
            return chosen.uri
        }

        if (!create) return null

        val createdUri = provider.createDocument(treeUri, MIME_TYPE_JSON, SyncFileStore.FILE_NAME)
            ?: return null
        val created = provider.queryDocument(createdUri)
        if (created == null || created.displayName != SyncFileStore.FILE_NAME || created.isDirectory) {
            try {
                provider.deleteDocument(createdUri)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                logcat(LogPriority.ERROR, e) { "Failed to clean up mis-created sync document" }
            }
            return null
        }
        preferences.syncFileUri.set(createdUri)
        return createdUri
    }

    private companion object {
        const val MIME_TYPE_JSON = "application/json"
    }
}
