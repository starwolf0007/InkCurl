package tachiyomi.domain.ai

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference

class AiSetupAndVaultTest {

    private fun mutablePref(initial: String): Preference<String> {
        var current = initial
        return mockk {
            every { get() } answers { current }
            every { set(any()) } answers { current = firstArg() }
        }
    }

    @Test
    fun `normalizeAiApiKey strips all whitespace from wrapped pastes`() {
        normalizeAiApiKey("  sk-test\n  1234\t5678  ") shouldBe "sk-test12345678"
        normalizeAiApiKey("   \n\t ") shouldBe ""
    }

    @Test
    fun `maskApiKey hides prefix and handles short keys safely`() {
        AiSetupHelper.maskApiKey("") shouldBe ""
        AiSetupHelper.maskApiKey("abc123") shouldBe "••••"
        AiSetupHelper.maskApiKey("sk-1234567890abcd") shouldBe "••••abcd"
        AiSetupHelper.maskApiKey("sk-1234 5678\nabcd") shouldBe "••••abcd"
    }

    @Test
    fun `redactSecret removes normalized and raw secrets and truncates`() {
        val secret = "sk-super-secret-value-9876"
        val redacted = AiSetupHelper.redactSecret(
            message = "HTTP 401: rejected $secret and sk-super-secret-value-9876\nextra",
            secrets = listOf(secret),
            maxLength = 80,
        )
        redacted shouldNotContain secret
        redacted shouldContain "[redacted]"
        (redacted.length <= 80) shouldBe true
    }

    @Test
    fun `validateBaseUrl accepts https and rejects insecure or malformed endpoints`() {
        AiSetupHelper.validateBaseUrl("https://api.example.com/v1").getOrNull() shouldBe "https://api.example.com/v1/"
        AiSetupHelper.validateBaseUrl("https://api.example.com/v1/").getOrNull() shouldBe "https://api.example.com/v1/"

        AiSetupHelper.validateBaseUrl("").isFailure shouldBe true
        AiSetupHelper.validateBaseUrl("http://api.example.com/v1").isFailure shouldBe true
        AiSetupHelper.validateBaseUrl("https://user:pass@api.example.com/v1").isFailure shouldBe true
        AiSetupHelper.validateBaseUrl("https://api.example.com/v1?key=abc").isFailure shouldBe true
        AiSetupHelper.validateBaseUrl("https://api.example.com/v1#frag").isFailure shouldBe true
        AiSetupHelper.validateBaseUrl("not a url").isFailure shouldBe true
    }

    @Test
    fun `credentialStateFor checks key and custom base URL`() {
        AiSetupHelper.credentialStateFor(AiProviderId.OPENAI, "", "") shouldBe AiCredentialState.MISSING_KEY
        AiSetupHelper.credentialStateFor(AiProviderId.OPENAI, "sk-123", "") shouldBe AiCredentialState.CONFIGURED
        AiSetupHelper.credentialStateFor(AiProviderId.CUSTOM, "sk-123", "") shouldBe AiCredentialState.MISSING_BASE_URL
        AiSetupHelper.credentialStateFor(AiProviderId.CUSTOM, "sk-123", "http://bad") shouldBe AiCredentialState.MISSING_BASE_URL
        AiSetupHelper.credentialStateFor(AiProviderId.CUSTOM, "sk-123", "https://good.example/v1") shouldBe AiCredentialState.CONFIGURED
    }

    @Test
    fun `InMemoryAiCredentialVault normalizes stores and clears per provider`() {
        val vault = InMemoryAiCredentialVault()
        vault.hasApiKey(AiProviderId.GEMINI) shouldBe false
        vault.setApiKey(AiProviderId.GEMINI, " AIza\n1234 ")
        vault.setApiKey(AiProviderId.GROQ, "gsk-9999")
        vault.getApiKey(AiProviderId.GEMINI) shouldBe "AIza1234"
        vault.allConfiguredSecrets() shouldBe setOf("AIza1234", "gsk-9999")

        vault.clearApiKey(AiProviderId.GEMINI)
        vault.hasApiKey(AiProviderId.GEMINI) shouldBe false
        vault.hasApiKey(AiProviderId.GROQ) shouldBe true
    }

    @Test
    fun `migrateLegacyGeminiKeyIfNeeded moves key into vault and wipes plaintext pref`() {
        val legacyPref = mutablePref(" AIza-legacy\nkey-123 ")
        val aiPrefs = mockk<AiPreferences> {
            @Suppress("DEPRECATION")
            every { geminiApiKey } returns legacyPref
        }
        val vault = InMemoryAiCredentialVault()
        vault.migrateLegacyGeminiKeyIfNeeded(aiPrefs)
        vault.getApiKey(AiProviderId.GEMINI) shouldBe "AIza-legacykey-123"
        legacyPref.get() shouldBe ""

        // If vault already holds a key, legacy copy is wiped without overwriting vault.
        legacyPref.set("AIza-old-duplicate")
        vault.migrateLegacyGeminiKeyIfNeeded(aiPrefs)
        vault.getApiKey(AiProviderId.GEMINI) shouldBe "AIza-legacykey-123"
        legacyPref.get() shouldBe ""
    }
}
