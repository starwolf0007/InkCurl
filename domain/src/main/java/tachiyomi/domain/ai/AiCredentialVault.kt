package tachiyomi.domain.ai

import java.util.concurrent.ConcurrentHashMap

/** Normalizes an API key by stripping all whitespace introduced by line wrapping on paste. */
fun normalizeAiApiKey(raw: String): String = raw.filterNot { it.isWhitespace() }

/**
 * Device-local vault storing per-provider API keys outside default backup/sync
 * preferences. Production binds `AndroidKeystoreAiCredentialVault` via Metro DI.
 */
interface AiCredentialVault {
    fun getApiKey(provider: AiProviderId): String
    fun setApiKey(provider: AiProviderId, apiKey: String)
    fun clearApiKey(provider: AiProviderId)
    fun hasApiKey(provider: AiProviderId): Boolean
    fun allConfiguredSecrets(): Set<String>

    /**
     * One-time transfer of the deprecated plaintext `pref_gemini_api_key` into
     * the vault. Clears the plaintext preference unconditionally once the vault
     * holds a key (or once migration succeeds).
     */
    @Suppress("DEPRECATION")
    fun migrateLegacyGeminiKeyIfNeeded(aiPreferences: AiPreferences) {
        val legacy = normalizeAiApiKey(aiPreferences.geminiApiKey.get())
        if (legacy.isBlank()) return
        if (!hasApiKey(AiProviderId.GEMINI)) {
            setApiKey(AiProviderId.GEMINI, legacy)
            // Confirm storage actually succeeded before erasing the legacy copy.
            if (hasApiKey(AiProviderId.GEMINI)) {
                aiPreferences.geminiApiKey.set("")
            }
        } else {
            aiPreferences.geminiApiKey.set("")
        }
    }
}

/** Deterministic in-memory vault for JVM unit tests. */
class InMemoryAiCredentialVault(
    initialKeys: Map<AiProviderId, String> = emptyMap(),
) : AiCredentialVault {

    private val keys = ConcurrentHashMap<AiProviderId, String>().apply {
        initialKeys.forEach { (provider, raw) ->
            val normalized = normalizeAiApiKey(raw)
            if (normalized.isNotEmpty()) put(provider, normalized)
        }
    }

    override fun getApiKey(provider: AiProviderId): String = keys[provider].orEmpty()

    override fun setApiKey(provider: AiProviderId, apiKey: String) {
        val normalized = normalizeAiApiKey(apiKey)
        if (normalized.isEmpty()) {
            keys.remove(provider)
        } else {
            keys[provider] = normalized
        }
    }

    override fun clearApiKey(provider: AiProviderId) {
        keys.remove(provider)
    }

    override fun hasApiKey(provider: AiProviderId): Boolean = getApiKey(provider).isNotBlank()

    override fun allConfiguredSecrets(): Set<String> = keys.values.filter { it.isNotBlank() }.toSet()
}
