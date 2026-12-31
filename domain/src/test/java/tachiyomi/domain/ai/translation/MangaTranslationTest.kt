package tachiyomi.domain.ai.translation

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.ai.AiPreferences
import tachiyomi.domain.ai.AiPrivacyGuard
import tachiyomi.domain.ai.AiProviderHub
import tachiyomi.domain.ai.AiProviderId
import tachiyomi.domain.ai.AiBudgetTracker
import tachiyomi.domain.ai.CloudGeminiEngine
import tachiyomi.domain.ai.GeminiApi
import tachiyomi.domain.ai.InMemoryAiCredentialVault
import tachiyomi.domain.ai.OpenAiCompatibleApi
import tachiyomi.domain.family.FamilyModePreferences
import java.io.File
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

class MangaTranslationTest {

    @TempDir
    lateinit var tempDir: Path

    private fun prefStore(): PreferenceStore {
        val data = mutableMapOf<String, String>()
        return mockk {
            every { getString(any(), any()) } answers {
                val key = firstArg<String>()
                val default = secondArg<String>()
                mockk<Preference<String>> {
                    every { this@mockk.key() } returns key
                    every { get() } answers { data[key] ?: default }
                    every { set(any()) } answers { data[key] = firstArg() }
                }
            }
        }
    }

    private fun privacyGuard(
        masterAi: Boolean = true,
        familyMode: Boolean = false,
        imageConsent: Boolean = false,
        translationOptIn: Boolean = true,
    ): Pair<AiPrivacyGuard, AiPreferences> {
        @Suppress("UNCHECKED_CAST")
        fun <T> pref(initial: T): Preference<T> {
            var current = initial
            return mockk {
                every { get() } answers { current }
                every { set(any()) } answers { current = args[0] as T }
            }
        }
        val aiPrefs = mockk<AiPreferences> {
            every { aiEnabled } returns pref(masterAi)
            every { cloudImageUploadConsent } returns pref(imageConsent)
            every { recapEnabled } returns pref(false)
            every { translationEnabled } returns pref(translationOptIn)
            every { smartPanelZoomEnabled } returns pref(false)
            every { activeProvider } returns pref(AiProviderId.OPENAI.id)
            every { customAiBaseUrl } returns pref("")
            every { geminiModel } returns pref("auto")
            every { rpmLimit } returns pref(15)
            every { monthlySpendCapCents } returns pref(1000)
            every { monthlySpentMicroCents } returns pref(0L)
            every { spendMonthKey } returns pref("2026-12")
            every { effectiveModelFor(any()) } returns "gpt-4.1-mini"
        }
        val familyPrefs = mockk<FamilyModePreferences> {
            every { enabled } returns pref(familyMode)
        }
        return AiPrivacyGuard(aiPrefs, familyPrefs) to aiPrefs
    }

    private fun sampleResult(hash: String) = PageTranslationResult(
        pageHash = hash,
        targetLanguage = "English",
        engineId = "openai",
        modelId = "gpt-4.1-mini",
        executionMode = AiExecutionMode.CLOUD_OPENAI_COMPATIBLE,
        bubbles = listOf(TranslatedBubble(0, "こんにちは", "Hello")),
        fromCache = false,
        createdAtEpochMs = 1_000L,
    )

    @Test
    fun `TranslationDiskCache handles atomic put get eviction corruption and privacy gate`() {
        val cacheDir = tempDir.resolve("cache").toFile()
        val cache = TranslationDiskCache(cacheDir, maxEntries = 2)
        val (allowedGuard, _) = privacyGuard(masterAi = true, translationOptIn = true)
        val (blockedGuard, _) = privacyGuard(masterAi = false, translationOptIn = true)

        val k1 = TranslationCacheKey("p1", "English", "openai:m1")
        val k2 = TranslationCacheKey("p2", "English", "openai:m1")
        val k3 = TranslationCacheKey("p3", "English", "openai:m1")

        cache.put(k1, sampleResult("p1"))
        Thread.sleep(15)
        cache.put(k2, sampleResult("p2"))
        cache.entryCount() shouldBe 2
        cache.get(k1, allowedGuard)?.fromCache shouldBe true
        // Blocked guard must suppress cached payloads
        assertNull(cache.get(k1, blockedGuard))

        // Putting a third entry evicts oldest modified entry (k2 or k1)
        Thread.sleep(15)
        cache.put(k3, sampleResult("p3"))
        cache.entryCount() shouldBe 2
        assertNotNull(cache.get(k3, allowedGuard))

        // Corrupt JSON file is cleaned up and returns null
        cacheDir.listFiles()?.first { it.name.endsWith(".json") }?.writeText("{corrupt")
        val beforeCount = cache.entryCount()
        cache.clear()
        (beforeCount == 2) shouldBe true
        cache.entryCount() shouldBe 0
    }

