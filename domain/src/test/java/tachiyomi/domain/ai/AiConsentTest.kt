/*
 * Consent-gate and sanitizer tests. The gate tests use a recording `send`
 * lambda: the guarantee under test is that on decline the lambda — and
 * therefore any network call behind it — is never invoked.
 */
package tachiyomi.domain.ai

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AiConsentTest {

    private fun prompt() = RemoteAiPrompt(
        instructions = "Summarize the following.",
        sections = mapOf(
            RemoteAiContext.SERIES_DETAILS to "A series about fixture pirates.",
            RemoteAiContext.GENRE_PREFERENCES to "Action, Adventure",
        ),
    )

    @Test
    fun `declining a context prompt throws before send is invoked`() = runTest {
        var sendInvoked = false
        try {
            sendApprovedAiContext(
                destination = GEMINI_DESTINATION,
                prompt = prompt(),
                authorize = { _, _ -> null },
                send = {
                    sendInvoked = true
                    "unreachable"
                },
            )
            error("Declining should cancel the request")
        } catch (e: AiConsentDeclined) {
            assertFalse(sendInvoked, "send must never run after a decline")
        }
    }

    @Test
    fun `an empty or invalid selection is treated as a decline`() = runTest {
        var sendInvoked = false
        try {
            sendApprovedAiContext(
                destination = GEMINI_DESTINATION,
                prompt = prompt(),
                authorize = { _, _ -> emptySet() },
                send = {
                    sendInvoked = true
                    "unreachable"
                },
            )
            error("An empty selection should cancel the request")
        } catch (e: AiConsentDeclined) {
            assertFalse(sendInvoked)
        }
    }

    @Test
    fun `approving sends only the selected sections`() = runTest {
        var sentPrompt: String? = null
        val result = sendApprovedAiContext(
            destination = GEMINI_DESTINATION,
            prompt = prompt(),
            authorize = { destination, p ->
                assertEquals(GEMINI_DESTINATION, destination)
                assertEquals(setOf(RemoteAiContext.SERIES_DETAILS, RemoteAiContext.GENRE_PREFERENCES), p.categories)
                setOf(RemoteAiContext.GENRE_PREFERENCES)
            },
            send = { rendered ->
                sentPrompt = rendered
                "answer"
            },
        )
        assertEquals("answer", result)
        val rendered = checkNotNull(sentPrompt)
        assertTrue(rendered.contains("Summarize the following."))
        assertTrue(rendered.contains("Action, Adventure"))
        assertFalse(rendered.contains("fixture pirates"), "Unselected sections must not be sent")
    }

    @Test
    fun `declining a fixed prompt throws before send is invoked`() = runTest {
        var sendInvoked = false
        try {
            sendApprovedAiCall(
                destination = GEMINI_DESTINATION,
                prompt = GEMINI_TEST_PROMPT,
                authorize = { _, _ -> false },
                send = {
                    sendInvoked = true
                    "unreachable"
                },
            )
            error("Declining should cancel the request")
        } catch (e: AiConsentDeclined) {
            assertFalse(sendInvoked, "send must never run after a decline")
        }
    }

    @Test
    fun `approving a fixed prompt sends it verbatim`() = runTest {
        val result = sendApprovedAiCall(
            destination = GEMINI_DESTINATION,
            prompt = GEMINI_TEST_PROMPT,
            authorize = { destination, shown ->
                assertEquals(GEMINI_DESTINATION, destination)
                assertEquals(GEMINI_TEST_PROMPT, shown)
                true
            },
            send = { it },
        )
        assertEquals(GEMINI_TEST_PROMPT, result)
    }

    @Test
    fun `prompt sections are sanitized at construction`() {
        val rendered = RemoteAiPrompt(
            instructions = "Translate.",
            sections = mapOf(
                RemoteAiContext.TRANSLATION_INPUT to "Hello!\nAuthorization: Bearer example-secret",
            ),
        ).render(setOf(RemoteAiContext.TRANSLATION_INPUT))
        assertTrue(rendered.contains("Hello!"))
        assertFalse(rendered.contains("example-secret"))
    }

    @Test
    fun `sanitization removes credentials from headers links and malformed credential lines`() {
        val clean = sanitizeAiText(
            """
            Keep this dialogue.
            Cookie: login=alpha
            Proxy-Authorization=Bearer bravo
            See https://user:charlie@example.test/story?search=delta
            access_token="echo
            Also Bearer foxtrot and ghp_1234567890123456.
            """.trimIndent(),
        )
        assertTrue(clean.contains("Keep this dialogue."))
        assertTrue(clean.contains("https://example.test/story"))
        listOf("alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "ghp_").forEach {
            assertFalse(clean.contains(it), "Found $it in sanitized text")
        }
        assertEquals(clean, sanitizeAiText(clean))
    }
}
