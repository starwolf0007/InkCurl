package eu.kanade.tachiyomi.ui.manga.editinfo

import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUAuthor
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUGenre
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUImage
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MURecord
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUSearchResult
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUUrl
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * The MangaUpdates fill mapping. The fixture is modelled on the verified live
 * hit for Bryan's test title (Nov 30, 2026): MangaUpdates types its credits
 * per person, carries the genres trackers never return, and describes status
 * as a sentence. The mapping must keep authors and artists apart, carry the
 * genres through, hand the status sentence to the shared text matcher, and
 * leave anything missing empty — an empty fill is a no-op in the form.
 */
@Execution(ExecutionMode.CONCURRENT)
class MangaUpdatesFillTest {

    private val testTitleRecord = MURecord(
        seriesId = 1985001L,
        title = "My Nights Shine Brighter Than Your Days",
        description = "A political thriller manhwa.",
        image = MUImage(url = MUUrl(original = "https://cdn.example.invalid/cover.jpg")),
        type = "Manhwa",
        year = "2011",
        genres = listOf(
            MUGenre("Drama"),
            MUGenre("Mature"),
            MUGenre("Mystery"),
            MUGenre("Seinen"),
        ),
        status = "2 Volumes (Complete) / 102 Chapters (Complete)",
        authors = listOf(
            MUAuthor(name = "HAN Dong-Woo", type = "Author"),
            MUAuthor(name = "BOHA", type = "Artist"),
            MUAuthor(name = "Byeongsoo", type = "Artist"),
        ),
    )

    @Test
    fun `Authors and artists stay separated by their MangaUpdates type`() {
        val result = testTitleRecord.toFillSearchResult()
        result.authors shouldBe listOf("HAN Dong-Woo")
        result.artists shouldBe listOf("BOHA", "Byeongsoo")
    }

    @Test
    fun `Genres map through in order`() {
        val result = testTitleRecord.toFillSearchResult()
        result.genres shouldBe listOf("Drama", "Mature", "Mystery", "Seinen")
    }

    @Test
    fun `Title, summary, cover and source label are carried`() {
        val result = testTitleRecord.toFillSearchResult()
        result.trackerName shouldBe "MangaUpdates"
        result.title shouldBe "My Nights Shine Brighter Than Your Days"
        result.summary shouldBe "A political thriller manhwa."
        result.coverUrl shouldBe "https://cdn.example.invalid/cover.jpg"
        // Display-only pick helpers: the type helps tell records apart in the
        // list, and the marker lets the dialog group fill results apart from
        // tracker results. Neither is ever filled into the form.
        result.type shouldBe "Manhwa"
        result.fromMangaUpdatesFill shouldBe true
    }

    @Test
    fun `The free-text status maps to Completed through the shared matcher`() {
        val result = testTitleRecord.toFillSearchResult()
        result.publishingStatus shouldBe "2 Volumes (Complete) / 102 Chapters (Complete)"
        publishingStatusToMangaStatus(result.publishingStatus) shouldBe SManga.COMPLETED.toLong()
    }

    @Test
    fun `An unmapped status text leaves the form status alone`() {
        publishingStatusToMangaStatus("Unknown at this time") shouldBe null
        publishingStatusToMangaStatus("") shouldBe null
    }

    @Test
    fun `The release year is ignored - it has nowhere to live in the app`() {
        val otherYear = testTitleRecord.copy(year = "1999")
        testTitleRecord.toFillSearchResult() shouldBe otherYear.toFillSearchResult()
    }

    @Test
    fun `A record with nothing in it maps to an all-empty, no-op fill`() {
        val result = MURecord().toFillSearchResult()
        result.title shouldBe ""
        result.authors shouldBe emptyList()
        result.artists shouldBe emptyList()
        result.genres shouldBe emptyList()
        result.summary shouldBe ""
        result.publishingStatus shouldBe ""
        result.coverUrl shouldBe ""
        publishingStatusToMangaStatus(result.publishingStatus) shouldBe null
    }

    @Test
    fun `A search response in the API's shape parses into the record fields`() {
        val payload = """
            {
              "total_hits": 1,
              "results": [
                {
                  "record": {
                    "series_id": 1985001,
                    "title": "My Nights Shine Brighter Than Your Days",
                    "url": "https://www.mangaupdates.com/series/example",
                    "description": "A political thriller manhwa.",
                    "image": {
                      "url": { "original": "https://cdn.example.invalid/cover.jpg", "thumb": "https://cdn.example.invalid/thumb.jpg" },
                      "height": 350,
                      "width": 250
                    },
                    "type": "Manhwa",
                    "year": "2011",
                    "genres": [
                      { "genre": "Drama" },
                      { "genre": "Mature" },
                      { "genre": "Mystery" },
                      { "genre": "Seinen" }
                    ],
                    "status": "2 Volumes (Complete) / 102 Chapters (Complete)",
                    "licensed": false,
                    "associated": [ { "title": "Nae Bam-eun Dangsin-ui Nat-boda Bitnanda" } ],
                    "authors": [
                      { "name": "HAN Dong-Woo", "type": "Author" },
                      { "name": "BOHA", "type": "Artist" },
                      { "name": "Byeongsoo", "type": "Artist" }
                    ]
                  },
                  "hit_title": "My Nights Shine Brighter Than Your Days"
                }
              ]
            }
        """.trimIndent()

        val json = Json { ignoreUnknownKeys = true }
        val record = json.decodeFromString<MUSearchResult>(payload).results.single().record
        val result = record.toFillSearchResult()
        result.authors shouldBe listOf("HAN Dong-Woo")
        result.artists shouldBe listOf("BOHA", "Byeongsoo")
        result.genres shouldBe listOf("Drama", "Mature", "Mystery", "Seinen")
        publishingStatusToMangaStatus(result.publishingStatus) shouldBe SManga.COMPLETED.toLong()
    }

    @Test
    fun `Missing genres and status keys fall back to empty, extra keys are ignored`() {
        // Sparse records exist in the wild: no genres/status keys at all, and
        // extra keys inside a genre object. Defaults must carry the record,
        // the same way the app's Json (ignoreUnknownKeys + explicitNulls off)
        // already carries the tracker flows.
        val payload = """
            {
              "results": [
                {
                  "record": {
                    "series_id": 42,
                    "title": "Sparse Series",
                    "genres": [ { "genre": "Action", "votes": 17 } ],
                    "authors": [ { "name": "Someone", "type": "Author" } ]
                  }
                },
                {
                  "record": {
                    "series_id": 43,
                    "title": "Bare Series",
                    "authors": []
                  }
                }
              ]
            }
        """.trimIndent()

        val json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
        val records = json.decodeFromString<MUSearchResult>(payload).results.map { it.record }
        records[0].toFillSearchResult().genres shouldBe listOf("Action")
        records[0].toFillSearchResult().publishingStatus shouldBe ""
        val bare = records[1].toFillSearchResult()
        bare.genres shouldBe emptyList()
        bare.authors shouldBe emptyList()
        publishingStatusToMangaStatus(bare.publishingStatus) shouldBe null
    }
}
