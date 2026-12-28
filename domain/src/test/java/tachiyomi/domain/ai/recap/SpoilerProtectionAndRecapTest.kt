package tachiyomi.domain.ai.recap

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.ai.AiBudgetTracker
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.ai.AiPreferences
import tachiyomi.domain.ai.AiPrivacyGuard
import tachiyomi.domain.ai.AiProviderHub
import tachiyomi.domain.ai.AiProviderId
import tachiyomi.domain.ai.CloudGeminiEngine
import tachiyomi.domain.ai.GeminiApi
import tachiyomi.domain.ai.InMemoryAiCredentialVault
import tachiyomi.domain.ai.OpenAiCompatibleApi
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.family.FamilyModePreferences
import tachiyomi.domain.manga.model.Manga
import java.util.concurrent.atomic.AtomicInteger

class SpoilerProtectionAndRecapTest {

    private fun chapter(
        id: Long,
        number: Double,
        name: String = "Chapter ${SpoilerProtectionEngine.formatChapterNumber(number)}",
        read: Boolean = false,
        lastPageRead: Long = 0L,
    ): Chapter = Chapter.create().copy(
        id = id,
        mangaId = 1L,
        name = name,
        chapterNumber = number,
        read = read,
        lastPageRead = lastPageRead,
        sourceOrder = id,
    )

    private val sampleManga = Manga.create().copy(
        id = 1L,
        title = "Lantern Watch",
        author = "K. Sato",
        description = "An apprentice keeper guards coastal beacons.",
        genre = listOf("Mystery", "Adventure"),
    )

