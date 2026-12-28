package tachiyomi.domain.ai

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.family.FamilyModePreferences
import java.util.concurrent.atomic.AtomicInteger

class AiProviderHubTest {

    @Suppress("UNCHECKED_CAST")
    private class MutablePref<T>(private var current: T) {
        val pref: Preference<T> = mockk {
            every { get() } answers { current }
            every { set(any()) } answers { current = args[0] as T }
        }
    }

    private data class HubHarness(
        val hub: AiProviderHub,
        val budgetTracker: AiBudgetTracker,
        val vault: InMemoryAiCredentialVault,
        val masterAi: MutablePref<Boolean>,
        val familyMode: MutablePref<Boolean>,
        val activeProvider: MutablePref<String>,
        val rpmLimit: MutablePref<Int>,
        val spendCapCents: MutablePref<Int>,
        val spentMicroCents: MutablePref<Long>,
        val monthKey: MutablePref<String>,
        val nowMs: AtomicInteger,
        val activeMonth: Array<String>,
    )

    private fun harness(
        openAiClient: OkHttpClient,
        geminiClient: OkHttpClient = OkHttpClient(),
        initialKeys: Map<AiProviderId, String> = emptyMap(),
        activeProviderId: String = "auto",
        rpm: Int = 15,
        capCents: Int = 1000,
    ): HubHarness {
        val masterAi = MutablePref(true)
        val familyMode = MutablePref(false)
        val imageConsent = MutablePref(false)
        val recap = MutablePref(true)
        val translation = MutablePref(true)
        val zoom = MutablePref(true)
        val activeProvider = MutablePref(activeProviderId)
        val customBaseUrl = MutablePref("")
        val geminiModel = MutablePref("auto")
        val openRouterModel = MutablePref("openrouter/model")
        val openAiModel = MutablePref("gpt-4.1-mini")
        val deepSeekModel = MutablePref("deepseek-chat")
        val groqModel = MutablePref("llama-3.3-70b-versatile")
        val customModel = MutablePref("custom-model")
        val rpmLimit = MutablePref(rpm)
        val spendCapCents = MutablePref(capCents)
        val spentMicroCents = MutablePref(0L)
        val monthKey = MutablePref("2026-12")
        val nowMs = AtomicInteger(100_000)
        val activeMonth = arrayOf("2026-12")

        val aiPrefs = mockk<AiPreferences> {
            every { aiEnabled } returns masterAi.pref
            every { cloudImageUploadConsent } returns imageConsent.pref
            every { recapEnabled } returns recap.pref
            every { translationEnabled } returns translation.pref
            every { smartPanelZoomEnabled } returns zoom.pref
            every { this@mockk.activeProvider } returns activeProvider.pref
            every { customAiBaseUrl } returns customBaseUrl.pref
            every { this@mockk.geminiModel } returns geminiModel.pref
            every { this@mockk.rpmLimit } returns rpmLimit.pref
            every { monthlySpendCapCents } returns spendCapCents.pref
            every { monthlySpentMicroCents } returns spentMicroCents.pref
            every { spendMonthKey } returns monthKey.pref
            every { effectiveModelFor(any()) } answers {
                when (firstArg<AiProviderId>()) {
                    AiProviderId.GEMINI -> geminiModel.pref.get()
                    AiProviderId.OPENROUTER -> openRouterModel.pref.get()
                    AiProviderId.OPENAI -> openAiModel.pref.get()
                    AiProviderId.DEEPSEEK -> deepSeekModel.pref.get()
                    AiProviderId.GROQ -> groqModel.pref.get()
                    AiProviderId.CUSTOM -> customModel.pref.get()
                }
            }
        }
        val familyPrefs = mockk<FamilyModePreferences> {
            every { enabled } returns familyMode.pref
        }
        val vault = InMemoryAiCredentialVault(initialKeys)
        val network = mockk<NetworkHelper> { every { client } returns OkHttpClient() }
        val privacyGuard = AiPrivacyGuard(aiPrefs, familyPrefs)
        val budgetTracker = AiBudgetTracker(aiPrefs).apply {
            monotonicMillis = { nowMs.get().toLong() }
            currentMonthKey = { activeMonth[0] }
        }
        val geminiEngine = CloudGeminiEngine(network, aiPrefs, familyPrefs, vault).apply {
            apiFactory = { GeminiApi(geminiClient) }
        }
        val hub = AiProviderHub(network, aiPrefs, vault, privacyGuard, budgetTracker, geminiEngine).apply {
            openAiApiFactory = { OpenAiCompatibleApi(openAiClient) }
        }
        return HubHarness(
            hub = hub,
            budgetTracker = budgetTracker,
            vault = vault,
            masterAi = masterAi,
            familyMode = familyMode,
            activeProvider = activeProvider,
            rpmLimit = rpmLimit,
            spendCapCents = spendCapCents,
            spentMicroCents = spentMicroCents,
            monthKey = monthKey,
            nowMs = nowMs,
            activeMonth = activeMonth,
        )
    }

