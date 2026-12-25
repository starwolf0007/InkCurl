package eu.kanade.tachiyomi.data.sync

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * Persists [SyncPublishedState] as one small JSON file per reader profile in
 * private storage.
 *
 * The default profile (`"default"`) uses the legacy `inkcurl-sync-published.json`
 * filename; non-default profiles each get an isolated
 * `inkcurl-sync-published_<profileId>.json` file so switching profiles never
 * mixes published baselines or tombstones across Drive folders.
 *
 * Deliberately not a database table (the same call the download health
 * store made): the record is a per-device cache about what this device
 * last wrote to the sync file, and losing it only degrades the next pass
 * to an additive first sync — the safe direction.
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class FileSyncPublishedStore(
    private val context: Context,
) : SyncPublishedStore {

    private val json = Json { ignoreUnknownKeys = true }

    private val mutex = Mutex()
    private val cache = mutableMapOf<String, SyncPublishedState>()

    private fun normalizeProfileKey(profileId: String): String =
        if (SyncPreferences.isDefaultProfile(profileId)) {
            ReaderProfile.DEFAULT_PROFILE_ID
        } else {
            SyncPreferences.sanitizeProfileId(profileId)
        }

    private fun fileFor(profileKey: String): File {
        val name = if (profileKey == ReaderProfile.DEFAULT_PROFILE_ID) {
            FILE_NAME
        } else {
            "inkcurl-sync-published_$profileKey.json"
        }
        return File(context.filesDir, name)
    }

    private fun tempFileFor(profileKey: String): File {
        val name = if (profileKey == ReaderProfile.DEFAULT_PROFILE_ID) {
            TEMP_FILE_NAME
        } else {
            "inkcurl-sync-published_$profileKey.json.tmp"
        }
        return File(context.filesDir, name)
    }

    override suspend fun load(): SyncPublishedState = load(ReaderProfile.DEFAULT_PROFILE_ID)

    override suspend fun save(state: SyncPublishedState) = save(state, ReaderProfile.DEFAULT_PROFILE_ID)

    override suspend fun clear() = clear(ReaderProfile.DEFAULT_PROFILE_ID)

    override suspend fun load(profileId: String): SyncPublishedState = mutex.withLock {
        val key = normalizeProfileKey(profileId)
        cache[key]?.let { return@withLock it }
        val loaded = withContext(Dispatchers.IO) {
            try {
                val storeFile = fileFor(key)
                if (!storeFile.exists()) return@withContext SyncPublishedState()
                json.decodeFromString<SyncPublishedState>(storeFile.readText())
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load sync published state" }
                SyncPublishedState()
            }
        }
        cache[key] = loaded
        loaded
    }

    override suspend fun save(state: SyncPublishedState, profileId: String) {
        mutex.withLock {
            val key = normalizeProfileKey(profileId)
            cache[key] = state
            withContext(Dispatchers.IO) {
                val target = fileFor(key)
                val tmp = tempFileFor(key)
                try {
                    target.parentFile?.mkdirs()
                    val encoded = json.encodeToString(state).encodeToByteArray()
                    FileOutputStream(tmp).use { out ->
                        out.write(encoded)
                        out.flush()
                        out.fd.sync()
                    }
                    try {
                        Files.move(
                            tmp.toPath(),
                            target.toPath(),
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(
                            tmp.toPath(),
                            target.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                        )
                    }
                } catch (e: Exception) {
                    tmp.delete()
                    logcat(LogPriority.ERROR, e) { "Failed to save sync published state" }
                }
            }
        }
    }

    override suspend fun clear(profileId: String) {
        mutex.withLock {
            val key = normalizeProfileKey(profileId)
            cache[key] = SyncPublishedState()
            withContext(Dispatchers.IO) {
                try {
                    fileFor(key).delete()
                    tempFileFor(key).delete()
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to clear sync published state" }
                }
            }
        }
    }

    private companion object {
        const val FILE_NAME = "inkcurl-sync-published.json"
        const val TEMP_FILE_NAME = "inkcurl-sync-published.json.tmp"
    }
}
