/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 *
 * Vibe search tests. The HTTP layer is a recording fixture client, so the
 * consent guarantee is asserted at the wire level: after a decline, zero
 * requests may exist.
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.family.FamilyModePreferences

class VibeSearchTest {

    private val requests = mutableListOf<Request>()

    private fun familyModeOff(): FamilyModePreferences {
        val pref = mockk<Preference<Boolean>> { every { get() } returns false }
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

    private fun vibeSearch(enabled: Boolean, key: String, answerText: String): VibeSearch {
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
        val engine = CloudGeminiEngine(network, preferences(enabled), familyModeOff(), vault(key)).apply {
            apiFactory = { GeminiApi(transport) }
        }
        return VibeSearch(engine)
    }

    private val approveAll: AuthorizeAiContext = { _, prompt -> prompt.categories }

    @Test
    fun `prompt carries the description as a required, sanitized genre section`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        val prompt = vibe.buildPrompt("cozy cooking stories, api_key: hunter2")

        assertFalse(prompt.canSend(emptySet()))
        assertTrue(prompt.canSend(setOf(RemoteAiContext.GENRE_PREFERENCES)))

        val rendered = prompt.render(setOf(RemoteAiContext.GENRE_PREFERENCES))
        assertTrue(rendered.contains("cozy cooking stories"))
        assertFalse(rendered.contains("hunter2"), "credentials in the description must be redacted")
    }

    @Test
    fun `parseTitles reads a bare JSON array`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        assertEquals(
            listOf("Yotsuba&!", "A Bride's Story"),
            vibe.parseTitles("""["Yotsuba&!", "A Bride's Story"]"""),
        )
    }

    @Test
    fun `parseTitles tolerates prose and code fences around the array`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        val text = "Here are some picks:\n```json\n[\"Berserk\", \"Vinland Saga\"]\n```\nEnjoy!"
        assertEquals(listOf("Berserk", "Vinland Saga"), vibe.parseTitles(text))
    }

    @Test
    fun `parseTitles degrades malformed answers to no suggestions`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        assertEquals(emptyList<String>(), vibe.parseTitles("I could not find anything."))
        assertEquals(emptyList<String>(), vibe.parseTitles("[1, 2, 3]"))
        assertEquals(emptyList<String>(), vibe.parseTitles(""))
    }

    @Test
    fun `parseTitles still finds the array when the model wraps it in an object`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        assertEquals(listOf("Berserk"), vibe.parseTitles("""{"titles": ["Berserk"]}"""))
    }

    @Test
    fun `parseTitles trims, dedupes and caps the list`() {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[]")
        val raw = (listOf(" Berserk ", "Berserk", "") + (1..15).map { "Title $it" })
            .joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        val parsed = vibe.parseTitles(raw)
        assertEquals(10, parsed.size)
        assertEquals("Berserk", parsed.first())
    }

    @Test
    fun `declining consent throws and makes zero network calls`() = runTest {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "[\"Berserk\"]")
        try {
            vibe.search("dark revenge epics") { _, _ -> null }
            error("Declining should cancel the request")
        } catch (e: AiConsentDeclined) {
            assertTrue(requests.isEmpty(), "a declined vibe search must not touch the network")
        }
    }

    @Test
    fun `an approved search returns the parsed titles`() = runTest {
        val vibe = vibeSearch(
            enabled = true,
            key = "key",
            answerText = "[\"Berserk\", \"Vinland Saga\"]",
        )
        val titles = vibe.search("dark revenge epics", approveAll)
        assertEquals(listOf("Berserk", "Vinland Saga"), titles)
        assertEquals(1, requests.size)
        assertEquals("generativelanguage.googleapis.com", requests.single().url.host)
    }

    @Test
    fun `an unparseable answer becomes no suggestions, not an error`() = runTest {
        val vibe = vibeSearch(enabled = true, key = "key", answerText = "no idea, sorry")
        assertEquals(emptyList<String>(), vibe.search("something obscure", approveAll))
    }

    @Test
    fun `AI off means no consent prompt and no network calls`() = runTest {
        val vibe = vibeSearch(enabled = false, key = "", answerText = "[\"Berserk\"]")
        var authorizeCalled = false
        val titles = vibe.search("dark revenge epics") { _, _ ->
            authorizeCalled = true
            null
        }
        assertEquals(emptyList<String>(), titles)
        assertFalse(authorizeCalled)
        assertTrue(requests.isEmpty())
    }
}
