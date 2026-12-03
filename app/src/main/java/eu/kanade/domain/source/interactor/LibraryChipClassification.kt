package eu.kanade.domain.source.interactor

import tachiyomi.domain.library.model.LibraryManga

/**
 * Library Home chip membership for a single title. This is the ONE predicate the
 * Library Home uses for both chip filtering and chip counts, so a count can never
 * disagree with what tapping the chip shows.
 *
 * Source tags (user-tagged or built-in, installed or stub) always win. Only when a
 * title's source resolved into NEITHER set does the per-title genre fallback fire:
 * a genre entry of "Comic"/"Comics" (trimmed, case-insensitive) puts the title under
 * Comics. There is deliberately no manga-side genre fallback — absence of evidence
 * is not evidence.
 */
fun LibraryManga.isMangaChipMember(tags: SourceTags): Boolean {
    return manga.source in tags.mangaSourceIds
}

fun LibraryManga.isComicsChipMember(tags: SourceTags): Boolean {
    if (manga.source in tags.comicsSourceIds) return true
    val sourceUntagged = manga.source !in tags.comicsSourceIds &&
        manga.source !in tags.mangaSourceIds
    return sourceUntagged && hasComicGenre()
}

private fun LibraryManga.hasComicGenre(): Boolean {
    return manga.genre?.any { entry ->
        val normalized = entry.trim()
        normalized.equals("Comic", ignoreCase = true) ||
            normalized.equals("Comics", ignoreCase = true)
    } ?: false
}
