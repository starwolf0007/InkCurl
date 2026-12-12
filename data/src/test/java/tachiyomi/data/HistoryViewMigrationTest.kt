package tachiyomi.data

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.extensions.await
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/**
 * Regression test for the v1.8.33 in-place upgrade break.
 *
 * PR #23 added `chapter.user_last_page_read AS lastPageRead` to the
 * historyView definition in historyView.sq and to the collapsed `history`
 * query, but shipped no migration. Fresh installs create the view from the
 * .sq file and work. Upgraded installs still carry the view exactly as
 * migration 18 persisted it — without lastPageRead — because 18 was the last
 * migration to recreate the view and nothing after it touches it, so the
 * shipped query fails with "no such column: lastPageRead" and History /
 * Continue Reading break. The chapter row itself is intact.
 *
 * This test rebuilds that upgraded state (current schema, with the view
 * swapped back to migration 18's exact CREATE VIEW — the statement SQLite
 * stores in sqlite_master on an upgraded device), proves the shipped query
 * fails against it, then runs the real schema migration an upgrading device
 * runs on first launch and proves the query returns the saved page.
 */
class HistoryViewMigrationTest {

    @Test
    fun `history query survives upgrade from the schema v1_8_33 shipped`() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()

            // Put the view back to the state every in-place upgrade to
            // v1.8.33 / v1.8.34 is actually in: migration 18's definition.
            driver.execute(null, "DROP VIEW historyView", 0)
            driver.execute(null, MIGRATION_18_HISTORY_VIEW, 0)

            driver.execute(
                null,
                """
                INSERT INTO manga(id, source_id, remote_url, remote_title, remote_status,
                    remote_update_strategy, remote_memo, user_notes, user_reader_flags,
                    user_chapter_flags, state_chapter_fetch_interval, state_cover_last_modified,
                    state_initialized)
                VALUES (1, 1, 'https://example.com/manga', 'Test Manga', 0, 0, X'7B7D', '', 0, 0, 0, 0, 0)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                """
                INSERT INTO chapter(id, manga_id, remote_url, remote_name, remote_chapter_number,
                    remote_date_upload, remote_order, remote_memo, user_read, user_bookmark,
                    user_last_page_read, state_date_fetch)
                VALUES (10, 1, 'https://example.com/chapter', 'Chapter 1', 1.0, 0, 0, X'7B7D', 0, 0, 42, 0)
                """.trimIndent(),
                0,
            )
            driver.execute(
                null,
                "INSERT INTO history(id, manga_id, chapter_id, read_at, read_duration) " +
                    "VALUES (100, 1, 10, 1700000000000, 60)",
                0,
            )

            val database = Database(
                driver = driver,
                historyAdapter = History.Adapter(
                    read_atAdapter = DateColumnAdapter,
                ),
                mangaAdapter = Manga.Adapter(
                    remote_genreAdapter = StringListColumnAdapter,
                    user_genreAdapter = StringListColumnAdapter,
                    remote_update_strategyAdapter = UpdateStrategyColumnAdapter,
                    remote_memoAdapter = MemoColumnAdapter,
                ),
                chapterAdapter = Chapter.Adapter(
                    remote_memoAdapter = MemoColumnAdapter,
                ),
            )

            // The upgraded state: the shipped query cannot run. This is the bug.
            val failure = runCatching {
                database.historyViewQueries.history("").awaitAsList()
            }.exceptionOrNull()
            failure shouldNotBe null
            failure!!.messageChain() shouldContain "no such column: lastPageRead"

            // What an upgrading device does on first launch of a fixed build:
            // migrate from schema version 19 (what v1.8.33 shipped) to current.
            Database.Schema.migrate(driver, 19, Database.Schema.version).await()

            val results = database.historyViewQueries.history("").awaitAsList()
            results.size shouldBe 1
            results.single().lastPageRead shouldBe 42L
        } finally {
            driver.close()
        }
    }

    private fun Throwable.messageChain(): String =
        generateSequence(this) { it.cause }.joinToString("\n") { it.message.orEmpty() }

    private companion object {
        // The CREATE VIEW statement of migration 18 (18.sqm), verbatim: the
        // last recreation of historyView before PR #23 changed the .sq file,
        // and therefore the definition persisted on every upgraded install.
        const val MIGRATION_18_HISTORY_VIEW = """
CREATE VIEW historyView AS
SELECT
    history.id AS id,
    manga.id AS mangaId,
    chapter.id AS chapterId,
    coalesce(manga.user_title, manga.remote_title) AS title,
    manga.remote_cover AS thumbnailUrl,
    manga.source_id AS sourceId,
    manga.user_favorite_at IS NOT NULL AS favorite,
    manga.state_cover_last_modified AS coverLastModified,
    chapter.remote_chapter_number AS chapterNumber,
    history.read_at AS readAt,
    history.read_duration AS readDuration,
    max_read.read_at AS maxReadAt,
    max_read.chapter_id AS maxReadAtChapterId
FROM manga
JOIN chapter
ON manga.id = chapter.manga_id
JOIN history
ON chapter.id = history.chapter_id
JOIN (
    SELECT manga_id, chapter_id, MAX(read_at) AS read_at
    FROM history
    GROUP BY manga_id
) AS max_read
ON chapter.manga_id = max_read.manga_id
"""
    }
}
