package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Preferences for the optional, bring-your-own-key AI suite.
 *
 * Every AI capability defaults OFF ([aiEnabled], [recapEnabled],
 * [translationEnabled], [smartPanelZoomEnabled]). API keys are stored in the
 * Android Keystore-backed [AiCredentialVault], never in plaintext default
 * preferences; [geminiApiKey] is retained strictly for one-time migration and
 * cleared after transfer. Device-local consent flags and budget counters use
 * [Preference.appStateKey] so backups and Drive sync never carry them.
 */
@Inject
@SingleIn(AppScope::class)
class AiPreferences(
    private val preferenceStore: PreferenceStore,
) {

    val aiEnabled: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_enabled", false)

    @Deprecated("Migrated automatically into AiCredentialVault; do not read or write directly.")
    val geminiApiKey: Preference<String> = preferenceStore.getString("pref_gemini_api_key", "")

    val activeProvider: Preference<String> = preferenceStore.getString("pref_ai_active_provider", "auto")

    val geminiModel: Preference<String> = preferenceStore.getString("pref_gemini_model", "auto")

    val openRouterModel: Preference<String> = preferenceStore.getString("pref_ai_openrouter_model", "auto")

    val openAiModel: Preference<String> = preferenceStore.getString("pref_ai_openai_model", "auto")

    val deepSeekModel: Preference<String> = preferenceStore.getString("pref_ai_deepseek_model", "auto")

    val groqModel: Preference<String> = preferenceStore.getString("pref_ai_groq_model", "auto")

    val customAiModel: Preference<String> = preferenceStore.getString("pref_ai_custom_model", "auto")

    val customAiBaseUrl: Preference<String> = preferenceStore.getString("pref_ai_custom_base_url", "")

    // Per-feature opt-ins (ALL default OFF)
    val recapEnabled: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_recap_enabled", false)

    val translationEnabled: Preference<Boolean> = preferenceStore.getBoolean("pref_ai_translation_enabled", false)

    val smartPanelZoomEnabled: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_ai_smart_panel_zoom_enabled",
        false,
    )

    val translationTargetLanguage: Preference<String> = preferenceStore.getString(
        "pref_ai_translation_target_lang",
        "English",
    )

    // Device-local app-state preferences (excluded from backups and Drive sync)
    val cloudImageUploadConsent: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("ai_cloud_image_upload_consent"),
        false,
    )

    val translationWifiOnly: Preference<Boolean> = preferenceStore.getBoolean(
        Preference.appStateKey("ai_translation_wifi_only"),
        true,
    )

    val rpmLimit: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("ai_rpm_limit"),
        DEFAULT_RPM_LIMIT,
    )

    val monthlySpendCapCents: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("ai_monthly_spend_cap_cents"),
        DEFAULT_MONTHLY_SPEND_CAP_CENTS,
    )

    val spendMonthKey: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("ai_spend_month_key"),
        "",
    )

    val monthlySpentMicroCents: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("ai_monthly_spent_micro_cents"),
        0L,
    )

    fun modelPreferenceFor(provider: AiProviderId): Preference<String> = when (provider) {
        AiProviderId.GEMINI -> geminiModel
        AiProviderId.OPENROUTER -> openRouterModel
        AiProviderId.OPENAI -> openAiModel
        AiProviderId.DEEPSEEK -> deepSeekModel
        AiProviderId.GROQ -> groqModel
        AiProviderId.CUSTOM -> customAiModel
    }

    fun effectiveModelFor(provider: AiProviderId): String {
        val raw = modelPreferenceFor(provider).get().trim()
        return if (raw.isBlank() || raw.equals("auto", ignoreCase = true)) {
            provider.defaultModel
        } else {
            raw
        }
    }

    companion object {
        const val DEFAULT_RPM_LIMIT = 15
        const val DEFAULT_MONTHLY_SPEND_CAP_CENTS = 1000
    }
}
