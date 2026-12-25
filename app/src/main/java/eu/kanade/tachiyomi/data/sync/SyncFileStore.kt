package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.data.profile.ReaderProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.util.system.logcat

/**
 * Reads and writes the single sync file inside the user-picked folder.
 * Implementations must never throw: every failure is a [ReadResult] or a
 * `false` write, so a broken folder degrades sync to local-only.
 */
interface SyncFileStore {

    suspend fun read(): ReadResult

    /** Explicit session target; simple in-memory stores may ignore the address. */
    suspend fun readForProfile(profileId: String, treeUri: String): ReadResult = read()

    suspend fun writeIfUnchangedForProfile(
        profileId: String,
        treeUri: String,
        text: String,
        expected: ReadResult,
    ): WriteResult = writeIfUnchanged(text, expected)

    /** Writes [text] as the new file contents, creating the file if needed. Returns success. */
    suspend fun write(text: String): Boolean

    /**
     * Writes [text] only if the file still reads as [expected] — the result
     * of the [read] this pass merged from — at the moment the write lands.
     * A file that changed under the pass ([WriteResult.Conflict]) is left
     * untouched, so a stale pass can never overwrite another device's
     * newer write with a merge of data that predates it.
     *
     * The write is addressed to the folder that [read] read from (H2):
     * a folder picked after the read does not redirect it, so a pass can
     * never land its merge in a folder it did not read.
     *
     * The default has no precondition and defers to [write]: stores that
     * can compare (see [SafSyncFileStore]) override it. A check followed by
     * a write is not atomic on a document provider, so this narrows the
     * window from a whole pass (a read, a merge and database work) to the
     * gap between two provider calls; it does not close it.
     */
    suspend fun writeIfUnchanged(text: String, expected: ReadResult): WriteResult =
        if (write(text)) WriteResult.Written else WriteResult.Failed

    /** Outcome of [writeIfUnchanged]. */
    enum class WriteResult {
        /** The write landed and, where the store verifies writes, was read back. */
        Written,

        /** The file no longer reads as the pass expected; nothing was written. */
        Conflict,

