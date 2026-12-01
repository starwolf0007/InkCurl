package eu.kanade.tachiyomi.data.track.mangaupdates

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MURecord
import eu.kanade.tachiyomi.data.track.mangaupdates.dto.MUSearchResult
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.parseAs
import eu.kanade.tachiyomi.util.lang.htmlDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.injectLazy

/**
 * MangaUpdates as a metadata fill source for Edit info. Unlike the MangaUpdates
 * tracker next door, this needs no account and no sign-in: the series search
 * endpoint is public, so it can always be offered alongside the signed-in
 * trackers. It deliberately shares nothing with the tracker's authenticated
 * client — a fill must never depend on, or disturb, his tracker session.
 */
@Inject
@SingleIn(AppScope::class)
class MangaUpdatesFillSource(
    private val networkHelper: NetworkHelper,
) {
    private val json: Json by injectLazy()

    suspend fun search(query: String): List<MURecord> {
        // Same request the tracker's search sends (drama CDs and novels are
        // filtered out there too — neither belongs in a comics reader).
        val body = buildJsonObject {
            put("search", query)
            put(
                "filter_types",
                buildJsonArray {
                    add("drama cd")
                    add("novel")
                },
            )
        }

        return withContext(Dispatchers.IO) {
            with(json) {
                networkHelper.client.newCall(
                    POST(
                        url = "$BASE_URL/v1/series/search",
                        body = body.toString().toRequestBody(CONTENT_TYPE),
                    ),
                )
                    .awaitSuccess()
                    .parseAs<MUSearchResult>()
                    .results
                    .map { it.record.decodedForFill() }
            }
        }
    }

    /**
     * Titles and descriptions arrive with HTML entities (and the odd tag);
     * decode them here, at the network boundary — the same place the tracker
     * path decodes (MURecord.toTrackSearch) — so the record-to-form mapping
     * downstream stays a pure field mapping.
     */
    private fun MURecord.decodedForFill(): MURecord = copy(
        title = title?.htmlDecode(),
        description = description?.htmlDecode(),
    )

    companion object {
        private const val BASE_URL = "https://api.mangaupdates.com"

        private val CONTENT_TYPE = "application/json".toMediaType()
    }
}
