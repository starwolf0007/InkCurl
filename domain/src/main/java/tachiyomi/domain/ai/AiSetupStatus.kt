package tachiyomi.domain.ai

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class AiTestState {
    UNTESTED,
    TESTING,
    CONNECTED,
    FAILED,
}

enum class AiCredentialState {
    CONFIGURED,
    MISSING_KEY,
    MISSING_BASE_URL,
}

data class AiProviderStatus(
    val provider: AiProviderId,
    val credentialState: AiCredentialState,
    val maskedKey: String,
    val activeModel: String,
    val testState: AiTestState,
    val detail: String? = null,
)

/**
 * Redaction, key-masking, and endpoint-validation helpers adapted cleanly from
 * ShinKu's `AiSetupStatus` pattern (Apache-2.0).
 */
object AiSetupHelper {
    const val DEFAULT_MAX_ERROR_LENGTH = 300

    fun maskApiKey(raw: String): String {
        val clean = normalizeAiApiKey(raw)
        if (clean.isEmpty()) return ""
        return if (clean.length <= 6) {
            "••••"
        } else {
            "••••${clean.takeLast(4)}"
        }
    }

    fun redactSecret(
        message: String,
        secrets: Collection<String>,
        maxLength: Int = DEFAULT_MAX_ERROR_LENGTH,
    ): String {
        var redacted = sanitizeAiText(message)
        for (raw in secrets) {
            val clean = normalizeAiApiKey(raw)
            if (clean.length >= 4) {
                redacted = redacted.replace(clean, "[redacted]")
            }
            val trimmed = raw.trim()
            if (trimmed.length >= 4 && trimmed != clean) {
                redacted = redacted.replace(trimmed, "[redacted]")
            }
        }
        val singleLine = redacted.replace(Regex("\\s+"), " ").trim()
        return if (maxLength > 0 && singleLine.length > maxLength) {
            singleLine.take(maxLength - 1) + "…"
        } else {
            singleLine
        }
    }

    fun validateBaseUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter an HTTPS base URL."))
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("Enter a valid HTTPS URL."))
        if (!parsed.isHttps) {
            return Result.failure(IllegalArgumentException("Base URL must use https://."))
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return Result.failure(IllegalArgumentException("Base URL must not embed credentials."))
        }
        if (parsed.query != null || parsed.fragment != null) {
            return Result.failure(IllegalArgumentException("Base URL must not include query or fragment parameters."))
        }
        val normalized = trimmed.trimEnd('/') + "/"
        return Result.success(normalized)
    }

    fun credentialStateFor(
        provider: AiProviderId,
        key: String,
        customBaseUrl: String,
    ): AiCredentialState {
        if (normalizeAiApiKey(key).isBlank()) return AiCredentialState.MISSING_KEY
        if (provider == AiProviderId.CUSTOM && validateBaseUrl(customBaseUrl).isFailure) {
            return AiCredentialState.MISSING_BASE_URL
        }
        return AiCredentialState.CONFIGURED
    }
}
