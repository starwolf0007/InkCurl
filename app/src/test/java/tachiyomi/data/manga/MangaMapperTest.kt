package tachiyomi.data.manga

import eu.kanade.tachiyomi.source.model.UpdateStrategy
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * The mapper is the one choke point of the metadata layer: his value wins per
 * field, the source's value is the fallback, and the raw source values ride
 * along untouched for the code that must talk to the source.
 */
@Execution(ExecutionMode.CONCURRENT)
class MangaMapperTest {

    private fun map(
        userTitle: String? = null,
        userAuthor: String? = null,
        userGenre: List<String>? = null,
        userStatus: Long? = null,
    ) = MangaMapper.mapManga(
        id = 7L,
        sourceId = 42L,
        remoteUrl = "https://example.invalid/book",
        remoteTitle = "Source Title",
        remoteAuthor = "Source Author",
        remoteArtist = "Source Artist",
        remoteDescription = "Source description",
        remoteGenre = listOf("Action"),
        remoteStatus = 1L,
        remoteCover = null,
        remoteUpdateStrategy = UpdateStrategy.ALWAYS_UPDATE,
        remoteMemo = JsonObject(emptyMap()),
        userFavoriteAt = null,
        userNotes = "",
        userReaderFlags = 0L,
        userChapterFlags = 0L,
        stateChapterLastUpdate = null,
        stateChapterNextUpdate = null,
        stateChapterFetchInterval = 0L,
        stateCoverLastModified = 0L,
        stateInitialized = true,
        userTitle = userTitle,
        userAuthor = userAuthor,
        userArtist = null,
        userDescription = null,
        userGenre = userGenre,
        userStatus = userStatus,
        userDismissedSuggestions = "",
    )

    @Test
    fun `Without his layer, the source values show`() {
        val manga = map()
        manga.title shouldBe "Source Title"
        manga.author shouldBe "Source Author"
        manga.artist shouldBe "Source Artist"
        manga.description shouldBe "Source description"
        manga.genre shouldBe listOf("Action")
        manga.status shouldBe 1L
        manga.userEdits.hasEdits shouldBe false
    }

    @Test
    fun `His values win per field, untouched fields keep following the source`() {
        val manga = map(userTitle = "His Title", userStatus = 2L)
        manga.title shouldBe "His Title"
        manga.status shouldBe 2L
        manga.author shouldBe "Source Author"
        manga.genre shouldBe listOf("Action")
    }

    @Test
    fun `The raw source values stay available beside his layer`() {
        val manga = map(userTitle = "His Title", userAuthor = "His Author")
        manga.remoteTitle shouldBe "Source Title"
        manga.remoteAuthor shouldBe "Source Author"
        manga.userEdits.title shouldBe "His Title"
        manga.userEdits.author shouldBe "His Author"
    }

    @Test
    fun `A locked empty genre list is a real value, not a fallback`() {
        val manga = map(userGenre = emptyList())
        manga.genre shouldBe emptyList()
        manga.remoteGenre shouldBe listOf("Action")
    }
}
