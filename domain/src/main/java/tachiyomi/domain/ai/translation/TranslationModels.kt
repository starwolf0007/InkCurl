package tachiyomi.domain.ai.translation

import kotlinx.serialization.Serializable
import tachiyomi.domain.ai.AiExecutionMode

@Serializable
data class TranslatedBubble(
    val index: Int,
    val originalText: String,
    val translatedText: String,
    val note: String? = null,
)

@Serializable
data class PageTranslationResult(
    val pageHash: String,
    val targetLanguage: String,
    val engineId: String,
    val modelId: String,
    val executionMode: AiExecutionMode,
    val bubbles: List<TranslatedBubble>,
    val fromCache: Boolean,
    val createdAtEpochMs: Long,
)

data class TranslationCacheKey(
    val pageHash: String,
    val targetLanguage: String,
    val engineId: String,
)
