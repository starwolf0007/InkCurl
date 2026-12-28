package tachiyomi.domain.ai.recap

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.ai.AiCapability
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.ai.AiHubRequest
import tachiyomi.domain.ai.AiPolicyDecision
import tachiyomi.domain.ai.AiPrivacyGuard
import tachiyomi.domain.ai.AiProviderHub
import tachiyomi.domain.ai.AuthorizeAiContext
import tachiyomi.domain.ai.RemoteAiContext
import tachiyomi.domain.ai.RemoteAiPrompt
import tachiyomi.domain.ai.sendApprovedAiContext
import tachiyomi.domain.chapter.model.Chapter

/**
 * Generates spoiler-safe recaps across all 6 [RecapMode]s:
 * - Always provides a deterministic offline summary built strictly from local
 *   metadata and chapters `<= SpoilerBoundary` (honestly labeled
 *   [AiExecutionMode.OFFLINE_DETERMINISTIC]).
 * - Suppresses [RecapMode.INACTIVITY_RETURN_RECAP] in Incognito mode.
 * - Cloud synthesis runs ONLY when `preferCloud == true`, [AiPrivacyGuard]
 *   allows [AiCapability.SPOILER_SAFE_RECAP], a provider is configured, and
 *   the user approves the sanitized prompt via [authorize].
 */