        /** The folder, the file or the write itself failed. Not a conflict: do not retry. */
        Failed,
    }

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
 * its URI is remembered in [SyncPreferences.syncFileUriFor], and every write
 * is read back before it counts as success.
 */
class SafSyncFileStore(
    private val preferences: SyncPreferences,
    private val provider: SyncDocumentProvider,
    private val activeProfileId: () -> String = { ReaderProfile.DEFAULT_PROFILE_ID },
) : SyncFileStore {

    private data class ReadTarget(val profileId: String, val treeUri: String)

    /**
     * H2: the profile + tree the most recent [read] addressed. A conditional
     * write belongs to the pass that produced its `expected` read, so both its
     * precondition re-read and the write itself are addressed to that
     * profile/tree — a folder or profile switch after the read cannot redirect
     * them. A later [read] re-binds it. A standalone [write] is its own
     * operation and uses the active profile's folder picked when it runs.
     */
    @Volatile
    private var lastReadTarget: ReadTarget? = null

    private fun folderPref(profileId: String): Preference<String> =
        if (SyncPreferences.isDefaultProfile(profileId)) {
            preferences.syncFolderUri
        } else {
            preferences.syncFolderUriFor(profileId)
        }

    private fun filePref(profileId: String): Preference<String> =
        if (SyncPreferences.isDefaultProfile(profileId)) {
            preferences.syncFileUri
        } else {
            preferences.syncFileUriFor(profileId)
        }

    override suspend fun read(): SyncFileStore.ReadResult {
        val profileId = activeProfileId()
        val treeUri = folderPref(profileId).get()
        if (treeUri.isBlank()) return SyncFileStore.ReadResult.NoFolder
        lastReadTarget = ReadTarget(profileId, treeUri)
        return readForProfile(profileId, treeUri)
    }

    override suspend fun readForProfile(profileId: String, treeUri: String): SyncFileStore.ReadResult {
        if (treeUri.isBlank()) return SyncFileStore.ReadResult.NoFolder
        return readFrom(profileId, treeUri)
    }

    override suspend fun writeIfUnchangedForProfile(
        profileId: String,
        treeUri: String,
        text: String,
        expected: SyncFileStore.ReadResult,
    ): SyncFileStore.WriteResult =
        writeAgainstTarget(ReadTarget(profileId, treeUri), text, expected)

    override suspend fun write(text: String): Boolean {
        val profileId = activeProfileId()
        val treeUri = folderPref(profileId).get()
        if (treeUri.isBlank()) return false
        return writeTo(profileId, treeUri, text)
    }

    override suspend fun writeIfUnchanged(
        text: String,
        expected: SyncFileStore.ReadResult,
    ): SyncFileStore.WriteResult {
        // Bound to the profile & folder the expected read came from (see
        // [lastReadTarget]): the comparison re-reads through that same
        // folder, so it sees what the write would be replacing, and the
        // write lands there too — never in a folder picked mid-pass.
        val target = lastReadTarget ?: run {
            val profileId = activeProfileId()
            ReadTarget(profileId, folderPref(profileId).get())
        }
        return writeAgainstTarget(target, text, expected)
    }

    private suspend fun writeAgainstTarget(
        target: ReadTarget,
        text: String,
        expected: SyncFileStore.ReadResult,
    ): SyncFileStore.WriteResult {
        if (target.treeUri.isBlank()) return SyncFileStore.WriteResult.Failed
        val current = readFrom(target.profileId, target.treeUri)
        if (current != expected) {
            return when (current) {
                is SyncFileStore.ReadResult.Content,
                SyncFileStore.ReadResult.NotFound,
                -> SyncFileStore.WriteResult.Conflict
                // The folder went away or cannot be read: that is a failure,
                // not a changed file, and retrying the merge cannot help.
                SyncFileStore.ReadResult.NoFolder,
                SyncFileStore.ReadResult.Unavailable,
                -> SyncFileStore.WriteResult.Failed
            }
        }
        return if (writeTo(target.profileId, target.treeUri, text)) {
            SyncFileStore.WriteResult.Written
        } else {
            SyncFileStore.WriteResult.Failed
        }
    }

    private suspend fun readFrom(profileId: String, treeUri: String): SyncFileStore.ReadResult =
        withContext(Dispatchers.IO) {
            try {
                if (provider.queryTreeRoot(treeUri) == null) {
                    return@withContext SyncFileStore.ReadResult.Unavailable
                }
                val fileUri = resolveFileUri(profileId, treeUri, create = false)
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

    private suspend fun writeTo(profileId: String, treeUri: String, text: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (provider.queryTreeRoot(treeUri) == null) return@withContext false
                val fileUri = resolveFileUri(profileId, treeUri, create = true) ?: return@withContext false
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
     */
    private fun resolveFileUri(profileId: String, treeUri: String, create: Boolean): String? {
        val matches = provider.listChildren(treeUri)
            .filter { it.displayName == SyncFileStore.FILE_NAME && !it.isDirectory }
        // Duplicates can exist (other tools, older bugs, two devices that
        // each created the file before seeing the other's): the most
        // recently modified wins, deterministically.
        val chosen = matches.maxWithOrNull(compareBy({ it.lastModified }, { it.uri }))
        if (chosen != null) {
            rememberFileUri(profileId, treeUri, chosen.uri)
            return chosen.uri
        }

        // The listing holds no sync file — either there genuinely is none
        // yet, or the provider's listing lags behind a recent create. A
        // remembered URI that still validates AND belongs to this tree
        // covers the lag case without ever adopting another folder's file (H2/T3).
        val remembered = filePref(profileId).get()
        if (remembered.isNotBlank()) {
            if (provider.isDocumentInTree(treeUri, remembered)) {
                val doc = provider.queryDocument(remembered)
                if (doc != null && doc.displayName == SyncFileStore.FILE_NAME && !doc.isDirectory) {
                    return remembered
                }
            } else if (folderPref(profileId).get() == treeUri) {
                filePref(profileId).set("")
            }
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
        rememberFileUri(profileId, treeUri, createdUri)
        return createdUri
    }

    /**
     * Remembers [fileUri] only while [treeUri] is still the picked folder for
     * [profileId], so a late in-flight resolve on an old folder cannot
     * repopulate [SyncPreferences.syncFileUriFor] after the picker switched
     * folders and cleared it.
     */
    private fun rememberFileUri(profileId: String, treeUri: String, fileUri: String) {
        if (folderPref(profileId).get() == treeUri) {
            filePref(profileId).set(fileUri)
        }
    }

    private companion object {
        const val MIME_TYPE_JSON = "application/json"
    }
}
