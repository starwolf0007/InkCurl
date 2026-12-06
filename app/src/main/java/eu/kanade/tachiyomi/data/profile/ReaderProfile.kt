package eu.kanade.tachiyomi.data.profile

import tachiyomi.domain.library.model.LibraryManga

internal data class ReaderProfile(
    val displayName: String = "",
    val avatar: ReaderAvatar = ReaderAvatar.Book,
) {
    companion object {
        const val MAX_NAME_LENGTH = 48

        fun normalizeName(name: String): String = name.replace('\n', ' ').replace('\r', ' ').trim()

        fun isNameValid(name: String): Boolean = normalizeName(name).let {
            it.codePointCount(0, it.length) <= MAX_NAME_LENGTH
        }
    }
}

internal enum class ReaderAvatar(val key: String) {
    Book("book"),
    Moon("moon"),
    Lantern("lantern"),
    Mountain("mountain"),
}

/** Stable identity and award date for future story badges. This slice has no awards. */
internal data class ReaderBadge(val id: String, val earnedAtMillis: Long)

internal data class ReaderProfileStats(
    val libraryChaptersRead: Long? = null,
    val recordedReadMillis: Long? = null,
    val favoriteGenres: List<String> = emptyList(),
    val favoriteAuthors: List<String> = emptyList(),
)

internal fun readerProfileStats(library: List<LibraryManga>?, durationMillis: Long?): ReaderProfileStats {
    val titles = library?.distinctBy { it.id }
    return ReaderProfileStats(
        libraryChaptersRead = titles?.sumOf { it.readCount },
        recordedReadMillis = durationMillis?.takeIf { it > 0 },
        favoriteGenres = titles?.favorites { it.manga.genre.orEmpty() }.orEmpty(),
        favoriteAuthors = titles?.favorites { listOfNotNull(it.manga.author) }.orEmpty(),
    )
}

private fun List<LibraryManga>.favorites(tags: (LibraryManga) -> List<String>): List<String> {
    val counts = mutableMapOf<String, Long>()
    val labels = mutableMapOf<String, String>()
    for (title in this) {
        if (title.readCount <= 0) continue
        val names = tags(title).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
        for (name in names) {
            val key = name.lowercase()
            counts[key] = counts.getOrDefault(key, 0L) + title.readCount
            val previous = labels[key]
            if (previous == null || name < previous) labels[key] = name
        }
    }
    return counts.keys.sortedWith(compareByDescending<String> { counts[it] }.thenBy { it })
        .take(3)
        .map(labels::getValue)
}