@Inject
@SingleIn(AppScope::class)
class SpoilerSafeRecapService(
    private val aiProviderHub: AiProviderHub,
    private val privacyGuard: AiPrivacyGuard,
) {

    fun isCloudRecapAvailable(): Boolean = aiProviderHub.isAnyCloudProviderAvailable(AiCapability.SPOILER_SAFE_RECAP)

    fun buildPrompt(
        request: RecapRequest,
        boundary: SpoilerBoundary,
        allowedChapters: List<Chapter>,
    ): RemoteAiPrompt {
        val boundaryLabel = if (boundary.maxUnlockedChapterNumber > 0.0) {
            "Chapter ${SpoilerProtectionEngine.formatChapterNumber(boundary.maxUnlockedChapterNumber)}"
        } else {
            "No chapters read yet (premise only)"
        }
        val instructions = buildString {
            appendLine("You are a spoiler-safe manga reading companion.")
            appendLine("MODE: ${request.mode.promptLabel}")
            appendLine("LENGTH: Up to ${request.length.maxSentences} concise sentences.")
            appendLine(
                "STRICT SPOILER BOUNDARY: $boundaryLabel. NEVER reveal, hint at, or reference any event past $boundaryLabel.",
            )
            append("Write in plain, calm prose with no markdown headings.")
        }

        val details = buildString {
            appendLine("Title: ${request.manga.title}")
            request.manga.author?.takeIf { it.isNotBlank() }?.let { appendLine("Author: $it") }
            request.manga.genre?.takeIf { it.isNotEmpty() }?.let { appendLine("Genres: ${it.joinToString(", ")}") }
            request.manga.description?.takeIf { it.isNotBlank() }?.let {
                appendLine("Synopsis: ${it.take(1200)}")
            }
        }.trim()

        val history = buildString {
            if (allowedChapters.isEmpty()) {
                append("No chapters read yet.")
            } else {
                val recent = allowedChapters.takeLast(MAX_CHAPTERS_IN_PROMPT)
                appendLine("Allowed read chapters (up to $boundaryLabel):")
                recent.forEach { ch ->
                    val label = ch.name.ifBlank {
                        "Chapter ${SpoilerProtectionEngine.formatChapterNumber(ch.chapterNumber)}"
                    }
                    appendLine("- $label")
                }
            }
        }.trim()

        return RemoteAiPrompt(
            instructions = instructions,
            sections = mapOf(
                RemoteAiContext.SERIES_DETAILS to details,
                RemoteAiContext.READING_HISTORY to history,
            ),
            required = setOf(RemoteAiContext.SERIES_DETAILS),
        )
    }

    fun buildOfflineRecap(
        request: RecapRequest,
        boundary: SpoilerBoundary,
        allowedChapters: List<Chapter>,
        fallbackReason: String? = null,
    ): RecapResult {
        val chapterLabel = SpoilerProtectionEngine.formatChapterNumber(boundary.maxUnlockedChapterNumber)
        val raw = buildString {
            when (request.mode) {
                RecapMode.SERIES_OVERVIEW -> {
                    append(request.manga.title)
                    request.manga.author?.takeIf { it.isNotBlank() }?.let { append(" by $it") }
                    append(". ")
                    val genres = request.manga.genre?.takeIf { it.isNotEmpty() }
                    if (genres != null) {
                        append("Genres: ${genres.take(5).joinToString(", ")}. ")
                    }
                    val desc = request.manga.description?.trim()?.takeIf { it.isNotEmpty() }
                    if (desc != null) {
                        append(desc.take(520))
                    } else {
                        append("No local synopsis is saved for this series yet.")
                    }
                }
                RecapMode.CHAPTER_RECAP,
                RecapMode.PREVIOUSLY_ON,
                RecapMode.STORY_ARC_RECAP,
                RecapMode.INACTIVITY_RETURN_RECAP,
                -> {
                    if (allowedChapters.isEmpty()) {
                        append("You haven't recorded any read chapters for ${request.manga.title} yet. ")
                        request.manga.description?.trim()?.takeIf { it.isNotEmpty() }?.let {
                            append(it.take(360))
                        }
                    } else {
                        val last = allowedChapters.last()
                        val recentNames = allowedChapters.takeLast(3).joinToString(", ") {
                            it.name.ifBlank { "Ch. ${SpoilerProtectionEngine.formatChapterNumber(it.chapterNumber)}" }
                        }
                        append("Caught up through Ch. $chapterLabel")
                        if (boundary.lastReadPageIndex > 0) {
                            append(" (page ${boundary.lastReadPageIndex + 1})")
                        }
                        append(". ")
                        append("Recent chapters covered: $recentNames. ")
                        if (request.mode == RecapMode.INACTIVITY_RETURN_RECAP) {
                            append(
                                "Picking up from ${last.name.ifBlank {
                                    "Ch. $chapterLabel"
                                }} keeps later twists protected.",
                            )
                        }
                    }
                }
                RecapMode.CHARACTER_REFRESHER -> {
                    append("Offline refresher for ${request.manga.title}")
                    if (boundary.maxUnlockedChapterNumber > 0.0) {
                        append(" (safe through Ch. $chapterLabel)")
                    }
                    append(". ")
                    val desc = request.manga.description?.trim()?.takeIf { it.isNotEmpty() }
                    if (desc != null) {
                        append(desc.take(400))
                    } else {
                        append(
                            "Connect an AI provider in Settings → AI for character breakdowns up to your current chapter.",
                        )
                    }
                }
            }
        }.trim()

        val filtered = SpoilerProtectionEngine.sanitize(raw, boundary)
        aiProviderHub.recordOfflineExecution(
            feature = "recap:${request.mode.name.lowercase()}",
            fallbackReason = fallbackReason,
        )
        return RecapResult(
            mangaId = request.manga.id,
            mode = request.mode,
            safeThroughChapter = boundary.maxUnlockedChapterNumber,
            filtered = filtered,
            executionMode = AiExecutionMode.OFFLINE_DETERMINISTIC,
            providerLabel = "",
            fromCache = false,
            fallbackReason = fallbackReason,
            unredactedText = raw,
        )
    }

    suspend fun generate(
        request: RecapRequest,
        preferCloud: Boolean,
        authorize: AuthorizeAiContext,
    ): RecapResult? {
        if (request.isIncognito && request.mode == RecapMode.INACTIVITY_RETURN_RECAP) {
            return null
        }

        val boundary = SpoilerProtectionEngine.computeBoundary(
            mangaId = request.manga.id,
            chapters = request.chapters,
            currentChapterOverride = request.currentChapter,
            currentPageOverride = request.currentPage,
        )
        val allowedChapters = SpoilerProtectionEngine.filterAllowedChapters(request.chapters, boundary)

        if (!preferCloud) {
            return buildOfflineRecap(request, boundary, allowedChapters)
        }

        val decision = privacyGuard.evaluate(AiCapability.SPOILER_SAFE_RECAP)
        if (decision is AiPolicyDecision.Blocked) {
            return buildOfflineRecap(request, boundary, allowedChapters, fallbackReason = decision.message)
        }

        val resolved = aiProviderHub.resolveActiveProvider()
            ?: return buildOfflineRecap(
                request,
                boundary,
                allowedChapters,
                fallbackReason = "No AI provider configured",
            )

        val (providerId, _) = resolved
        val prompt = buildPrompt(request, boundary, allowedChapters)
        val destination = aiProviderHub.destinationFor(providerId)

        return try {
            var hubResponse: tachiyomi.domain.ai.AiHubResponse? = null
            val text = sendApprovedAiContext(
                destination = destination,
                prompt = prompt,
                authorize = authorize,
                send = { rendered ->
                    val resp = aiProviderHub.execute(
                        AiHubRequest(
                            feature = "recap:${request.mode.name.lowercase()}",
                            capability = AiCapability.SPOILER_SAFE_RECAP,
                            prompt = rendered,
                            bypassCache = request.forceRegenerate,
                        ),
                    ).getOrThrow()
                    hubResponse = resp
                    resp.text
                },
            )
            val filtered = SpoilerProtectionEngine.sanitize(text, boundary)
            RecapResult(
                mangaId = request.manga.id,
                mode = request.mode,
                safeThroughChapter = boundary.maxUnlockedChapterNumber,
                filtered = filtered,
                executionMode = hubResponse?.executionMode ?: AiExecutionMode.OFFLINE_DETERMINISTIC,
                providerLabel = hubResponse?.modelId.orEmpty(),
                fromCache = hubResponse?.cacheHit ?: false,
                unredactedText = text,
            )
        } catch (declined: AiConsentDeclined) {
            throw declined
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            buildOfflineRecap(request, boundary, allowedChapters, fallbackReason = e.message)
        }
    }

    private companion object {
        const val MAX_CHAPTERS_IN_PROMPT = 30
    }
}
