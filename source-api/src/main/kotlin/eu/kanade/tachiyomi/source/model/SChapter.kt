@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SChapter : Serializable {

    var url: String

    var name: String

    /**
     * Thumbnail image of the chapter.
     *
     * @since tachiyomix 1.7
     */
    var thumbnail: Thumbnail?

    /**
     * Volume number as string.
     *
     * @since tachiyomix 1.7
     */
    var volume: String?

    @Deprecated("Provide SChapter.number instead")
    var chapter_number: Float

    /**
     * Chapter number as string.
     *
     * @since tachiyomix 1.7
     */
    var number: String?

    @Deprecated("Provide SChapter.scanlators instead")
    var scanlator: String?

    /**
     * Scanlator group names.
     *
     * @since tachiyomix 1.7
     */
    var scanlators: List<String>

    var date_upload: Long

    /**
     * Language of the chapter content (IETF BCP 47).
     *
     * @since tachiyomix 1.7
     */
    var language: String?

    /**
     * Access state of the chapter.
     *
     * @since tachiyomix 1.7
     */
    var contentAccess: ContentAccess

    /**
     * Optional note shown with the chapter.
     *
     * @since tachiyomix 1.7
     */
    var note: String?

    /**
     * Counts for the chapter.
     *
     * @since tachiyomix 1.7
     */
    var stats: Stats

    /**
     * Whether the chapter has background music.
     *
     * @since tachiyomix 1.7
     */
    var hasMusic: Boolean

    /**
     * Extra metadata associated with the chapter.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    fun copyFrom(other: SChapter) {
        name = other.name
        url = other.url
        date_upload = other.date_upload
        chapter_number = other.chapter_number
        number = other.number
        scanlator = other.scanlator
        scanlators = other.scanlators
        thumbnail = other.thumbnail
        volume = other.volume
        language = other.language
        contentAccess = other.contentAccess
        note = other.note
        stats = other.stats
        hasMusic = other.hasMusic
        memo = other.memo
    }

    class Thumbnail(
        val url: String,
        val aspectRatio: Double = 1.0,
    )

    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
    )

    sealed interface ContentAccess {
        data object Open : ContentAccess
        data object Unlocked : ContentAccess
        data object Locked : ContentAccess
        // Scheduled left out of first pass (needs Instant); treat as Locked + note for now
    }

    companion object {
        fun create(): SChapter {
            return SChapterImpl()
        }
    }
}
