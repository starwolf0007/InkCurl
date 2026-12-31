/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import tachiyomi.domain.family.FamilyModePreferences

/**
 * A text-generation backend. Implementations must only perform network work
 * when invoked, and callers must route user content through the consent gate
 * in [AiConsent.kt] first.
 */
interface AiEngine {
    val id: String
    val name: String
    val isAvailable: Boolean

    suspend fun generateText(prompt: String): Result<String>
    suspend fun generateTitles(prompt: String): Result<List<String>>
}

/**
 * Google Gemini via the user's own API key stored in [AiCredentialVault].
 * All traffic goes through the stripped [forAiContext] client and the only
 * destination is generativelanguage.googleapis.com.
 */
@Inject
@SingleIn(AppScope::class)
class CloudGeminiEngine(
    private val networkHelper: NetworkHelper,
    private val aiPreferences: AiPreferences,
    private val familyModePreferences: FamilyModePreferences,
    private val credentialVault: AiCredentialVault,
) : AiEngine {

    /** Test seam: lets unit tests substitute a [GeminiApi] backed by a fixture client. */
    internal var apiFactory: (okhttp3.OkHttpClient) -> GeminiApi = { GeminiApi(it) }

    override val id: String = "cloud"
    override val name: String = "Google Gemini (Cloud API)"

    override val isAvailable: Boolean
        // Family Mode hard-off: while Family Mode is on, AI is unavailable
        // regardless of the toggle or key — absent, not merely unused.
        get() = aiPreferences.aiEnabled.get() &&
            credentialVault.getApiKey(AiProviderId.GEMINI).isNotBlank() &&
            !familyModePreferences.enabled.get()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun api(): GeminiApi = apiFactory(networkHelper.client.forAiContext())

    override suspend fun generateText(prompt: String): Result<String> =
        generateTextWithModel(prompt).map { it.text }

    internal suspend fun generateTextWithModel(prompt: String): Result<GeminiText> = withContext(Dispatchers.IO) {
        if (familyModePreferences.enabled.get()) {
            return@withContext Result.failure(IllegalStateException("AI is unavailable in Family Mode"))
        }
        try {
            Result.success(
                api().generateText(
                    prompt,
                    credentialVault.getApiKey(AiProviderId.GEMINI),
                    aiPreferences.geminiModel.get(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun generateImageText(prompt: String, base64Image: String): Result<String> =
        generateImageTextWithModel(prompt, base64Image).map { it.text }

    internal suspend fun generateImageTextWithModel(
        prompt: String,
        base64Image: String,
    ): Result<GeminiText> = withContext(Dispatchers.IO) {
        if (familyModePreferences.enabled.get()) {
            return@withContext Result.failure(IllegalStateException("AI is unavailable in Family Mode"))
        }
        try {
            Result.success(
                api().generateImageText(
                    prompt,
                    base64Image,
                    credentialVault.getApiKey(AiProviderId.GEMINI),
                    aiPreferences.geminiModel.get(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun generateTitles(prompt: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val textResult = generateText(prompt)
        textResult.map { text ->
            try {
                val start = text.indexOf("[")
                val end = text.lastIndexOf("]") + 1
                if (start != -1 && end > start) {
                    val jsonArray = text.substring(start, end)
                    json.decodeFromString<List<String>>(jsonArray)
                } else {
                    emptyList()
                }
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    /** Sends the fixed [GEMINI_TEST_PROMPT] via [testConnection] plumbing; still consent-gated by callers. */
    suspend fun testConnection(): Result<GeminiText> = withContext(Dispatchers.IO) {
        if (familyModePreferences.enabled.get()) {
            return@withContext Result.failure(IllegalStateException("AI is unavailable in Family Mode"))
        }
        try {
            Result.success(
                api().testConnection(
                    credentialVault.getApiKey(AiProviderId.GEMINI),
                    aiPreferences.geminiModel.get(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
