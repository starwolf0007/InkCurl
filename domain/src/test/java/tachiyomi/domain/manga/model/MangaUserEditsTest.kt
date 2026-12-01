package tachiyomi.domain.manga.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class MangaUserEditsTest {

    private fun manga(
        remoteAuthor: String? = "Source Author",
        userAuthor: String? = null,
        dismissed: String = "",
    ): Manga = Manga.create().copy(
        title = userAuthor ?: remoteAuthor.orEmpty(),
        author = userAuthor ?: remoteAuthor,
        remoteTitle = "A Book",
        remoteAuthor = remoteAuthor,
        userEdits = MangaUserEdits(author = userAuthor, dismissedSuggestions = dismissed),
    )

    @Test
    fun `No lock, no suggestion, however the source moves`() {
        manga(userAuthor = null).pendingMetadataSuggestions() shouldBe emptyList()
    }

    @Test
    fun `Locked field matching the source gives no suggestion`() {
        manga(userAuthor = "Source Author").pendingMetadataSuggestions() shouldBe emptyList()
    }

    @Test
    fun `Locked field the source has moved away from is a suggestion`() {
        val suggestions = manga(userAuthor = "His Author").pendingMetadataSuggestions()
        suggestions.size shouldBe 1
        suggestions.single().field shouldBe MetadataField.AUTHOR
        suggestions.single().sourceValue shouldBe "Source Author"
    }

    @Test
    fun `A dismissed suggestion is not offered again for the same source value`() {
        val first = manga(userAuthor = "His Author").pendingMetadataSuggestions().single()
        val dismissed = MangaUserEdits.valueHash("Source Author")
        dismissed shouldBe first.sourceValueHash

        manga(userAuthor = "His Author", dismissed = "author:$dismissed")
            .pendingMetadataSuggestions() shouldBe emptyList()
    }

    @Test
    fun `A dismissed suggestion returns when the source value changes again`() {
        val dismissed = MangaUserEdits.valueHash("Source Author")
        val suggestions = manga(
            remoteAuthor = "Yet Another Author",
            userAuthor = "His Author",
            dismissed = "author:$dismissed",
        ).pendingMetadataSuggestions()
        suggestions.size shouldBe 1
        suggestions.single().sourceValue shouldBe "Yet Another Author"
    }

    @Test
    fun `Releasing the lock ends the suggestion`() {
        val edits = MangaUserEdits(author = "His Author").withFieldCleared(MetadataField.AUTHOR)
        edits.author shouldBe null
        manga(userAuthor = edits.author).pendingMetadataSuggestions() shouldBe emptyList()
    }

    @Test
    fun `Dismissal is remembered per field`() {
        val edits = MangaUserEdits(author = "His Author")
            .withDismissed(MetadataField.AUTHOR, "abc123")
        edits.dismissedHashes() shouldBe mapOf("author" to "abc123")
        edits.withDismissed(MetadataField.TITLE, "def456").dismissedHashes() shouldBe
            mapOf("author" to "abc123", "title" to "def456")
    }

    @Test
    fun `Genre suggestions compare the joined lists`() {
        val book = Manga.create().copy(
            genre = listOf("Action", "Drama"),
            remoteGenre = listOf("Action", "Comedy"),
            userEdits = MangaUserEdits(genre = listOf("Action", "Drama")),
        )
        val suggestions = book.pendingMetadataSuggestions()
        suggestions.size shouldBe 1
        suggestions.single().field shouldBe MetadataField.GENRE
        suggestions.single().sourceValue shouldBe "Action, Comedy"
    }

    @Test
    fun `Status suggestions compare the status numbers`() {
        val book = Manga.create().copy(
            status = 1L,
            remoteStatus = 2L,
            userEdits = MangaUserEdits(status = 1L),
        )
        val suggestions = book.pendingMetadataSuggestions()
        suggestions.size shouldBe 1
        suggestions.single().field shouldBe MetadataField.STATUS
        suggestions.single().sourceValue shouldBe "2"
    }
}

class MangaUserEditsSeedingTest {

    private fun book(remoteAuthor: String? = "Source Author"): Manga = Manga.create().copy(
        title = "A Book",
        remoteTitle = "A Book",
        remoteAuthor = remoteAuthor,
    )

    @Test
    fun `A fresh lock is seeded, so it raises no suggestion for the edit itself`() {
        val edits = MangaUserEdits(author = "His Author")
            .seededAgainst(previous = MangaUserEdits(), manga = book())
        val seeded = book().copy(
            author = "His Author",
            userEdits = edits,
        )
        seeded.pendingMetadataSuggestions() shouldBe emptyList()
    }

    @Test
    fun `After seeding, a later source move raises the suggestion`() {
        val edits = MangaUserEdits(author = "His Author")
            .seededAgainst(previous = MangaUserEdits(), manga = book())
        val moved = book(remoteAuthor = "New Source Author").copy(
            author = "His Author",
            userEdits = edits,
        )
        moved.pendingMetadataSuggestions().size shouldBe 1
    }

    @Test
    fun `An unchanged lock is not re-seeded, so a pending suggestion survives a save`() {
        val edits = MangaUserEdits(author = "His Author", dismissedSuggestions = "")
        val reseeded = edits.seededAgainst(previous = edits, manga = book(remoteAuthor = "Moved"))
        reseeded.dismissedSuggestions shouldBe ""
    }
}
