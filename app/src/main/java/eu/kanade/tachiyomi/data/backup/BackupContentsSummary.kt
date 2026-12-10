package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.Backup

/**
 * Counts from the decoded file, not the installed library.
 *
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), fix #40,
 * licensed under the Apache License, Version 2.0.
 */
data class BackupContentsSummary(
    val titles: Int,
    val chapters: Long,
    val categories: Int,
    val historyEntries: Long,
    val settings: Int,
) {
    companion object {
        fun from(backup: Backup) = BackupContentsSummary(
            titles = backup.backupManga.size,
            chapters = backup.backupManga.sumOf { it.chapters.size.toLong() },
            categories = backup.backupCategories.size,
            historyEntries = backup.backupManga.sumOf { it.history.size.toLong() },
            settings = backup.backupPreferences.size,
        )
    }
}