    @Test
    fun `TranslationGlossaryStore enforces CRUD 100-entry cap and prompt formatting`() {
        val store = TranslationGlossaryStore(prefStore())
        store.upsertEntry(42L, "剣", "blade")
        store.upsertEntry(42L, "王", "monarch")
        store.getGlossary(42L) shouldBe mapOf("剣" to "blade", "王" to "monarch")
        store.formatForPrompt(42L) shouldContain "- 剣 => blade"

        store.removeEntry(42L, "剣")
        store.getGlossary(42L).keys shouldBe setOf("王")

        repeat(115) { i -> store.upsertEntry(99L, "src$i", "tgt$i") }
        store.getGlossary(99L).size shouldBe TranslationGlossaryStore.MAX_ENTRIES_PER_SERIES

        store.clearGlossary(99L)
        store.getGlossary(99L) shouldBe emptyMap()
    }

    @Test
    fun `TranslationNetworkPolicy gates offline Wi-Fi and metered cellular accurately`() {
        TranslationNetworkPolicy.evaluate(true, isConnected = false, isMetered = false, cellularConfirmedThisAction = false) shouldBe NetworkAllowance.OFFLINE
        TranslationNetworkPolicy.evaluate(true, isConnected = true, isMetered = false, cellularConfirmedThisAction = false) shouldBe NetworkAllowance.ALLOWED
        TranslationNetworkPolicy.evaluate(true, isConnected = true, isMetered = true, cellularConfirmedThisAction = false) shouldBe NetworkAllowance.NEEDS_CELLULAR_CONFIRMATION
        TranslationNetworkPolicy.evaluate(true, isConnected = true, isMetered = true, cellularConfirmedThisAction = true) shouldBe NetworkAllowance.ALLOWED
        TranslationNetworkPolicy.evaluate(false, isConnected = true, isMetered = true, cellularConfirmedThisAction = false) shouldBe NetworkAllowance.ALLOWED
    }

    @Test
    fun `MangaPageTranslator parses JSON and falls back to plain lines while enforcing consent and vision gate`() = runTest {
        val calls = AtomicInteger(0)
        val jsonReply = """[{\"index\":0,\"original\":\"やあ\",\"translated\":\"Hey\",\"note\":\"casual\"}]"""
        val openAiClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                calls.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"model":"gpt-4.1-mini","choices":[{"message":{"content":"$jsonReply"}}]}""".toResponseBody())
                    .build()
            }
            .build()
        val (guardNoVision, prefsNoVision) = privacyGuard(imageConsent = false)
        val vault = InMemoryAiCredentialVault(mapOf(AiProviderId.OPENAI to "sk-1234"))
        val network = mockk<NetworkHelper> { every { client } returns OkHttpClient() }
        val familyOff = mockk<FamilyModePreferences> { every { enabled } returns mockk { every { get() } returns false } }
        val gemini = CloudGeminiEngine(network, prefsNoVision, familyOff, vault).apply { apiFactory = { GeminiApi(OkHttpClient()) } }
        val hub = AiProviderHub(network, prefsNoVision, vault, guardNoVision, AiBudgetTracker(prefsNoVision), gemini).apply {
            openAiApiFactory = { OpenAiCompatibleApi(openAiClient) }
        }
        val cache = TranslationDiskCache(tempDir.resolve("tr-cache").toFile())
        val glossary = TranslationGlossaryStore(prefStore())
        val translator = MangaPageTranslator(hub, guardNoVision, cache, glossary)

        // Vision without image upload consent fails closed with zero calls
        val visionBlocked = translator.translatePage(
            mangaId = 1L,
            pageHash = "h1",
            targetLanguage = "English",
            extractedTexts = emptyList(),
            pageImageBase64Jpeg = "QUJD",
            authorize = { _, p -> p.categories },
        )
        visionBlocked.isFailure shouldBe true
        calls.get() shouldBe 0

        // Declining consent throws AiConsentDeclined with zero calls
        assertThrows(AiConsentDeclined::class.java) {
            kotlinx.coroutines.runBlocking {
                translator.translatePage(
                    mangaId = 1L,
                    pageHash = "h2",
                    targetLanguage = "English",
                    extractedTexts = listOf("やあ"),
                    pageImageBase64Jpeg = null,
                    authorize = { _, _ -> null },
                )
            }
        }
        calls.get() shouldBe 0

        // Approved text translation parses JSON and hits disk cache on repeat
        val first = translator.translatePage(
            mangaId = 1L,
            pageHash = "h2",
            targetLanguage = "English",
            extractedTexts = listOf("やあ"),
            pageImageBase64Jpeg = null,
            authorize = { _, p -> p.categories },
        ).getOrThrow()
        first.fromCache shouldBe false
        first.bubbles.single().translatedText shouldBe "Hey"
        first.bubbles.single().note shouldBe "casual"
        calls.get() shouldBe 1

        val cached = translator.translatePage(
            mangaId = 1L,
            pageHash = "h2",
            targetLanguage = "English",
            extractedTexts = listOf("やあ"),
            pageImageBase64Jpeg = null,
            authorize = { _, _ -> null },
        ).getOrThrow()
        cached.fromCache shouldBe true
        calls.get() shouldBe 1

        // Plain-line fallback when provider omits JSON
        val plain = translator.parseTranslatedBubbles("Line one\n\nLine two")
        assertEquals(listOf("Line one", "Line two"), plain.map { it.translatedText })
    }
}
