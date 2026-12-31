/*
 * AI diagnostics summary tests. Same harness as the Fix-with-AI tests: the
 * HTTP layer is a recording fixture client, so a consent decline can be
 * pinned to zero network requests, and Family Mode must make the summary
 * unavailable before any prompt is even built.
 */
package tachiyomi.domain.ai

import eu.kanade.tachiyomi.network.NetworkHelper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.family.FamilyModePreferences

class AiDiagnosticsSummarizerTest {

    private val requests = mutableListOf<Request>()

    private val reportMarkdown = """
        # InkCurl Local Diagnostics

        ## Source health — FAILED
        1 of 3 scanned sources are failing.
        - Dead Source (HTTP_ERROR): HTTP 404 [https://example.org]
    """.trimIndent()

    private fun familyMode(on: Boolean): FamilyModePreferences {
        val pref = mockk<Preference<Boolean>> { every { get() } returns on }
        return mockk { every { enabled } returns pref }
    }

    private fun preferences(enabled: Boolean): AiPreferences {
        fun <T> pref(value: T): Preference<T> = mockk { every { get() } returns value }
        return mockk {
            every { aiEnabled } returns pref(enabled)
            every { geminiModel } returns pref("gemini-3.5-flash-lite")
        }
    }

    private fun vault(key: String): AiCredentialVault =
        InMemoryAiCredentialVault(
            if (key.isBlank()) emptyMap() else mapOf(AiProviderId.GEMINI to key),
        )

    private fun summarizer(
        enabled: Boolean,
        key: String,
        familyModeOn: Boolean = false,
        answerText: String,
    ): AiDiagnosticsSummarizer {
        val transport = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requests.add(chain.request())
                val escaped = answerText.replace("\\", "\\\\").replace("\"", "\\\"")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("Fixture")
                    .body(
                        """{"candidates":[{"content":{"parts":[{"text":"$escaped"}]}}]}"""
                            .toResponseBody(),
                    )
                    .build()
            }
            .build()
        val network = mockk<NetworkHelper> { every { client } returns OkHttpClient() }
        val engine = CloudGeminiEngine(network, preferences(enabled), familyMode(familyModeOn), vault(key)).apply {
            apiFactory = { GeminiApi(transport) }
        }
        return AiDiagnosticsSummarizer(engine)
    }

    private val approveAll: AuthorizeAiContext = { _, prompt -> prompt.categories }

    @Test
    fun `prompt sends the report as a required, sanitized section`() {
        val aiSummarizer = summarizer(enabled = true, key = "key", answerText = "ok")
        val prompt = aiSummarizer.buildPrompt("$reportMarkdown\nContact: password: hunter2")

        assertFalse(prompt.canSend(emptySet()))
        assertTrue(prompt.canSend(setOf(RemoteAiContext.DIAGNOSTICS_REPORT)))

        val rendered = prompt.render(setOf(RemoteAiContext.DIAGNOSTICS_REPORT))
        assertTrue(rendered.contains("Dead Source"))
        assertFalse(rendered.contains("hunter2"), "credentials in the report must be redacted before preview or send")
        assertTrue(rendered.contains("advisory only", ignoreCase = true))
    }

    @Test
    fun `declining consent throws and makes zero network calls`() = runTest {
        val aiSummarizer = summarizer(enabled = true, key = "key", answerText = "summary")
        try {
            aiSummarizer.summarize(reportMarkdown) { _, _ -> null }
            error("Declining should cancel the request")
        } catch (e: AiConsentDeclined) {
            assertTrue(requests.isEmpty(), "a declined summary must not touch the network")
        }
    }

    @Test
    fun `an approved request returns the summary text`() = runTest {
        val aiSummarizer = summarizer(
            enabled = true,
            key = "key",
            answerText = "One source is failing. Next steps: 1. Open Source health.",
        )
        val summary = aiSummarizer.summarize(reportMarkdown, approveAll)
        assertEquals("One source is failing. Next steps: 1. Open Source health.", summary)
        assertEquals(1, requests.size)
        assertEquals("generativelanguage.googleapis.com", requests.single().url.host)
    }

    @Test
    fun `AI off returns null without prompting or sending`() = runTest {
        val aiSummarizer = summarizer(enabled = false, key = "", answerText = "summary")
        var authorizeCalled = false
        val summary = aiSummarizer.summarize(reportMarkdown) { _, _ ->
            authorizeCalled = true
            null
        }
        assertNull(summary)
        assertFalse(authorizeCalled)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `Family Mode makes the summary unavailable with zero network calls`() = runTest {
        val aiSummarizer = summarizer(
            enabled = true,
            key = "key",
            familyModeOn = true,
            answerText = "summary",
        )
        assertFalse(aiSummarizer.isAvailable)
        var authorizeCalled = false
        val summary = aiSummarizer.summarize(reportMarkdown) { _, _ ->
            authorizeCalled = true
            null
        }
        assertNull(summary)
        assertFalse(authorizeCalled)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `blank report returns null without sending`() = runTest {
        val aiSummarizer = summarizer(enabled = true, key = "key", answerText = "summary")
        assertNull(aiSummarizer.summarize("   ", approveAll))
        assertTrue(requests.isEmpty())
    }
}
