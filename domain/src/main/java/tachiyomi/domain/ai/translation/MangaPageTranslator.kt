package tachiyomi.domain.ai.translation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import tachiyomi.domain.ai.AiCapability
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiHubRequest
import tachiyomi.domain.ai.AiPolicyDecision
import tachiyomi.domain.ai.AiPrivacyGuard
import tachiyomi.domain.ai.AiProviderHub
import tachiyomi.domain.ai.AuthorizeAiContext
import tachiyomi.domain.ai.RemoteAiContext
import tachiyomi.domain.ai.RemoteAiPrompt
import tachiyomi.domain.ai.sendApprovedAiContext

/**
 * On-demand manga page translator (OCR + LLM cascade with optional consent-gated
 * multimodal vision fallback). Strictly ZERO background prefetch.
 */
@Inject
@SingleIn(AppScope::class)
class MangaPageTranslator(
    private val aiProviderHub: AiProviderHub,
    private val privacyGuard: AiPrivacyGuard,
    private val diskCache: TranslationDiskCache,
    private val glossaryStore: TranslationGlossaryStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun buildPrompt(
        mangaId: Long,
        targetLanguage: String,
        extractedTexts: List<String>,
        usingPageImage: Boolean,
    ): RemoteAiPrompt {
        val instructions = buildString {
            appendLine(
                "You are a manga translator. Translate dialogue and meaningful SFX into $targetLanguage concisely and naturally.",
            )
            appendLine("Return ONLY a JSON array of objects with keys:")
            appendLine("""  "index": integer starting at 0""")
            appendLine("""  "original": original source text""")
            appendLine("""  "translated": natural $targetLanguage translation""")
            appendLine("""  "note": optional short cultural/SFX note or null""")
            append("No extra prose outside the JSON array.")
        }

        val glossary = glossaryStore.formatForPrompt(mangaId)
        val inputSection = buildString {
            if (glossary.isNotBlank()) {
                appendLine("Series glossary (always keep these terms consistent):")
                appendLine(glossary)
                appendLine()
            }
            if (usingPageImage) {
                appendLine("[Downscaled page image attached for translation]")
            } else {
                appendLine("Extracted dialogue lines (translate in order):")
                extractedTexts.forEachIndexed { idx, line ->
                    appendLine("${idx + 1}. $line")
                }
            }
        }.trim()

        return RemoteAiPrompt(
            instructions = instructions,
            sections = mapOf(RemoteAiContext.TRANSLATION_INPUT to inputSection),
            required = setOf(RemoteAiContext.TRANSLATION_INPUT),
        )
    }

    fun parseTranslatedBubbles(rawText: String): List<TranslatedBubble> {
        val start = rawText.indexOf('[')
        val end = rawText.lastIndexOf(']') + 1
        if (start != -1 && end > start) {
            val parsed = runCatching {
                val arr =
                    json.parseToJsonElement(rawText.substring(start, end)) as? JsonArray ?: return@runCatching null
                arr.mapIndexedNotNull { idx, elem ->
                    val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
                    val translated = (obj["translated"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    if (translated.isEmpty()) return@mapIndexedNotNull null
                    val original = (obj["original"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    val note = (obj["note"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                        ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                    val index = (obj["index"] as? JsonPrimitive)?.intOrNull ?: idx
                    TranslatedBubble(
                        index = index,
                        originalText = original,
                        translatedText = translated,
                        note = note,
                    )
                }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }

        // Graceful fallback when a provider returns plain prose instead of JSON.
        return rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { idx, line ->
                TranslatedBubble(index = idx, originalText = "", translatedText = line)
            }
    }

    suspend fun translatePage(
        mangaId: Long,
        pageHash: String,
        targetLanguage: String,
        extractedTexts: List<String>,
        pageImageBase64Jpeg: String?,
        forceRefresh: Boolean = false,
        authorize: AuthorizeAiContext,
    ): Result<PageTranslationResult> {
        val cleanTexts = extractedTexts.map { it.trim() }.filter { it.isNotEmpty() }
        val useVision = cleanTexts.isEmpty() && !pageImageBase64Jpeg.isNullOrBlank()
        val capability = if (useVision) {
            AiCapability.PAGE_TRANSLATION_VISION
        } else {
            AiCapability.PAGE_TRANSLATION_TEXT
        }

        val decision = privacyGuard.evaluate(capability)
        if (decision is AiPolicyDecision.Blocked) {
            return Result.failure(IllegalStateException(decision.message))
        }

        if (cleanTexts.isEmpty() && !useVision) {
            return Result.failure(
                IllegalStateException("No readable text or approved page image available to translate."),
            )
        }

        val resolved = aiProviderHub.resolveActiveProvider()
            ?: return Result.failure(IllegalStateException("No AI provider is configured in Settings → AI."))
        val (providerId, model) = resolved
        val cacheKey = TranslationCacheKey(
            pageHash = pageHash,
            targetLanguage = targetLanguage,
            engineId = "${providerId.id}:$model",
        )

        if (!forceRefresh) {
            diskCache.get(cacheKey, privacyGuard)?.let { return Result.success(it) }
        }

        val prompt = buildPrompt(
            mangaId = mangaId,
            targetLanguage = targetLanguage,
            extractedTexts = cleanTexts,
            usingPageImage = useVision,
        )
        val destination = aiProviderHub.destinationFor(providerId)

        return try {
            var hubResponse: tachiyomi.domain.ai.AiHubResponse? = null
            val raw = sendApprovedAiContext(
                destination = destination,
                prompt = prompt,
                authorize = authorize,
                send = { rendered ->
                    val resp = aiProviderHub.execute(
                        AiHubRequest(
                            feature = "translation:${targetLanguage.lowercase()}",
                            capability = capability,
                            prompt = rendered,
                            base64Jpeg = if (useVision) pageImageBase64Jpeg else null,
                            bypassCache = forceRefresh,
                        ),
                    ).getOrThrow()
                    hubResponse = resp
                    resp.text
                },
            )
            val bubbles = parseTranslatedBubbles(raw)
            if (bubbles.isEmpty()) {
                return Result.failure(IllegalStateException("Translation returned no text."))
            }
            val result = PageTranslationResult(
                pageHash = pageHash,
                targetLanguage = targetLanguage,
                engineId = providerId.id,
                modelId = hubResponse?.modelId ?: model,
                executionMode = hubResponse?.executionMode ?: tachiyomi.domain.ai.AiExecutionMode.OFFLINE_DETERMINISTIC,
                bubbles = bubbles,
                fromCache = false,
                createdAtEpochMs = System.currentTimeMillis(),
            )
            diskCache.put(cacheKey, result)
            Result.success(result)
        } catch (declined: AiConsentDeclined) {
            throw declined
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
