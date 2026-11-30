package eu.kanade.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import tachiyomi.domain.source.service.SourceManager

/**
 * Resolves which installed sources count as "comics" sources and which count as "manga"
 * sources. One tag system, two consumers: the Library Home chips and Get New Stories scoping.
 *
 * A source is comics when the user tagged it (stored by id in [SourcePreferences.comicsSources],
 * same fragility tolerance as pins) or when it matches the built-in starter list. The built-in
 * lists are matched by source name + lang at runtime — never by raw source id, because Mihon
 * source ids are generated from name/lang/version and can change on extension updates.
 *
 * A source may resolve into both sets (mixed sources carry both manga and comics); a source in
 * neither set is untagged and only shows up under "All".
 */
@Inject
class GetSourceTags(
    private val sourceManager: SourceManager,
    private val preferences: SourcePreferences,
) {

    fun subscribe(): Flow<SourceTags> {
        return combine(
            preferences.comicsSources.changes(),
            sourceManager.sources,
        ) { userComicsIds, sources ->
            resolve(userComicsIds, sources)
        }
    }

    suspend fun await(): SourceTags {
        return resolve(preferences.comicsSources.get(), sourceManager.getAll())
    }

    private fun resolve(userComicsIds: Set<String>, sources: List<Source>): SourceTags {
        val comics = mutableSetOf<Long>()
        val manga = mutableSetOf<Long>()
        sources.forEach { source ->
            if ("${source.id}" in userComicsIds) {
                comics += source.id
            }
            val key = source.name.trim().lowercase() to source.lang.lowercase()
            if (key in BUILT_IN_COMICS_SOURCES) {
                comics += source.id
            }
            if (key in BUILT_IN_MANGA_SOURCES) {
                manga += source.id
            }
        }
        return SourceTags(comicsSourceIds = comics, mangaSourceIds = manga)
    }

    companion object {
        /** Well-known comics sources, matched by (lowercased name, lang). Never raw ids. */
        private val BUILT_IN_COMICS_SOURCES: Set<Pair<String, String>> = setOf(
            "comicextra" to "en",
            "readcomiconline" to "en",
            "read all comics" to "en",
            "readallcomics" to "en",
            "viewcomics" to "en",
            "comic book plus" to "en",
            "digital comic museum" to "en",
            "getcomics" to "en",
        )

        /** Well-known manga sources, matched by (lowercased name, lang). Never raw ids. */
        private val BUILT_IN_MANGA_SOURCES: Set<Pair<String, String>> = setOf(
            "mangadex" to "en",
            "mangafire" to "en",
            "weeb central" to "en",
            "asura scans" to "en",
            "bato.to" to "en",
            "mangakakalot" to "en",
            "flame comics" to "en",
            "comick" to "en",
        )
    }
}

data class SourceTags(
    val comicsSourceIds: Set<Long>,
    val mangaSourceIds: Set<Long>,
)
