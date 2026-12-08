package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.manga.model.toDomainManga
import tachiyomi.domain.manga.model.Manga
import java.util.Locale

/** Live discovery for installed catalogues only; no health probes, external index or telemetry. */
@Inject
class StorefrontFeed {

    suspend fun load(
        sources: List<CatalogueSource>,
        owned: Set<Pair<Long, String>>,
        latest: Boolean = false,
    ): List<Manga> = coroutineScope {
        val slots = Semaphore(3)
        val pages = sources.filter { !latest || it.supportsLatest }.map { source ->
            async {
                slots.withPermit {
                    try {
                        withTimeoutOrNull(8_000) {
                            val page = if (latest) source.getLatestUpdates(1) else source.getPopularManga(1)
                            page.mangas.take(30)
                                .map { it.toDomainManga(source.id) }
                        }.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Extensions are independent. Do not let a broken source blank the feed.
                        emptyList()
                    }
                }
            }
        }.awaitAll()
        storefrontCandidates(pages, owned)
    }
}

private val storefrontWhitespace = Regex("\\s+")

internal fun storefrontCandidates(
    pages: List<List<Manga>>,
    owned: Set<Pair<Long, String>>,
): List<Manga> {
    val entries = mutableSetOf<Pair<Long, String>>()
    val works = mutableSetOf<Pair<String, String>>()
    return buildList {
        for (rank in 0 until (pages.maxOfOrNull { it.size } ?: 0)) {
            for (page in pages) {
                val manga = page.getOrNull(rank) ?: continue
                if (manga.title.isBlank() || manga.url.isBlank()) continue
                val entry = manga.source to manga.url
                if (entry in owned || !entries.add(entry)) continue
                val author = manga.author?.trim()?.lowercase(Locale.ROOT)
                val title = manga.title.trim().replace(storefrontWhitespace, " ").lowercase(Locale.ROOT)
                // Only collapse across providers when both title and author identify the work.
                if (!author.isNullOrBlank() && !works.add(title to author)) continue
                add(manga)
            }
        }
    }
}

/** Uses only explicit source genres and local favorites. Cold starts do not imply personalization. */
internal fun storefrontForYou(candidates: List<Manga>, favorites: List<Manga>): List<Manga> {
    fun tags(manga: Manga): Set<String> = manga.genre.orEmpty().asSequence()
        .map { it.trim().lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .toSet()

    val weights = favorites.flatMap { tags(it) }.groupingBy { it }.eachCount()
    val owned = favorites.mapTo(mutableSetOf()) { it.source to it.url }
    return candidates.asSequence()
        .filterNot { (it.source to it.url) in owned }
        .map { it to tags(it).sumOf { tag -> weights[tag] ?: 0 } }
        .filter { (_, weight) -> weight > 0 }
        .sortedByDescending { (_, weight) -> weight }
        .take(12)
        .map { (manga, _) -> manga }
        .toList()
}

enum class StorefrontGenre {
    Action,
    Fantasy,
    Romance,
    ;

    fun matches(manga: Manga): Boolean = manga.genre.orEmpty().any { it.trim().equals(name, ignoreCase = true) }
}

data class StorefrontState(
    val titles: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val offline: Boolean = false,
    val latest: List<Manga> = emptyList(),
    val forYou: List<Manga> = emptyList(),
    val loadingLatest: Boolean = false,
)
