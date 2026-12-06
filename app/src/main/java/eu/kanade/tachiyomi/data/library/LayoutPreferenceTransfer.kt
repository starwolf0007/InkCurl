package eu.kanade.tachiyomi.data.library

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Shared by the local store, backup, and the optional layout_prefs_v1 sync block. */
internal object LayoutPreferenceTransfer {
    const val BLOCK = "layout_prefs_v1"
    const val CATEGORIES = "categories"
    const val PROFILES = "profiles"
    const val UPDATED_AT = "updatedAt"
    private const val DEFAULT = "default"
    private const val CATEGORY_PREFIX = "category:"

    fun export(document: JsonObject, namesById: Map<String, String>, includeCategories: Boolean): JsonObject {
        val categories = document.entries(CATEGORIES)
        val portable = if (includeCategories) {
            categories.mapNotNull { (key, value) ->
                when {
                    key == DEFAULT -> key to value
                    key.toLongOrNull() != null -> namesById[key]?.let { "$CATEGORY_PREFIX$it" to value }
                    !key.startsWith(CATEGORY_PREFIX) -> key to value
                    else -> null
                }
            }.toMap()
        } else {
            emptyMap()
        }
        return JsonObject(document + (CATEGORIES to JsonObject(portable)))
    }

    fun import(
        document: JsonObject,
        portable: JsonObject,
        namesById: Map<String, String>,
        includeCategories: Boolean,
    ): JsonObject {
        val idsByName = namesById.entries.associate { (id, name) -> "$CATEGORY_PREFIX$name" to id }
        val mapped = if (includeCategories) {
            portable.entries(CATEGORIES).mapNotNull { (key, value) ->
                val localKey = when {
                    key.startsWith(CATEGORY_PREFIX) -> idsByName[key]
                    key.toLongOrNull() == null -> key
                    else -> null
                }
                localKey?.let { it to value }
            }.toMap()
        } else {
            emptyMap()
        }
        return merge(document, JsonObject(portable + (CATEGORIES to JsonObject(mapped))))
    }

    fun merge(first: JsonObject, second: JsonObject): JsonObject = JsonObject(
        mergeUnknown(first.extras(), second.extras()) + mapOf(
            CATEGORIES to mergeEntries(first.entries(CATEGORIES), second.entries(CATEGORIES)),
            PROFILES to mergeEntries(first.entries(PROFILES), second.entries(PROFILES)),
        ),
    )

    fun stamp(previous: JsonObject, edited: JsonObject, now: Long): JsonObject {
        if (previous == edited) return previous
        val previousTime = timestamp(previous)
        val next = if (previousTime < Long.MAX_VALUE) maxOf(now, previousTime + 1) else previousTime
        return JsonObject(edited + (UPDATED_AT to JsonPrimitive(next)))
    }

    private fun mergeEntries(first: JsonObject, second: JsonObject): JsonObject = JsonObject(
        (first.keys + second.keys).associateWith { key ->
            val left = first[key]
            val right = second[key]
            when {
                left == null -> checkNotNull(right)
                right == null -> left
                left is JsonObject && right is JsonObject -> mergeEntry(left, right)
                else -> stableWinner(left, right)
            }
        },
    )

    private fun mergeEntry(first: JsonObject, second: JsonObject): JsonObject {
        val clockOrder = timestamp(first).compareTo(timestamp(second))
        val firstWins = if (clockOrder == 0) {
            knownValues(first) >= knownValues(second)
        } else {
            clockOrder > 0
        }
        val winner = if (firstWins) first else second
        val loser = if (firstWins) second else first
        val merged = mergeUnknown(
            JsonObject(loser.filterKeys { it !in knownEntryKeys }),
            JsonObject(winner.filterKeys { it !in knownEntryKeys }),
        ).toMutableMap()
        merged.putAll(winner.filterKeys { it in knownEntryKeys })
        for (key in nestedEntryKeys) {
            val newer = winner[key] as? JsonObject
            val older = loser[key] as? JsonObject
            val unknown = mergeUnknown(unknownNested(key, older), unknownNested(key, newer))
            if (newer != null || unknown.isNotEmpty()) {
                val known = newer.orEmpty().filterKeys { isKnownNestedKey(key, it) }
                merged[key] = JsonObject(unknown + known)
            }
        }
        return JsonObject(merged)
    }

    // A tie compares only recognized settings so carrying extra data cannot change the winner.
    private fun knownValues(entry: JsonObject): String = canonical(
        JsonObject(
            entry.filterKeys { it in knownEntryKeys && it != UPDATED_AT }.mapNotNull { (key, value) ->
                if (key !in nestedEntryKeys || value !is JsonObject) return@mapNotNull key to value
                val known = value.filterKeys { isKnownNestedKey(key, it) }
                known.takeIf { it.isNotEmpty() }?.let { key to JsonObject(it) }
            }.toMap(),
        ),
    )

    private fun unknownNested(section: String, entry: JsonObject?): JsonObject =
        JsonObject(entry.orEmpty().filterKeys { !isKnownNestedKey(section, it) })

    private fun isKnownNestedKey(section: String, key: String): Boolean =
        if (section == "trackers") key.toLongOrNull() != null else key in filterKeys

    private val filterKeys = LibraryFilter.entries.map { it.key }.toSet()
    private val nestedEntryKeys = setOf("filters", "trackers")
    private val knownEntryKeys = nestedEntryKeys + setOf(
        UPDATED_AT, "sort", "randomSeed", "mode", "columns", "homeColumns",
    )

    private fun timestamp(entry: JsonObject): Long =
        (entry[UPDATED_AT] as? JsonPrimitive)?.longOrNull ?: -1

    private fun JsonObject.extras(): JsonObject = JsonObject(this - CATEGORIES - PROFILES)

    private fun JsonObject.entries(key: String): JsonObject =
        this[key] as? JsonObject ?: JsonObject(emptyMap())

    private fun mergeUnknown(first: JsonObject, second: JsonObject): JsonObject = JsonObject(
        (first.keys + second.keys).associateWith { key ->
            val left = first[key]
            val right = second[key]
            when {
                left == null -> checkNotNull(right)
                right == null -> left
                left is JsonObject && right is JsonObject -> mergeUnknown(left, right)
                else -> stableWinner(left, right)
            }
        },
    )

    private fun stableWinner(first: JsonElement, second: JsonElement): JsonElement =
        if (canonical(first) >= canonical(second)) first else second

    private fun canonical(value: JsonElement): String = when (value) {
        is JsonObject -> value.entries.sortedBy { it.key }.joinToString(",", "{", "}") { (key, entry) ->
            "${JsonPrimitive(key)}:${canonical(entry)}"
        }
        is JsonArray -> value.joinToString(",", "[", "]", transform = ::canonical)
        else -> value.toString()
    }
}
