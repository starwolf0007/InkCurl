package tachiyomi.domain.ai

/**
 * Supported BYOK AI providers. Pricing constants are conservative integer
 * micro-cents per 1,000 characters (1 cent = 1,000,000 micro-cents) used to
 * enforce local monthly spend caps without floating-point drift.
 */
enum class AiProviderId(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String?,
    val defaultModel: String,
    val approxInputMicroCentsPer1KChars: Long,
    val approxOutputMicroCentsPer1KChars: Long,
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = null,
        defaultModel = GeminiModels.DEFAULT,
        approxInputMicroCentsPer1KChars = 10_000L,
        approxOutputMicroCentsPer1KChars = 40_000L,
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1/",
        defaultModel = "google/gemini-2.5-flash",
        approxInputMicroCentsPer1KChars = 15_000L,
        approxOutputMicroCentsPer1KChars = 60_000L,
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1/",
        defaultModel = "gpt-4o-mini",
        approxInputMicroCentsPer1KChars = 15_000L,
        approxOutputMicroCentsPer1KChars = 60_000L,
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1/",
        defaultModel = "deepseek-chat",
        approxInputMicroCentsPer1KChars = 14_000L,
        approxOutputMicroCentsPer1KChars = 28_000L,
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1/",
        defaultModel = "llama-3.3-70b-versatile",
        approxInputMicroCentsPer1KChars = 20_000L,
        approxOutputMicroCentsPer1KChars = 40_000L,
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom OpenAI-Compatible",
        defaultBaseUrl = null,
        defaultModel = "",
        approxInputMicroCentsPer1KChars = 20_000L,
        approxOutputMicroCentsPer1KChars = 60_000L,
    ),
    ;

    companion object {
        val AUTO_PRIORITY_ORDER: List<AiProviderId> = listOf(
            GEMINI,
            OPENROUTER,
            OPENAI,
            DEEPSEEK,
            GROQ,
        )

        fun fromId(raw: String?): AiProviderId? {
            if (raw.isNullOrBlank() || raw.equals("auto", ignoreCase = true)) return null
            return entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
        }
    }
}
