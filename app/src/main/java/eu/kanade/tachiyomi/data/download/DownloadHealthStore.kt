package eu.kanade.tachiyomi.data.download

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.util.system.logcat
import java.io.File

/**
 * Persists [DownloadHealthRecord]s as one small JSON file in private storage.
 *
 * Deliberately not a database table: health is a per-device cache about files on
 * disk, it is cheap to rebuild (the sweep re-derives it), and losing it only means
 * the next sweep runs without a baseline page count.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadHealthStore(
    private val context: Context,
    @AppCoroutineScope private val scope: CoroutineScope,
) {

    init {
        // Publish the persisted state so [brokenByManga] is current from app start,
        // not only after the first check happens to run.
        scope.launch {
            mutex.withLock { loadLocked() }
        }
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val file: File
        get() = File(context.filesDir, FILE_NAME)

    private val mutex = Mutex()
    private var records: MutableMap<Long, DownloadHealthRecord>? = null

    private val _brokenByManga = MutableStateFlow<Map<Long, Set<Long>>>(emptyMap())

    /** Broken downloaded chapter ids, keyed by manga id. Updated on every change. */
    val brokenByManga: StateFlow<Map<Long, Set<Long>>> = _brokenByManga.asStateFlow()

    /** The broken downloaded chapter ids for one manga, from the latest known state. */
    fun brokenChapterIds(mangaId: Long): Set<Long> = _brokenByManga.value[mangaId].orEmpty()

    suspend fun record(record: DownloadHealthRecord) {
        mutex.withLock {
            val loaded = loadLocked()
            if (loaded[record.chapterId] == record) return
            loaded[record.chapterId] = record
            persistLocked()
        }
    }

    /** The stored record for a chapter, if it was ever checked. */
    suspend fun recordFor(chapterId: Long): DownloadHealthRecord? = mutex.withLock {
        loadLocked()[chapterId]
    }

    /** All stored records for one manga. */
    suspend fun recordsForManga(mangaId: Long): List<DownloadHealthRecord> = mutex.withLock {
        loadLocked().values.filter { it.mangaId == mangaId }
    }

    /** Drops the records for [chapterIds], e.g. when their downloads are deleted or re-downloaded. */
    suspend fun clear(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        mutex.withLock {
            val loaded = loadLocked()
            if (chapterIds.any { loaded.remove(it) != null }) {
                persistLocked()
            }
        }
    }

    private suspend fun loadLocked(): MutableMap<Long, DownloadHealthRecord> {
        records?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            try {
                val storeFile = file
                if (!storeFile.exists()) return@withContext mutableMapOf()
                json.decodeFromString<List<DownloadHealthRecord>>(storeFile.readText())
                    .associateBy { it.chapterId }
                    .toMutableMap()
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to load download health records" }
                mutableMapOf()
            }
        }
        records = loaded
        publishLocked()
        return loaded
    }

    private suspend fun persistLocked() {
        val snapshot = records.orEmpty().values.toList()
        withContext(Dispatchers.IO) {
            try {
                file.writeText(json.encodeToString(snapshot))
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to save download health records" }
            }
        }
        publishLocked()
    }

    private fun publishLocked() {
        _brokenByManga.value = records.orEmpty().values
            .filter { it.broken }
            .groupBy({ it.mangaId }, { it.chapterId })
            .mapValues { it.value.toSet() }
    }

    private companion object {
        const val FILE_NAME = "download_health.json"
    }
}
