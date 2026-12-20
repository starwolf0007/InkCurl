package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Preferences for the optional, bring-your-own-key cloud AI features.
 *
 * AI is OFF by default ([aiEnabled] defaults to false) and additionally
 * requires the user's own Gemini API key. The key is stored only in the
 * app's [PreferenceStore] on this device; it is never logged and is only
 * ever sent to Google's Gemini API, after per-request user consent.
 *
 * Family Mode hook: when a family/kid profile is active, AI must be treated
 * as unavailable regardless of these values. [CloudGeminiEngine.isAvailable]
 * is the single gate future Family Mode work should extend.
 */
@Inject
@SingleIn(AppScope::class)
class AiPreferences(
    private val preferenceStore: PreferenceStore,
) {

    val aiEnabled: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_enabled", false)

    val geminiApiKey: Preference<String> = preferenceStore.getString(GEMINI_API_KEY).also { current ->
        val legacy = preferenceStore.getString(LEGACY_GEMINI_API_KEY)
        if (legacy.isSet()) {
            if (!current.isSet()) {
                current.set(legacy.get())
            }
            legacy.delete()
        }
    }

    val geminiModel: Preference<String> = preferenceStore.getString("pref_gemini_model", "auto")

    companion object {
        private const val LEGACY_GEMINI_API_KEY = "pref_gemini_api_key"

        // This key stays on the device even when sensitive settings are included in backups.
        private val GEMINI_API_KEY = Preference.appStateKey(LEGACY_GEMINI_API_KEY)

        fun isGeminiApiKey(key: String): Boolean = key == GEMINI_API_KEY || key == LEGACY_GEMINI_API_KEY
    }
}
