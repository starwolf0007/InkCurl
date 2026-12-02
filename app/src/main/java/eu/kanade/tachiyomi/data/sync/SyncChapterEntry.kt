package eu.kanade.tachiyomi.data.sync

import kotlinx.serialization.Serializable

/**
 * One chapter's syncable state, as stored in `inkcurl-sync.json`.
 *
 * Chapters are keyed by [mangaId] + [url] — never by the chapter's local row id,
 * which differs between devices. [readAt] is the merge clock: the chapter's
 * `History.readAt`, stored as an ISO-8601 instant string, or null when the
 * chapter has no history row on the device that wrote the entry.
 */
@Serializable
data class SyncChapterEntry(
    val mangaId: Long,
    val url: String,
    val read: Boolean,
    val lastPageRead: Long,
    val readAt: String?,
)

/** The identity of a sync entry: a chapter within a manga, stable across devices. */
data class SyncKey(val mangaId: Long, val url: String)

fun SyncChapterEntry.key(): SyncKey = SyncKey(mangaId, url)

/** The whole contents of `inkcurl-sync.json`. Nothing else is stored in the file. */
@Serializable
data class SyncFileData(
    val version: Int = CURRENT_VERSION,
    val chapters: List<SyncChapterEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}
