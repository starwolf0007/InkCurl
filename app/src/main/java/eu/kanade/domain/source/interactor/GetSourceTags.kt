package eu.kanade.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import tachiyomi.domain.source.service.SourceManager

/**
 * Resolves which sources count as "comics" sources and which count as "manga"
 * sources. One tag system, two consumers: the Library Home chips and Get New Stories scoping.
 *
 * Resolution covers installed sources AND stub sources (sources known to the library
 * whose extension is not installed on this device), so a title synced from another
 * device can be classified before its source is ever installed here. Stubs with a
 * blank name/lang simply cannot match the built-in lists — that is fine.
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
            userComicsIds to sources
        }.map { (userComicsIds, sources) ->
            resolve(userComicsIds, sources + sourceManager.getStubSources())
        }
    }

    suspend fun await(): SourceTags {
        return resolve(
            preferences.comicsSources.get(),
            sourceManager.getAll() + sourceManager.getStubSources(),
        )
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
            // The real source name has spaces; the unspaced entry above never matches it.
            "read comics online" to "en",
            "read all comics" to "en",
            "readallcomics" to "en",
            "viewcomics" to "en",
            "comic book plus" to "en",
            "digital comic museum" to "en",
            "getcomics" to "en",
            "batcave" to "en",
            "globalcomix" to "en",
            // Mixed sources: carry comics and manga, so they live in both sets.
            "kagane" to "en",
            "comix" to "en",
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
            "bookwalker" to "en",
            "colorized mangas" to "en",
            "comic asura" to "en",
            // Mixed sources: carry manga and comics, so they live in both sets.
            "kagane" to "en",
            "comix" to "en",
        )
    }
}

data class SourceTags(
    val comicsSourceIds: Set<Long>,
    val mangaSourceIds: Set<Long>,
)
