package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException

const val DIAGNOSTICS_SUMMARY_INSTRUCTIONS = """
You are explaining an InkCurl diagnostics report to the app's owner, a non-technical reader.

The report below was collected locally on their device and already redacted (no keys, tokens, or private paths). Explain it in plain language:

- Go check by check: what the check looks at, what its result means, and whether it needs attention.
- End with a short numbered list of next steps, most useful first. Only suggest steps the report supports (for example: open Source health, review and trust a pending extension, check a repository later).
- Be honest about uncertainty: a single failed probe does NOT mean a source or repository is permanently dead, and an empty check just means it has not run yet.
- Never invent results that are not in the report.
- This summary is advisory only — say so in one line at the end.
"""

/**
 * "Explain with AI" for the App Diagnostics hub: turns the local, redacted
 * diagnostics report into a plain-language summary with next steps. This is
 * the Automatic Crash Visibility wishlist item — the report explains itself
 * instead of handing the user a raw dump.
 *
 * The report travels as the required [RemoteAiContext.DIAGNOSTICS_REPORT]
 * section, so it is sanitized before the consent preview and only sent when
 * the user opts that category in. Local checks never need AI: they run with
 * AI off, and this summary only runs on an explicit tap behind the consent
 * gate. Family Mode hard-off comes from [CloudGeminiEngine.isAvailable].
 */
@Inject
@SingleIn(AppScope::class)
class AiDiagnosticsSummarizer(
    private val engine: CloudGeminiEngine,
) {

    val isAvailable: Boolean
        get() = engine.isAvailable

    fun buildPrompt(redactedReportMarkdown: String): RemoteAiPrompt = RemoteAiPrompt(
        instructions = DIAGNOSTICS_SUMMARY_INSTRUCTIONS.trim(),
        sections = mapOf(RemoteAiContext.DIAGNOSTICS_REPORT to redactedReportMarkdown),
        required = setOf(RemoteAiContext.DIAGNOSTICS_REPORT),
    )

    /**
     * Asks the AI to explain [redactedReportMarkdown]. Returns null when AI
     * is unavailable or the engine fails. Throws [AiConsentDeclined] when
     * the user declines the consent prompt — in that case nothing was sent.
     */
    suspend fun summarize(redactedReportMarkdown: String, authorize: AuthorizeAiContext): String? {
        if (!engine.isAvailable) return null
        if (redactedReportMarkdown.isBlank()) return null
        return try {
            val text = sendApprovedAiContext(
                destination = GEMINI_DESTINATION,
                prompt = buildPrompt(redactedReportMarkdown),
                authorize = authorize,
                send = { rendered -> engine.generateText(rendered).getOrThrow() },
            )
            text.trim().takeIf { it.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
