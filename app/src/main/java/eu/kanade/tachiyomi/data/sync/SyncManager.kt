package eu.kanade.tachiyomi.data.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.manga.repository.MangaRepository

/**
 * Drive sync, slice 1: reading position + read state, through a single JSON
 * file in a user-picked folder (SAF — no sign-in, no Drive API).
 *
 * One sync pass:
 * 1. Snapshot this device's progress from the database.
 * 2. Read the sync file and merge it with the snapshot ([SyncMerger] rules).
 * 3. Apply any differences to the local database.
 * 4. Write the merged state back, so the other device picks it up next open.
 *
 * Every failure degrades to local-only: nothing here may crash, block the UI,
 * delete local progress, or overwrite a file it could not parse.
 */
@Inject
@SingleIn(AppScope::class)
class SyncManager(
    private val chapterRepository: ChapterRepository,
    private val historyRepository: HistoryRepository,
    private val mangaRepository: MangaRepository,
    private val fileStore: SyncFileStore,
    private val preferences: SyncPreferences,
    @AppCoroutineScope private val appScope: CoroutineScope,
) {

    enum class Outcome {
        /** No sync folder picked yet — sync is not set up, nothing to do. */
        NOT_CONFIGURED,

        /** Merged and written back (or nothing needed merging). */
        SUCCESS,

        /** Folder was picked but can't be opened. Local data untouched. */
        FOLDER_UNAVAILABLE,

        /** Sync file exists but doesn't parse. Local data untouched, file not overwritten. */
        FILE_CORRUPT,

        /** Anything else went wrong (database or write failure). Local progress is never deleted. */
        FAILED,
    }

    private val mutex = Mutex()

    /** Wall clock, behind a var so tests can drive the backoff window. */
    internal var nowMillis: () -> Long = System::currentTimeMillis

    /** Set when the reader saved progress that hasn't been published yet. */
    @Volatile
    private var dirty = false

    @Volatile
    private var lastSyncFinishedAt = 0L

    /**
     * Automatic passes are suppressed until this time after a provider
     * failure. A permanently failing folder (the Drive bug: every write
     * fails) otherwise gets a full pass at every launch, resume, background
     * flush and reader debounce — churning the foreground path and, through
     * the provider, minting litter. Explicit [syncNow] calls ignore the
     * backoff, so a success (or a folder re-pick, via [onFolderChanged])
     * can always reset it.
     */
    @Volatile
    private var backoffUntilMillis = 0L

    private var debounceJob: Job? = null

    // "Say so once" bookkeeping for degraded states: a notice becomes ready
    // when a degraded outcome first occurs, and the slate is wiped by the
    // next success so a later, separate incident notifies again.
    private var degradedNoticeReady = false
    private var degradedNotified = false

    /**
     * Runs a full sync pass now. Safe to call concurrently; passes are
     * serialized. Explicit calls (app launch) ignore the failure backoff —
     * they are how a recovered folder proves itself and resets it.
     */
    suspend fun syncNow(): Outcome = mutex.withLock {
        val outcome = try {
            doSync()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Sync failed" }
            Outcome.FAILED
        }
        val now = nowMillis()
        lastSyncFinishedAt = now
        // Persisted for the Settings → Sync status line: the durable signal
        // that sync is (or isn't) actually working.
        preferences.lastSyncOutcome.set(outcome.name)
        preferences.lastSyncAt.set(now)
        when (outcome) {
            Outcome.SUCCESS -> {
                dirty = false
                degradedNoticeReady = false
                degradedNotified = false
                backoffUntilMillis = 0L
            }
            Outcome.FOLDER_UNAVAILABLE, Outcome.FILE_CORRUPT, Outcome.FAILED -> {
                if (!degradedNotified) degradedNoticeReady = true
                if (outcome != Outcome.FILE_CORRUPT) {
                    backoffUntilMillis = now + FAILURE_BACKOFF_MS
                }
            }
            else -> Unit
        }
        outcome
    }

    /**
     * Sync for app open / return to the foreground. Skips (returns null)
     * during the failure backoff, and when a pass ran very recently with
     * nothing new to publish, so resuming the app doesn't hammer the folder.
     */
    suspend fun syncOnOpen(): Outcome? {
        val now = nowMillis()
        if (now < backoffUntilMillis) return null
        val recentlySynced = now - lastSyncFinishedAt < MIN_OPEN_INTERVAL_MS
        if (recentlySynced && !dirty) return null
        return syncNow()
    }

    /** The user picked a new sync folder or turned sync off: forget backoff and notice state. */
    fun onFolderChanged() {
        backoffUntilMillis = 0L
        degradedNoticeReady = false
        degradedNotified = false
        lastSyncFinishedAt = 0L
    }

    /** True at most once per degraded incident; the caller shows the quiet toast. */
    fun consumeDegradedNotice(): Boolean {
        if (!degradedNoticeReady) return false
        degradedNoticeReady = false
        degradedNotified = true
        return true
    }

    /** Called after the reader saves a page: publish soon, but never per page turn. */
    fun onReaderProgressSaved() {
        dirty = true
        debounceJob?.cancel()
        debounceJob = appScope.launch {
            delay(PROGRESS_DEBOUNCE_MS)
            syncAutomatic()
        }
    }

    /** Called when the app goes to background: flush pending progress promptly. */
    fun onAppBackground() {
        if (!dirty) return
        debounceJob?.cancel()
        appScope.launch { syncAutomatic() }
    }

    /** Automatic (non-explicit) passes honour the failure backoff. */
    private suspend fun syncAutomatic() {
        if (nowMillis() < backoffUntilMillis) return
        syncNow()
    }

    private suspend fun doSync(): Outcome {
        val local = loadLocalSnapshot()
        val merged: List<SyncChapterEntry>
        when (val read = fileStore.read()) {
            SyncFileStore.ReadResult.NoFolder -> return Outcome.NOT_CONFIGURED
            SyncFileStore.ReadResult.Unavailable -> return Outcome.FOLDER_UNAVAILABLE
            SyncFileStore.ReadResult.NotFound -> {
                merged = SyncMerger.merge(local.entries, emptyList())
            }
            is SyncFileStore.ReadResult.Content -> {
                when (val parse = SyncFileCodec.decode(read.text)) {
                    SyncFileCodec.ParseResult.Corrupt -> return Outcome.FILE_CORRUPT
                    SyncFileCodec.ParseResult.Empty -> {
                        merged = SyncMerger.merge(local.entries, emptyList())
                    }
                    is SyncFileCodec.ParseResult.Ok -> {
                        merged = mergeWithLocalKeys(local, parse.data.chapters)
                    }
                }
            }
        }

        applyMerged(local, merged)

        val written = fileStore.write(SyncFileCodec.encode(SyncFileData(chapters = merged)))
        return if (written) Outcome.SUCCESS else Outcome.FAILED
    }

    /**
     * Merges the file's entries with the local snapshot. File entries are
     * first re-keyed onto this device's manga ids where a chapter can be
     * identified with certainty: an exact (mangaId, url) match, or — when the
     * manga id differs between devices, e.g. the library was built rather
     * than restored — a url that matches exactly one local chapter and isn't
     * already claimed by an exact match. Entries that match nothing here are
     * carried as-is (they belong to manga this device may not have yet).
     */
    private fun mergeWithLocalKeys(
        local: LocalSnapshot,
        remote: List<SyncChapterEntry>,
    ): List<SyncChapterEntry> {
        val claimed = mutableSetOf<SyncKey>()
        val rekeyed = remote.map { entry ->
            val key = entry.key()
            when {
                key in local.chapterByKey -> {
                    claimed += key
                    entry
                }
                else -> {
                    val candidate = local.chaptersByUrl[entry.url].orEmpty().singleOrNull()
                    val candidateKey = candidate?.let { SyncKey(it.mangaId, it.url) }
                    if (candidate != null && candidateKey != null && candidateKey !in claimed) {
                        claimed += candidateKey
                        entry.copy(mangaId = candidate.mangaId)
                    } else {
                        entry
                    }
                }
            }
        }
        return SyncMerger.merge(local.entries, rekeyed)
    }

    /** Writes merged state into the local database where it differs. Never deletes anything. */
    private suspend fun applyMerged(local: LocalSnapshot, merged: List<SyncChapterEntry>) {
        val updates = merged.mapNotNull { entry ->
            val chapter = local.chapterByKey[entry.key()] ?: return@mapNotNull null
            if (chapter.read == entry.read && chapter.lastPageRead == entry.lastPageRead) {
                null
            } else {
                ChapterUpdate(chapter.id) {
                    read = entry.read
                    lastPageRead = entry.lastPageRead
                }
            }
        }
        if (updates.isNotEmpty()) {
            chapterRepository.updateAll(updates)
        }
    }

    /**
     * This device's syncable state: every chapter with any progress (read,
     * a saved page, or a history row) across the library and read-but-not-
     * in-library manga. Untouched chapters carry no information and are
     * left out of the file.
     */
    private suspend fun loadLocalSnapshot(): LocalSnapshot {
        val libraryManga = mangaRepository.getLibraryManga().map { it.manga }
        val readOutsideLibrary = mangaRepository.getReadMangaNotInLibrary()
        val allManga = (libraryManga + readOutsideLibrary).distinctBy { it.id }

        val entries = mutableListOf<SyncChapterEntry>()
        val chapterByKey = mutableMapOf<SyncKey, Chapter>()
        val chaptersByUrl = mutableMapOf<String, MutableList<Chapter>>()

        for (manga in allManga) {
            val chapters = chapterRepository.getChapterByMangaId(manga.id)
            val readAtByChapterId = historyRepository.getHistoryByMangaId(manga.id)
                .mapNotNull { history -> history.readAt?.let { history.chapterId to it } }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, dates) -> dates.max() }

            for (chapter in chapters) {
                chapterByKey[SyncKey(chapter.mangaId, chapter.url)] = chapter
                chaptersByUrl.getOrPut(chapter.url) { mutableListOf() } += chapter

                val readAt = readAtByChapterId[chapter.id]
                if (chapter.read || chapter.lastPageRead > 0 || readAt != null) {
                    entries += SyncChapterEntry(
                        mangaId = chapter.mangaId,
                        url = chapter.url,
                        read = chapter.read,
                        lastPageRead = chapter.lastPageRead,
                        readAt = readAt?.toIsoString(),
                    )
                }
            }
        }

        return LocalSnapshot(entries, chapterByKey, chaptersByUrl)
    }

    private class LocalSnapshot(
        val entries: List<SyncChapterEntry>,
        val chapterByKey: Map<SyncKey, Chapter>,
        val chaptersByUrl: Map<String, List<Chapter>>,
    )

    companion object {
        private const val MIN_OPEN_INTERVAL_MS = 30_000L
        private const val PROGRESS_DEBOUNCE_MS = 10_000L
        private const val FAILURE_BACKOFF_MS = 5 * 60_000L
    }
}

private fun Date.toIsoString(): String = Instant.ofEpochMilli(time).toString()
