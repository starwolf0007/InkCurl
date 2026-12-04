package eu.kanade.tachiyomi.data.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * Encodes and decodes the `inkcurl-sync.json` file body.
 *
 * Decoding never throws: a blank file is [ParseResult.Empty] (a fresh sync
 * file, safe to overwrite with the merged state), and anything unparseable is
 * [ParseResult.Corrupt] (the caller must leave local data untouched and must
 * not overwrite the file — its contents, however broken, are the only copy
 * of whatever the other device last wrote).
 *
 * H1 — unknown-field preservation: a plain serializable data class drops
 * any key it does not know, so a field written by a newer build would be
 * stripped by this build's next decode→encode pass. To prevent that, decode
 * also parses the raw text into a [JsonElement] tree, extracts the keys that
 * are not part of the known schema (at the top level and per element of
 * each list), and carries them on the model objects in `@Transient`
 * `unknownFields` maps. Encode serializes normally, then merges those
 * stored keys back into the resulting tree; on a collision the known
 * serialized key wins, so a field this build does know is never shadowed
 * by a stale captured copy.
 */
object SyncFileCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val topLevelKnown = setOf("version", "chapters", "manga", "categories", "tombstones")
    private val chapterKnown = setOf(
        "mangaId", "url", "read", "lastPageRead", "readAt", "bookmark", "bookmarkUpdatedAt",
    )
    private val mangaKnown = setOf(
        "sourceId", "sourceName", "sourceLang", "url", "title", "thumbnailUrl",
        "favoriteAt", "categories", "userEdits", "categoriesUpdatedAt",
    )
    private val categoryKnown = setOf("name", "order", "flags", "updatedAt")
    private val tombstoneKnown = setOf("kind", "sourceId", "url", "name", "deletedAt")

    private fun JsonObject.unknownKeys(known: Set<String>): Map<String, JsonElement> =
        filterKeys { it !in known }

    private fun JsonElement?.asObjectArray(): List<JsonObject> =
        (this as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

    /** Merge [unknown] into this object; keys already present (known, serialized) win. */
    private fun JsonObject.mergedWith(unknown: Map<String, JsonElement>): JsonObject {
        if (unknown.isEmpty()) return this
        return buildJsonObject {
            for ((key, value) in this@mergedWith) put(key, value)
            for ((key, value) in unknown) {
                if (key !in this@mergedWith) put(key, value)
            }
        }
    }

    private fun mergeList(
        tree: JsonObject,
        key: String,
        unknowns: List<Map<String, JsonElement>>,
    ): JsonObject {
        if (unknowns.all { it.isEmpty() }) return tree
        val array = tree[key] as? JsonArray ?: return tree
        val merged = JsonArray(
            array.mapIndexed { index, element ->
                val obj = element as? JsonObject ?: return@mapIndexed element
                obj.mergedWith(unknowns.getOrElse(index) { emptyMap() })
            },
        )
        return buildJsonObject {
            for ((k, v) in tree) put(k, if (k == key) merged else v)
        }
    }

    fun encode(data: SyncFileData): String {
        var tree = json.encodeToJsonElement(SyncFileData.serializer(), data) as JsonObject
        tree = mergeList(tree, "chapters", data.chapters.map { it.unknownFields })
        tree = mergeList(tree, "manga", data.manga.map { it.unknownFields })
        tree = mergeList(tree, "categories", data.categories.map { it.unknownFields })
        tree = mergeList(tree, "tombstones", data.tombstones.map { it.unknownFields })
        tree = tree.mergedWith(data.unknownFields)
        return json.encodeToString(JsonElement.serializer(), tree)
    }

    fun decode(raw: String?): ParseResult {
        if (raw.isNullOrBlank()) return ParseResult.Empty
        return try {
            val data = json.decodeFromString(SyncFileData.serializer(), raw)
            // Older files upgrade on read: the in-memory shape is always the
            // current version (a v1 file simply has no library lists yet).
            // The file on disk keeps its version until the next write, which
            // always writes the current one.
            val tree = json.parseToJsonElement(raw) as? JsonObject
                ?: return ParseResult.Corrupt
            val chapterUnknowns = tree["chapters"].asObjectArray()
                .map { it.unknownKeys(chapterKnown) }
            val mangaUnknowns = tree["manga"].asObjectArray()
                .map { it.unknownKeys(mangaKnown) }
            val categoryUnknowns = tree["categories"].asObjectArray()
                .map { it.unknownKeys(categoryKnown) }
            val tombstoneUnknowns = tree["tombstones"].asObjectArray()
                .map { it.unknownKeys(tombstoneKnown) }
            val withUnknowns = data.copy(
                version = SyncFileData.CURRENT_VERSION,
                chapters = data.chapters.mapIndexed { index, entry ->
                    val unknown = chapterUnknowns.getOrElse(index) { emptyMap() }
                    if (unknown.isEmpty()) entry else entry.copy(unknownFields = unknown)
                },
                manga = data.manga.mapIndexed { index, entry ->
                    val unknown = mangaUnknowns.getOrElse(index) { emptyMap() }
                    if (unknown.isEmpty()) entry else entry.copy(unknownFields = unknown)
                },
                categories = data.categories.mapIndexed { index, entry ->
                    val unknown = categoryUnknowns.getOrElse(index) { emptyMap() }
                    if (unknown.isEmpty()) entry else entry.copy(unknownFields = unknown)
                },
                tombstones = data.tombstones.mapIndexed { index, entry ->
                    val unknown = tombstoneUnknowns.getOrElse(index) { emptyMap() }
                    if (unknown.isEmpty()) entry else entry.copy(unknownFields = unknown)
                },
                unknownFields = tree.unknownKeys(topLevelKnown),
            )
            ParseResult.Ok(withUnknowns)
        } catch (e: Exception) {
            ParseResult.Corrupt
        }
    }

    sealed interface ParseResult {
        data class Ok(val data: SyncFileData) : ParseResult
        data object Empty : ParseResult
        data object Corrupt : ParseResult
    }
}
