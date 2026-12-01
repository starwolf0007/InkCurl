package eu.kanade.tachiyomi.data.backup.models

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * His metadata layer travels in backups at proto 113-119, apart from the source
 * facts at 1-6, and comes back as a layer — never baked into the source values.
 */
@Execution(ExecutionMode.CONCURRENT)
class BackupMangaUserEditsTest {

    @Test
    fun `The layer restores apart from the source facts`() {
        val manga = BackupManga(
            source = 42L,
            url = "https://example.invalid/book",
            title = "Source Title",
            author = "Source Author",
            genre = listOf("Action"),
            status = 1,
            userTitle = "His Title",
            userAuthor = "His Author",
            userStatus = 2,
            userDismissedSuggestions = "author:abc123",
        ).getMangaImpl()

        manga.remoteTitle shouldBe "Source Title"
        manga.remoteAuthor shouldBe "Source Author"
        manga.remoteStatus shouldBe 1L
        manga.userEdits.title shouldBe "His Title"
        manga.userEdits.author shouldBe "His Author"
        manga.userEdits.status shouldBe 2L
        manga.userEdits.dismissedSuggestions shouldBe "author:abc123"
        // And what the app shows is his layer over the source
        manga.title shouldBe "His Title"
        manga.author shouldBe "His Author"
        manga.status shouldBe 2L
    }

    @Test
    fun `A backup from before the layer existed restores with no edits`() {
        val manga = BackupManga(
            source = 42L,
            url = "https://example.invalid/book",
            title = "Source Title",
        ).getMangaImpl()

        manga.userEdits.hasEdits shouldBe false
        manga.userEdits.dismissedSuggestions shouldBe ""
        manga.title shouldBe "Source Title"
        manga.remoteTitle shouldBe "Source Title"
    }
}
