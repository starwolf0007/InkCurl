package tachiyomi.domain.ai

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.family.FamilyModePreferences

class AiPrivacyGuardTest {

    private fun guard(
        masterAi: Boolean = false,
        familyMode: Boolean = false,
        imageConsent: Boolean = false,
        recap: Boolean = false,
        translation: Boolean = false,
        zoom: Boolean = false,
    ): AiPrivacyGuard {
        fun <T> pref(value: T): Preference<T> = mockk { every { get() } returns value }
        val aiPrefs = mockk<AiPreferences> {
            every { aiEnabled } returns pref(masterAi)
            every { cloudImageUploadConsent } returns pref(imageConsent)
            every { recapEnabled } returns pref(recap)
            every { translationEnabled } returns pref(translation)
            every { smartPanelZoomEnabled } returns pref(zoom)
        }
        val familyPrefs = mockk<FamilyModePreferences> {
            every { enabled } returns pref(familyMode)
        }
        return AiPrivacyGuard(aiPrefs, familyPrefs)
    }

    @Test
    fun `master AI off blocks every capability including local zoom and cached payloads`() {
        val g = guard(masterAi = false, recap = true, translation = true, zoom = true, imageConsent = true)
        AiCapability.entries.forEach { capability ->
            val decision = g.evaluate(capability)
            decision.shouldBeInstanceOf<AiPolicyDecision.Blocked>()
            decision.reason shouldBe AiBlockReason.MASTER_AI_OFF
        }
        g.guardCachedPayload(AiCapability.PAGE_TRANSLATION_TEXT, "cached") shouldBe null
        g.guardCachedPayload(AiCapability.PANEL_BUBBLE_ZOOM_LOCAL, "cached") shouldBe null
    }

    @Test
    fun `family mode blocks every cloud capability even with lab bypass attempted`() {
        val g =
            guard(
                masterAi = true,
                familyMode = true,
                imageConsent = true,
                recap = true,
                translation = true,
                zoom = true,
            )
        val snapshot = g.currentSnapshot().copy(labBypassAttempted = true)
        AiCapability.entries.filter { it.usesCloud }.forEach { capability ->
            val decision = g.evaluate(capability, snapshot)
            decision.shouldBeInstanceOf<AiPolicyDecision.Blocked>()
            decision.reason shouldBe AiBlockReason.FAMILY_MODE_ACTIVE
        }
        // Local-only zoom stays allowed when master AI and its own opt-in are enabled.
        g.evaluate(AiCapability.PANEL_BUBBLE_ZOOM_LOCAL, snapshot) shouldBe AiPolicyDecision.Allowed
        g.guardCachedPayload(AiCapability.PAGE_TRANSLATION_TEXT, "stale", snapshot) shouldBe null
    }

    @Test
    fun `vision translation requires explicit cloud image upload consent`() {
        val g = guard(masterAi = true, familyMode = false, imageConsent = false, translation = true)
        val decision = g.evaluate(AiCapability.PAGE_TRANSLATION_VISION)
        decision.shouldBeInstanceOf<AiPolicyDecision.Blocked>()
        decision.reason shouldBe AiBlockReason.CLOUD_IMAGE_CONSENT_REQUIRED

        g.evaluate(AiCapability.PAGE_TRANSLATION_TEXT) shouldBe AiPolicyDecision.Allowed

        val withConsent = g.currentSnapshot().copy(cloudImageUploadConsent = true)
        g.evaluate(AiCapability.PAGE_TRANSLATION_VISION, withConsent) shouldBe AiPolicyDecision.Allowed
    }

    @Test
    fun `per-feature opt-ins default off and block independently`() {
        val g = guard(masterAi = true, recap = false, translation = false, zoom = false)
        listOf(
            AiCapability.SPOILER_SAFE_RECAP,
            AiCapability.PAGE_TRANSLATION_TEXT,
            AiCapability.PANEL_BUBBLE_ZOOM_LOCAL,
        ).forEach { capability ->
            val decision = g.evaluate(capability)
            decision.shouldBeInstanceOf<AiPolicyDecision.Blocked>()
            decision.reason shouldBe AiBlockReason.FEATURE_OPT_IN_REQUIRED
        }
        g.evaluate(AiCapability.METADATA_FIX) shouldBe AiPolicyDecision.Allowed
        g.evaluate(AiCapability.DIAGNOSTICS_SUMMARY) shouldBe AiPolicyDecision.Allowed
        g.evaluate(AiCapability.VIBE_SEARCH) shouldBe AiPolicyDecision.Allowed
    }

    @Test
    fun `guardCachedPayload returns cached payload only when allowed`() {
        val g = guard(masterAi = true, translation = true)
        g.guardCachedPayload(AiCapability.PAGE_TRANSLATION_TEXT, "ok") shouldBe "ok"
        g.guardCachedPayload<String>(AiCapability.PAGE_TRANSLATION_TEXT, null) shouldBe null
    }
}