    private fun service(
        aiEnabled: Boolean = true,
        recapEnabled: Boolean = true,
        familyModeOn: Boolean = false,
        apiKey: String = "sk-fixture-1234",
        reply: String = "Up to chapter 3, the harbor fog arrives. In Ch. 12 the lighthouse falls.",
        callCounter: AtomicInteger = AtomicInteger(0),
    ): SpoilerSafeRecapService {
        @Suppress("UNCHECKED_CAST")
        fun <T> pref(initial: T): Preference<T> {
            var current = initial
            return mockk {
                every { get() } answers { current }
                every { set(any()) } answers { current = args[0] as T }
            }
        }
        val aiPrefs = mockk<AiPreferences> {
            every { this@mockk.aiEnabled } returns pref(aiEnabled)
            every { cloudImageUploadConsent } returns pref(false)
            every { this@mockk.recapEnabled } returns pref(recapEnabled)
            every { translationEnabled } returns pref(false)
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
            every { enabled } returns pref(familyModeOn)
        }
        val vault = InMemoryAiCredentialVault(
            if (apiKey.isBlank()) emptyMap() else mapOf(AiProviderId.OPENAI to apiKey),
        )
        val network = mockk<NetworkHelper> { every { client } returns OkHttpClient() }
        val openAiClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                callCounter.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"model":"gpt-4.1-mini","choices":[{"message":{"content":"$reply"}}]}""".toResponseBody())
                    .build()
            }
            .build()
        val privacyGuard = AiPrivacyGuard(aiPrefs, familyPrefs)
        val budgetTracker = AiBudgetTracker(aiPrefs).apply { currentMonthKey = { "2026-12" } }
        val geminiEngine = CloudGeminiEngine(network, aiPrefs, familyPrefs, vault).apply {
            apiFactory = { GeminiApi(OkHttpClient()) }
        }
        val hub = AiProviderHub(network, aiPrefs, vault, privacyGuard, budgetTracker, geminiEngine).apply {
            openAiApiFactory = { OpenAiCompatibleApi(openAiClient) }
        }
        return SpoilerSafeRecapService(hub, privacyGuard)
    }

    @Test
    fun `computeBoundary returns 0 for unread series and caps when reading earlier chapter`() {
        val unread = listOf(chapter(1, 1.0), chapter(2, 2.0))
        val unreadBoundary = SpoilerProtectionEngine.computeBoundary(1L, unread)
        unreadBoundary.maxUnlockedChapterNumber shouldBe 0.0
        SpoilerProtectionEngine.filterAllowedChapters(unread, unreadBoundary).shouldBeEmpty()

        val progressed = listOf(
            chapter(1, 1.0, read = true),
            chapter(2, 2.0, read = true),
            chapter(3, 3.0, read = true),
            chapter(4, 4.0, read = false),
        )
        val fullBoundary = SpoilerProtectionEngine.computeBoundary(1L, progressed)
        fullBoundary.maxUnlockedChapterNumber shouldBe 3.0
        SpoilerProtectionEngine.filterAllowedChapters(progressed, fullBoundary).map { it.id } shouldContainExactly listOf(1L, 2L, 3L)

        val clamped = SpoilerProtectionEngine.computeBoundary(
            mangaId = 1L,
            chapters = progressed,
            currentChapterOverride = progressed[1],
            currentPageOverride = 5,
        )
        clamped.maxUnlockedChapterNumber shouldBe 2.0
        clamped.lastReadPageIndex shouldBe 5
    }

    @Test
    fun `sanitize redacts future chapter mentions and protected keywords unless revealed`() {
        val boundary = SpoilerBoundary(
            mangaId = 1L,
            maxUnlockedChapterNumber = 5.0,
            maxUnlockedChapterIndex = 4,
            lastReadPageIndex = 0,
            protectedKeywords = setOf("traitor"),
        )
        val raw = "The crew sails west in Ch. 3. The harbor falls in Ch. 12. " +
            "Everything changes in Chapter 15.5! A storm hits ep. 20. " +
            "See c14 for the aftermath. The traitor flees north."

        val filtered = SpoilerProtectionEngine.sanitize(raw, boundary)
        filtered.visibleText shouldContain "The crew sails west in Ch. 3."
        filtered.visibleText shouldNotContain "harbor falls"
        filtered.visibleText shouldNotContain "15.5"
        filtered.visibleText shouldNotContain "ep. 20"
        filtered.visibleText shouldNotContain "c14"
        filtered.visibleText shouldNotContain "traitor"
        filtered.hiddenSpoilerCount shouldBe 5
        filtered.blockedChapters shouldContainExactly setOf(12.0, 15.5, 20.0, 14.0)

        val revealed = SpoilerProtectionEngine.sanitize(raw, boundary, explicitUserReveal = true)
        revealed.visibleText shouldBe raw
        revealed.hiddenSpoilerCount shouldBe 0
        revealed.isRevealedByUser shouldBe true
    }

    @Test
    fun `incognito mode suppresses INACTIVITY_RETURN_RECAP`() = runTest {
        val svc = service()
        val res = svc.generate(
            request = RecapRequest(
                manga = sampleManga,
                chapters = listOf(chapter(1, 1.0, read = true)),
                mode = RecapMode.INACTIVITY_RETURN_RECAP,
                isIncognito = true,
            ),
            preferCloud = false,
            authorize = { _, p -> p.categories },
        )
        assertNull(res)
    }

    @Test
    fun `offline recap works deterministically without network calls`() = runTest {
        val calls = AtomicInteger(0)
        val svc = service(callCounter = calls)
        val res = svc.generate(
            request = RecapRequest(
                manga = sampleManga,
                chapters = listOf(chapter(1, 1.0, read = true), chapter(2, 2.0, read = false)),
                mode = RecapMode.PREVIOUSLY_ON,
            ),
            preferCloud = false,
            authorize = { _, _ -> null },
        )!!
        res.executionMode shouldBe AiExecutionMode.OFFLINE_DETERMINISTIC
        res.safeThroughChapter shouldBe 1.0
        res.filtered.visibleText shouldContain "Ch. 1"
        res.filtered.visibleText shouldNotContain "Chapter 2"
        calls.get() shouldBe 0
    }

    @Test
    fun `cloud recap decline throws AiConsentDeclined with zero network calls and approval sanitizes spoilers`() = runTest {
        val calls = AtomicInteger(0)
        val svc = service(callCounter = calls)
        val chapters = listOf(chapter(1, 1.0, read = true), chapter(2, 3.0, read = true), chapter(3, 12.0, read = false))
        val request = RecapRequest(manga = sampleManga, chapters = chapters, mode = RecapMode.STORY_ARC_RECAP)

        assertThrows(AiConsentDeclined::class.java) {
            kotlinx.coroutines.runBlocking {
                svc.generate(request, preferCloud = true, authorize = { _, _ -> null })
            }
        }
        calls.get() shouldBe 0

        val approved = svc.generate(request, preferCloud = true, authorize = { _, p -> p.categories })!!
        calls.get() shouldBe 1
        approved.executionMode shouldBe AiExecutionMode.CLOUD_OPENAI_COMPATIBLE
        approved.filtered.hiddenSpoilerCount shouldBe 1
        approved.filtered.visibleText shouldNotContain "lighthouse falls"
        approved.unredactedText.orEmpty() shouldContain "lighthouse falls"
    }

    @Test
    fun `family mode falls back to offline recap with zero network calls`() = runTest {
        val calls = AtomicInteger(0)
        val svc = service(familyModeOn = true, callCounter = calls)
        val res = svc.generate(
            request = RecapRequest(
                manga = sampleManga,
                chapters = listOf(chapter(1, 1.0, read = true)),
                mode = RecapMode.SERIES_OVERVIEW,
            ),
            preferCloud = true,
            authorize = { _, p -> p.categories },
        )!!
        res.executionMode shouldBe AiExecutionMode.OFFLINE_DETERMINISTIC
        res.fallbackReason.orEmpty() shouldContain "Family Mode"
        calls.get() shouldBe 0
    }
}
