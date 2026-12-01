package tachiyomi.domain.manga.model

import kotlinx.serialization.Serializable

/**
 * The reader's own metadata layer for one book, stored in the manga row's `user_*`
 * columns next to his notes.
 *
 * Every field is nullable, and null is meaningful: it says "no opinion — follow the
 * source". A non-null field is a value he set by hand (or accepted from a search fill),
 * and it is *locked*: it wins over the source's value wherever the book's info is
 * shown, per field, and a source refresh can never overwrite it — refreshes only ever
 * write the `remote_*` columns. Clearing a field back to null hands it back to the
 * source.
 *
 * [dismissedSuggestions] remembers which source values he has already turned down as
 * suggestions, as `field:hash` pairs joined by `;`. A source value whose hash is
 * recorded is not offered again; when the source value changes, its hash changes with
 * it and the new value is offered afresh.
 */
@Serializable
data class MangaUserEdits(
    val title: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val description: String? = null,
    val genre: List<String>? = null,
    val status: Long? = null,
    val dismissedSuggestions: String = "",
) {
    val hasEdits: Boolean
        get() = title != null || author != null || artist != null ||
            description != null || genre != null || status != null

    fun dismissedHashes(): Map<String, String> {
        if (dismissedSuggestions.isBlank()) return emptyMap()
        return dismissedSuggestions.split(';').mapNotNull { entry ->
            val parts = entry.split(':', limit = 2)
            if (parts.size == 2) parts[0] to parts[1] else null
        }.toMap()
    }

    fun withDismissed(field: MetadataField, sourceValueHash: String): MangaUserEdits {
        val dismissed = dismissedHashes() + (field.key to sourceValueHash)
        return copy(
            dismissedSuggestions = dismissed.entries.joinToString(";") { (k, v) -> "$k:$v" },
        )
    }

    /**
     * Marks the source's current value as already seen for every field whose lock
     * changed in this save. A lock is born disagreeing with the source — that
     * disagreement is his own edit, not news. A suggestion should only appear when
     * the source moves again after the edit. An absent source value seeds as the
     * empty value, matching how the suggestion check hashes it.
     */
    fun seededAgainst(previous: MangaUserEdits, manga: Manga): MangaUserEdits {
        var result = this
        fun seed(field: MetadataField, changed: Boolean, remoteValue: String?) {
            if (changed) {
                result = result.withDismissed(field, valueHash(remoteValue))
            }
        }
        seed(MetadataField.TITLE, previous.title != title, manga.remoteTitle)
        seed(MetadataField.AUTHOR, previous.author != author, manga.remoteAuthor)
        seed(MetadataField.ARTIST, previous.artist != artist, manga.remoteArtist)
        seed(MetadataField.DESCRIPTION, previous.description != description, manga.remoteDescription)
        seed(MetadataField.GENRE, previous.genre != genre, manga.remoteGenre?.joinToString(", "))
        seed(MetadataField.STATUS, previous.status != status, manga.remoteStatus.toString())
        return result
    }

    /**
     * Merges this layer with a backup's layer for a restore, this device first:
     * each field keeps this layer's lock where one exists and takes the backup's
     * where it doesn't, and the dismissal records union with this layer winning
     * per field. Serialized with the same ';' separator [dismissedHashes] reads.
     */
    fun mergedWith(backup: MangaUserEdits): MangaUserEdits = MangaUserEdits(
        title = title ?: backup.title,
        author = author ?: backup.author,
        artist = artist ?: backup.artist,
        description = description ?: backup.description,
        genre = genre ?: backup.genre,
        status = status ?: backup.status,
        dismissedSuggestions = (backup.dismissedHashes() + dismissedHashes())
            .entries.joinToString(";") { (field, hash) -> "$field:$hash" },
    )

    /** This layer with [field]'s lock released, so the source's value shows again. */
    fun withFieldCleared(field: MetadataField): MangaUserEdits = when (field) {
        MetadataField.TITLE -> copy(title = null)
        MetadataField.AUTHOR -> copy(author = null)
        MetadataField.ARTIST -> copy(artist = null)
        MetadataField.DESCRIPTION -> copy(description = null)
        MetadataField.GENRE -> copy(genre = null)
        MetadataField.STATUS -> copy(status = null)
    }

    companion object {
        /** Stable fingerprint of a source value, used to remember a dismissed suggestion. */
        fun valueHash(value: String?): String = (value ?: "").hashCode().toString(16)
    }
}

/** One metadata field that can carry a reader edit. [key] is its stable storage name. */
enum class MetadataField(val key: String) {
    TITLE("title"),
    AUTHOR("author"),
    ARTIST("artist"),
    DESCRIPTION("description"),
    GENRE("genre"),
    STATUS("status"),
}

/**
 * A source value that now disagrees with one of the reader's locked fields. It is only
 * ever an offer: accepting it releases the lock so the source value shows; ignoring it
 * records the value's hash in [MangaUserEdits.dismissedSuggestions]. It never, on its
 * own, changes what the book shows.
 */
data class MetadataSuggestion(
    val field: MetadataField,
    /** The source's current value, rendered for display (genres joined, status as its number). */
    val sourceValue: String?,
    val sourceValueHash: String,
)

/**
 * The pending suggestions for this book: one per locked field whose source value has
 * moved away from the reader's value and whose current hash he has not dismissed.
 */
fun Manga.pendingMetadataSuggestions(): List<MetadataSuggestion> {
    val dismissed = userEdits.dismissedHashes()

    fun suggestion(field: MetadataField, userValue: String?, remoteValue: String?): MetadataSuggestion? {
        if (userValue == null) return null
        if (userValue == (remoteValue ?: "")) return null
        val hash = MangaUserEdits.valueHash(remoteValue)
        if (dismissed[field.key] == hash) return null
        return MetadataSuggestion(field, remoteValue, hash)
    }

    return listOfNotNull(
        suggestion(MetadataField.TITLE, userEdits.title, remoteTitle),
        suggestion(MetadataField.AUTHOR, userEdits.author, remoteAuthor),
        suggestion(MetadataField.ARTIST, userEdits.artist, remoteArtist),
        suggestion(MetadataField.DESCRIPTION, userEdits.description, remoteDescription),
        suggestion(
            MetadataField.GENRE,
            userEdits.genre?.joinToString(GENRE_SEPARATOR),
            remoteGenre?.joinToString(GENRE_SEPARATOR),
        ),
        suggestion(MetadataField.STATUS, userEdits.status?.toString(), remoteStatus.toString()),
    )
}

private const val GENRE_SEPARATOR = ", "
