/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package tachiyomi.domain.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Categories of user context a cloud AI request may include. All are opt-in per request. */
enum class RemoteAiContext {
    PAGE_TEXT,
    TRANSLATION_INPUT,
    SERIES_DETAILS,
    READING_HISTORY,
    GENRE_PREFERENCES,
    DIAGNOSTICS_REPORT,
}

/**
 * A cloud AI prompt split into an app-authored [instructions] part and
 * per-category context [sections]. Sections are sanitized at construction
 * (see [sanitizeAiText]) so credentials can never reach the consent preview
 * or the wire, and blank sections are dropped.
 */
class RemoteAiPrompt(
    private val instructions: String,
    sections: Map<RemoteAiContext, String>,
    private val required: Set<RemoteAiContext> = emptySet(),
) {
    private val context = sections.filterValues { it.isNotBlank() }.mapValues { sanitizeAiText(it.value) }
    val categories: Set<RemoteAiContext> get() = context.keys

    fun canSend(selected: Set<RemoteAiContext>): Boolean =
        selected.isNotEmpty() && selected.all { it in categories } && selected.containsAll(required)

    fun render(selected: Set<RemoteAiContext>): String =
        (listOf(instructions) + context.filterKeys { it in selected }.values).joinToString("\n\n")
}

/** Thrown when the user declines a cloud AI request. No network call has been made. */
class AiConsentDeclined : CancellationException("AI request declined by user")

/**
 * Authorization callback: shows [destination] and [prompt] to the user and
 * returns the context categories they approved, or null if they declined.
 */
typealias AuthorizeAiContext = suspend (destination: String, prompt: RemoteAiPrompt) -> Set<RemoteAiContext>?

/**
 * The ONLY sanctioned path for sending a categorized prompt to a cloud AI
 * provider. [send] is invoked exclusively after [authorize] returns a
 * selection that [RemoteAiPrompt.canSend] accepts; on decline (null) or an
 * invalid selection it throws [AiConsentDeclined] BEFORE [send] runs, so a
 * declined request makes zero network calls.
 */
suspend fun sendApprovedAiContext(
    destination: String,
    prompt: RemoteAiPrompt,
    authorize: AuthorizeAiContext,
    send: suspend (String) -> String,
): String {
    val selected = authorize(destination, prompt)?.takeIf(prompt::canSend) ?: throw AiConsentDeclined()
    currentCoroutineContext().ensureActive()
    return send(prompt.render(selected))
}

/**
 * Authorization callback for a fixed, single prompt (no selectable context):
 * returns true if the user approved sending exactly [prompt] to [destination].
 */
typealias AuthorizeAiCall = suspend (destination: String, prompt: String) -> Boolean

/**
 * The sanctioned path for fixed prompts (e.g. the settings Test Connection):
 * [send] runs only if [authorize] approves the exact prompt; otherwise
 * [AiConsentDeclined] is thrown BEFORE [send] runs — zero network calls.
 */
suspend fun sendApprovedAiCall(
    destination: String,
    prompt: String,
    authorize: AuthorizeAiCall,
    send: suspend (String) -> String,
): String {
    if (!authorize(destination, prompt)) throw AiConsentDeclined()
    currentCoroutineContext().ensureActive()
    return send(prompt)
}
