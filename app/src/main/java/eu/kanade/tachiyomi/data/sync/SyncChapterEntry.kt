package eu.kanade.tachiyomi.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement

/**
 * One chapter's syncable state, as stored in `inkcurl-sync.json`.
 *
 * Chapters are keyed by [mangaId] + [url] — never by the chapter's local row id,
 * which differs between devices. [readAt] is the merge clock: the chapter's
 * `History.readAt`, stored as an ISO-8601 instant string, or null when the
 * chapter has no history row on the device that wrote the entry.
 *
 * [bookmark] rides along additively (defaulted, so files written before it
 * existed decode with `false`); it merges by OR in [SyncMerger], like `read`.
 */
@Serializable
data class SyncChapterEntry(
    val mangaId: Long,
    val url: String,
    val read: Boolean,
    val lastPageRead: Long,
    val readAt: String?,
    val bookmark: Boolean = false,
    /**
     * The bookmark's own merge clock: an ISO-8601 instant minted by the sync
     * layer when this device changes the chapter's bookmark (set OR clear)
     * relative to what it last published. Null on entries from before the
     * clock existed, and on entries whose bookmark never changed since.
     * Newer wins; with a missing clock on either side the merge falls back
     * to the old OR rule. Defaulted, so older files decode unchanged.
     */
    val bookmarkUpdatedAt: String? = null,
    /** Unknown keys carried through a decode→encode round trip (H1). */
    @Transient
    val unknownFields: Map<String, JsonElement> = emptyMap(),
)

/** The identity of a sync entry: a chapter within a manga, stable across devices. */
data class SyncKey(val mangaId: Long, val url: String)

fun SyncChapterEntry.key(): SyncKey = SyncKey(mangaId, url)

/** The whole contents of `inkcurl-sync.json`. Nothing else is stored in the file. */
@Serializable
data class SyncFileData(
    val version: Int = CURRENT_VERSION,
    val chapters: List<SyncChapterEntry> = emptyList(),
    /**
     * S2 library membership + categories + locked metadata. All defaulted,
     * so a version-1 file (S1-only) decodes cleanly with empty library
     * lists, and the chapter merge above never sees a shape it can't read.
     */
    val manga: List<SyncLibraryEntry> = emptyList(),
    val categories: List<SyncCategoryEntry> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    /** Unknown top-level keys carried through a decode→encode round trip (H1). */
    @Transient
    val unknownFields: Map<String, JsonElement> = emptyMap(),
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}