    private fun jsonClient(counter: AtomicInteger, model: String = "fixture-model", reply: String = "OK", delayMs: Long = 0L): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                counter.incrementAndGet()
                if (delayMs > 0) Thread.sleep(delayMs)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"model":"$model","choices":[{"message":{"content":"$reply"}}]}""".toResponseBody())
                    .build()
            }
            .build()

    @Test
    fun `auto priority order and explicit provider pinning resolve accurately`() {
        val h = harness(
            openAiClient = jsonClient(AtomicInteger()),
            initialKeys = mapOf(AiProviderId.GROQ to "gsk-1234", AiProviderId.OPENAI to "sk-1234"),
            activeProviderId = "auto",
        )
        h.hub.resolveActiveProvider()?.first shouldBe AiProviderId.OPENAI

        h.activeProvider.pref.set(AiProviderId.GROQ.id)
        h.hub.resolveActiveProvider()?.first shouldBe AiProviderId.GROQ

        h.hub.resolveActiveProvider(explicit = AiProviderId.DEEPSEEK) shouldBe null
    }

    @Test
    fun `cache hit skips network and master AI off clears cache fail closed`() = runTest {
        val hits = AtomicInteger(0)
        val h = harness(
            openAiClient = jsonClient(hits, reply = "Cached reply"),
            initialKeys = mapOf(AiProviderId.OPENAI to "sk-1234"),
        )
        val req = AiHubRequest(
            feature = "recap:overview",
            capability = AiCapability.SPOILER_SAFE_RECAP,
            prompt = "Hello",
        )
        val first = h.hub.execute(req).getOrThrow()
        first.cacheHit shouldBe false
        first.executionMode shouldBe AiExecutionMode.CLOUD_OPENAI_COMPATIBLE
        hits.get() shouldBe 1

        val second = h.hub.execute(req).getOrThrow()
        second.cacheHit shouldBe true
        hits.get() shouldBe 1

        h.masterAi.pref.set(false)
        val blocked = h.hub.execute(req)
        blocked.isFailure shouldBe true
        h.hub.cacheSize() shouldBe 0
    }

    @Test
    fun `concurrent identical requests deduplicate into single HTTP call`() = runBlocking<Unit> {
        val hits = AtomicInteger(0)
        val h = harness(
            openAiClient = jsonClient(hits, reply = "Single call", delayMs = 120L),
            initialKeys = mapOf(AiProviderId.OPENAI to "sk-1234"),
        )
        val req = AiHubRequest(
            feature = "dedup",
            capability = AiCapability.TEXT_GENERATION,
            prompt = "Same prompt",
        )
        val results = listOf(
            async { h.hub.execute(req) },
            async { h.hub.execute(req) },
            async { h.hub.execute(req) },
        ).awaitAll()
        results.forEach { it.getOrThrow().text shouldBe "Single call" }
        hits.get() shouldBe 1
    }

    @Test
    fun `budget tracker enforces RPM window spend cap and month rollover`() = runTest {
        val hits = AtomicInteger(0)
        val h = harness(
            openAiClient = jsonClient(hits),
            initialKeys = mapOf(AiProviderId.OPENAI to "sk-1234"),
            rpm = 2,
            capCents = 1,
        )
        val req = AiHubRequest(
            feature = "rpm-test",
            capability = AiCapability.TEXT_GENERATION,
            prompt = "p",
            bypassCache = true,
        )
        h.hub.execute(req).isSuccess shouldBe true
        h.hub.execute(req).isSuccess shouldBe true
        val rpmBlocked = h.hub.execute(req)
        rpmBlocked.isFailure shouldBe true
        rpmBlocked.exceptionOrNull().shouldBeInstanceOf<AiBudgetExceededException>()
        hits.get() shouldBe 2

        // Advance monotonic window past 60s
        h.nowMs.addAndGet(61_000)
        h.budgetTracker.recordActualCost(1L * AiBudgetTracker.MICRO_CENTS_PER_CENT)
        val capBlocked = h.hub.execute(req)
        capBlocked.isFailure shouldBe true
        capBlocked.exceptionOrNull().shouldBeInstanceOf<AiBudgetExceededException>()

        // Rollover to next month resets spent counter
        h.activeMonth[0] = "2027-01"
        h.budgetTracker.currentMonthlySpendCents() shouldBe 0L
        h.hub.execute(req).isSuccess shouldBe true
    }

    @Test
    fun `ledger caps at 64 entries and redacts secrets from error messages`() = runTest {
        val secret = "sk-secret-ledger-5555"
        val errorClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(500)
                    .message("Server Error")
                    .body("""{"error":{"message":"boom $secret"}}""".toResponseBody())
                    .build()
            }
            .build()
        val h = harness(
            openAiClient = errorClient,
            initialKeys = mapOf(AiProviderId.OPENAI to secret),
        )
        repeat(70) { idx ->
            h.hub.recordOfflineExecution("feature-$idx")
        }
        h.hub.ledger.snapshot().size shouldBe 64
        h.hub.ledger.latestEntry()?.executionMode shouldBe AiExecutionMode.OFFLINE_DETERMINISTIC

        val failure = h.hub.execute(
            AiHubRequest(
                feature = "err-check",
                capability = AiCapability.TEXT_GENERATION,
                prompt = "hi",
            ),
        )
        failure.isFailure shouldBe true
        failure.exceptionOrNull()?.message.orEmpty() shouldNotContain secret
        h.hub.ledger.latestEntry()?.fallbackReason.orEmpty() shouldNotContain secret
        h.hub.ledger.latestEntry()?.fallbackReason.orEmpty() shouldContain "[redacted]"
    }
}
