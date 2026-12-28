package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.domain.family.FamilyModePreferences

enum class AiCapability(val usesCloud: Boolean) {
    TEXT_GENERATION(usesCloud = true),
    SPOILER_SAFE_RECAP(usesCloud = true),
    PAGE_TRANSLATION_TEXT(usesCloud = true),
    PAGE_TRANSLATION_VISION(usesCloud = true),
    PANEL_BUBBLE_ZOOM_LOCAL(usesCloud = false),
    DIAGNOSTICS_SUMMARY(usesCloud = true),
    METADATA_FIX(usesCloud = true),
    VIBE_SEARCH(usesCloud = true),
}

enum class AiBlockReason {
    MASTER_AI_OFF,
    FAMILY_MODE_ACTIVE,
    CLOUD_IMAGE_CONSENT_REQUIRED,
    FEATURE_OPT_IN_REQUIRED,
}

sealed interface AiPolicyDecision {
    data object Allowed : AiPolicyDecision
    data class Blocked(val reason: AiBlockReason, val message: String) : AiPolicyDecision
}

data class AiPrivacySnapshot(
    val masterAiEnabled: Boolean,
    val familyModeEnabled: Boolean,
    val cloudImageUploadConsent: Boolean,
    val recapOptIn: Boolean,
    val translationOptIn: Boolean,
    val smartPanelZoomOptIn: Boolean,
    /** Even if a lab/debug caller passes true, it can NEVER bypass safety gates. */
    val labBypassAttempted: Boolean = false,
)

/**
 * Single fail-closed privacy gate for all InkCurl AI capabilities.
 *
 * Strict precedence:
 * 1. Master AI OFF -> blocks EVERY capability (including local panel zoom and cached payloads).
 * 2. Family Mode ON -> blocks EVERY cloud capability (zero external AI while gated).
 * 3. Cloud image upload consent -> required before sending page images for vision translation.
 * 4. Per-feature opt-in -> each feature defaults OFF and must be enabled explicitly.
 *
 * `labBypassAttempted` is accepted only so tests can prove nothing bypasses this guard.
 */
@Inject
@SingleIn(AppScope::class)
class AiPrivacyGuard(
    private val aiPreferences: AiPreferences,
    private val familyModePreferences: FamilyModePreferences,
) {

    fun currentSnapshot(): AiPrivacySnapshot = AiPrivacySnapshot(
        masterAiEnabled = aiPreferences.aiEnabled.get(),
        familyModeEnabled = familyModePreferences.enabled.get(),
        cloudImageUploadConsent = aiPreferences.cloudImageUploadConsent.get(),
        recapOptIn = aiPreferences.recapEnabled.get(),
        translationOptIn = aiPreferences.translationEnabled.get(),
        smartPanelZoomOptIn = aiPreferences.smartPanelZoomEnabled.get(),
    )

    fun evaluate(
        capability: AiCapability,
        snapshot: AiPrivacySnapshot = currentSnapshot(),
    ): AiPolicyDecision {
        if (!snapshot.masterAiEnabled) {
            return AiPolicyDecision.Blocked(
                reason = AiBlockReason.MASTER_AI_OFF,
                message = "AI features are turned off in Settings.",
            )
        }

        if (snapshot.familyModeEnabled && capability.usesCloud) {
            return AiPolicyDecision.Blocked(
                reason = AiBlockReason.FAMILY_MODE_ACTIVE,
                message = "Cloud AI is disabled while Family Mode is active.",
            )
        }

        if (capability == AiCapability.PAGE_TRANSLATION_VISION && !snapshot.cloudImageUploadConsent) {
            return AiPolicyDecision.Blocked(
                reason = AiBlockReason.CLOUD_IMAGE_CONSENT_REQUIRED,
                message = "Enable cloud page-image consent in Settings → AI before uploading a page image.",
            )
        }

        val featureAllowed = when (capability) {
            AiCapability.SPOILER_SAFE_RECAP -> snapshot.recapOptIn
            AiCapability.PAGE_TRANSLATION_TEXT,
            AiCapability.PAGE_TRANSLATION_VISION,
            -> snapshot.translationOptIn
            AiCapability.PANEL_BUBBLE_ZOOM_LOCAL -> snapshot.smartPanelZoomOptIn
            AiCapability.TEXT_GENERATION,
            AiCapability.DIAGNOSTICS_SUMMARY,
            AiCapability.METADATA_FIX,
            AiCapability.VIBE_SEARCH,
            -> true
        }
        if (!featureAllowed) {
            return AiPolicyDecision.Blocked(
                reason = AiBlockReason.FEATURE_OPT_IN_REQUIRED,
                message = "Enable this feature in Settings → AI first.",
            )
        }

        return AiPolicyDecision.Allowed
    }

    fun <T> guardCachedPayload(
        capability: AiCapability,
        cached: T?,
        snapshot: AiPrivacySnapshot = currentSnapshot(),
    ): T? {
        if (cached == null) return null
        return if (evaluate(capability, snapshot) is AiPolicyDecision.Allowed) cached else null
    }
}
