package eu.kanade.tachiyomi.data.sync

import java.time.Instant

/**
 * The S1 merge engine. Pure functions over [SyncChapterEntry] lists — no
 * Android, no database — so the merge rules can be unit-tested directly.
 *
 * The rules (Brief S1, do not improvise):
 * - Per chapter, compare `readAt`. The newer read wins: both `read` and
 *   `lastPageRead` come from the winner. A missing `readAt` counts as older
 *   than any real timestamp.
 * - On a tie (equal `readAt`, or both missing): the higher `lastPageRead` wins.
 * - Read state never regresses: if either side says read, the merged chapter
 *   is read — with the winner's page.
 * - A chapter present on only one side is carried as-is.
 */
object SyncMerger {

    fun merge(local: List<SyncChapterEntry>, remote: List<SyncChapterEntry>): List<SyncChapterEntry> {
        val merged = LinkedHashMap<SyncKey, SyncChapterEntry>()
        local.forEach { merged[it.key()] = it }
        remote.forEach { entry ->
            val existing = merged[entry.key()]
            merged[entry.key()] = if (existing == null) entry else mergeEntry(existing, entry)
        }
        return merged.values.sortedWith(compareBy({ it.mangaId }, { it.url }))
    }

    fun mergeEntry(local: SyncChapterEntry, remote: SyncChapterEntry>): SyncChapterEntry {
        require(local.key() == remote.key()) {
            "Cannot merge entries for different chapters: ${local.key()} vs ${remote.key()}"
        }
        val winner = pickWinner(local, remote)
        val loser = if (winner === local) remote else local
        return winner.copy(read = winner.read || loser.read)
    }

    private fun pickWinner(local: SyncChapterEntry, remote: SyncChapterEntry): SyncChapterEntry {
        val localTime = local.readAt.toInstantOrNull()
        val remoteTime = remote.readAt.toInstantOrNull()
        if (localTime != remoteTime) {
            // A real timestamp always beats a missing one; otherwise newer wins.
            if (localTime == null) return remote
            if (remoteTime == null) return local
            return if (localTime > remoteTime) local else remote
        }
        // Tie: higher page wins. On a full tie the entries agree on everything
        // the merge can see except possibly `read`, which mergeEntry ORs anyway.
        return if (local.lastPageRead >= remote.lastPageRead) local else remote
    }

    private fun String?.toInstantOrNull(): Instant? {
        if (this == null) return null
        return try {
            Instant.parse(this)
        } catch (e: Exception) {
            null
        }
    }
}
