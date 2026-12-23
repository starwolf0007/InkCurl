@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SManga : Serializable {

    var url: String

    var title: String

    /**
     * Alternative titles for the manga.
     *
     * @since tachiyomix 1.7
     */
    var altTitles: List<String>

    var thumbnail_url: String?

    /**
     * URL of the manga's banner image.
     *
     * @since tachiyomix 1.7
     */
    var banner: String?

    var artist: String?

    var author: String?

    var status: Int

    /**
     * Primary language of the manga (IETF BCP 47).
     *
     * @since tachiyomix 1.7
     */
    var language: String?

    /**
     * Language the manga was originally published in (IETF BCP 47).
     *
     * @since tachiyomix 1.7
     */
    var originalLanguage: String?

    /**
     * Age-based content rating.
     *
     * @since tachiyomix 1.7
     */
    var contentRating: ContentRating?

    /**
     * Source-provided rating.
     *
     * @since tachiyomix 1.7
     */
    var rating: Rating?

    var description: String?

    @Deprecated("Provide SManga.genres instead")
    var genre: String?

    /**
     * Manga genres as a list.
     *
     * @since tachiyomix 1.7
     */
    var genres: List<String>

    /**
     * Links to other sites about the manga.
     *
     * @since tachiyomix 1.7
     */
    var externalLinks: List<ExternalLink>

    /**
     * Labelled information with no dedicated property.
     *
     * @since tachiyomix 1.7
     */
    var extraInfo: List<ExtraInfo>

    /**
     * Tracker ids keyed by tracker.
     *
     * @since tachiyomix 1.7
     */
    var trackers: Map<Tracker, String>

    /**
     * Counts for the whole manga.
     *
     * @since tachiyomix 1.7
     */
    var stats: Stats

    /**
     * Preferred reading mode from the source.
     *
     * @since tachiyomix 1.7
     */
    var readingMode: ReadingMode?

    var update_strategy: UpdateStrategy

    var initialized: Boolean

    /**
     * Extra metadata associated with the manga.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    fun getGenres(): List<String>? {
        if (genres.isNotEmpty()) return genres.distinct().filter { it.isNotBlank() }.ifEmpty { null }
        if (genre.isNullOrBlank()) return null
        return genre?.split(", ")?.map { it.trim() }?.filterNot { it.isBlank() }?.distinct()
    }

    fun copy() = create().also {
        it.url = url
        it.title = title
        it.altTitles = altTitles
        it.artist = artist
        it.author = author
        it.description = description
        it.genre = genre
        it.genres = genres
        it.status = status
        it.thumbnail_url = thumbnail_url
        it.banner = banner
        it.language = language
        it.originalLanguage = originalLanguage
        it.contentRating = contentRating
        it.rating = rating
        it.externalLinks = externalLinks
        it.extraInfo = extraInfo
        it.trackers = trackers
        it.stats = stats
        it.readingMode = readingMode
        it.update_strategy = update_strategy
        it.initialized = initialized
        it.memo = memo
    }

    class Rating(
        val score: Int,
        val votes: Int? = null,
    )

    class ExternalLink(
        val label: String,
        val url: String,
        val language: String? = null,
    )

    class ExtraInfo(
        val label: String,
        val value: String,
    )

    enum class Tracker {
        AniList,
        Bangumi,
        Comick,
        Hikka,
        Kitsu,
        MangaBaka,
        MangaUpdates,
        MyAnimeList,
        Shikimori,
        AnimePlanet,
        NovelUpdates,
    }

    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
        val followers: Long? = null,
    )

    enum class ContentRating {
        Everyone,
        Teen,
        Mature,
        Adults,
    }

    enum class ReadingMode {
        RightToLeft,
        LeftToRight,
        LongStrip,
    }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        /** The source stopped releasing the manga, while its publication goes on. @since tachiyomix 1.7 */
        const val DROPPED = 7

        /** The manga is announced but hasn't started publishing. @since tachiyomix 1.7 */
        const val UPCOMING = 8

        fun create(): SManga {
            return SMangaImpl()
        }
    }
}
