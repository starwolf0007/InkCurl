/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.util.Collections

/**
 * Instructions for a vibe search. The user's own description is NOT part of
 * this text: it travels as an opt-in [RemoteAiContext.GENRE_PREFERENCES]
 * section of the [RemoteAiPrompt], so it is sanitized before the consent
 * preview and is only sent when the user selects that category.
 */
const val VIBE_SEARCH_INSTRUCTIONS = """
You are a manga discovery expert. Based on the following user description, provide a list of up to 10 real manga titles that match the "vibe".
Return ONLY a JSON array of strings containing the titles. No extra text.
Example: ["Title 1", "Title 2"]
"""

/**
 * Natural-language discovery: the user describes a mood or theme and the
 * cloud AI suggests real series titles matching it. The suggested titles are
 * plain search queries afterwards — resolving them against the user's
 * sources is ordinary local search work, done by the caller.
 *
 * Every send goes through [sendApprovedAiContext]; declining (or selecting
 * nothing) throws [AiConsentDeclined] before any network call. Engine
 * failures and unparseable answers degrade to "no suggestions" (an empty
 * list), never a crash.
 */
@Inject
@SingleIn(AppScope::class)
class VibeSearch(
    private val engine: CloudGeminiEngine,
) {

    val isAvailable: Boolean
        get() = engine.isAvailable

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // Same bounded LRU shape as ShinKu's: a repeated description reuses the
    // titles it already consented to send for, instead of asking again.
    private val cache = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<String>>(CACHE_SIZE, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, List<String>>?,
            ): Boolean = size > CACHE_SIZE
        },
    )

    fun buildPrompt(description: String): RemoteAiPrompt = RemoteAiPrompt(
        instructions = VIBE_SEARCH_INSTRUCTIONS.trim(),
        sections = mapOf(
            RemoteAiContext.GENRE_PREFERENCES to "User description: \"${description.trim()}\"",
        ),
        required = setOf(RemoteAiContext.GENRE_PREFERENCES),
    )

    /**
     * Extracts the title list from a model answer. Defensive by design: code
     * fences and surrounding prose are tolerated, and anything that is not a
     * JSON array of strings yields an empty list.
     */
    fun parseTitles(text: String): List<String> {
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']') + 1
        if (start == -1 || end <= start) return emptyList()
        return try {
            // Decode as elements and require actual JSON strings: the lenient
            // parser would otherwise coerce numbers/booleans into "titles".
            val elements = json.parseToJsonElement(text.substring(start, end)).jsonArray
            if (elements.any { (it as? JsonPrimitive)?.isString != true }) return emptyList()
            elements
                .map { it.jsonPrimitive.content.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_TITLES)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Runs one vibe search. Returns the suggested titles, or an empty list
     * when AI is unavailable, the description is blank, the engine fails, or
     * the answer cannot be parsed. Throws [AiConsentDeclined] when the user
     * declines the consent prompt — in that case nothing was sent.
     */
    suspend fun search(description: String, authorize: AuthorizeAiContext): List<String> {
        val query = description.trim()
        if (query.isEmpty() || !engine.isAvailable) return emptyList()
        cache[query.lowercase()]?.let { return it }
        return try {
            val text = sendApprovedAiContext(
                destination = GEMINI_DESTINATION,
                prompt = buildPrompt(query),
                authorize = authorize,
                send = { rendered -> engine.generateText(rendered).getOrThrow() },
            )
            parseTitles(text).also { titles ->
                if (titles.isNotEmpty()) cache[query.lowercase()] = titles
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    private companion object {
        const val MAX_TITLES = 10
        const val CACHE_SIZE = 50
    }
}
