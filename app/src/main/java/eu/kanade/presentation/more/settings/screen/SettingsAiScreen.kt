package eu.kanade.presentation.more.settings.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.RemoteAiConsent
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.widget.AiConnectionStatusCard
import eu.kanade.presentation.more.settings.widget.geminiModelPreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.ai.AiBudgetTracker
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiCredentialVault
import tachiyomi.domain.ai.AiPreferences
import tachiyomi.domain.ai.AiProviderHub
import tachiyomi.domain.ai.AiProviderId
import tachiyomi.domain.ai.AiProviderStatus
import tachiyomi.domain.ai.AiSetupHelper
import tachiyomi.domain.ai.AiTestState
import tachiyomi.domain.ai.GEMINI_TEST_PROMPT
import tachiyomi.domain.ai.GeminiApi
import tachiyomi.domain.ai.forAiContext
import tachiyomi.domain.ai.sendApprovedAiCall
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

private val TRANSLATION_LANGUAGE_ENTRIES = linkedMapOf(
    "English" to "English",
    "Spanish" to "Spanish",
    "French" to "French",
    "German" to "German",
    "Portuguese" to "Portuguese",
    "Japanese" to "Japanese",
    "Korean" to "Korean",
    "Chinese (Simplified)" to "Chinese (Simplified)",
)

private val RPM_LIMIT_ENTRIES = linkedMapOf(
    5 to "5 req / min",
    10 to "10 req / min",
    15 to "15 req / min",
    30 to "30 req / min",
    60 to "60 req / min",
)

private val SPEND_CAP_ENTRIES = linkedMapOf(
    200 to "\$2 / month",
    500 to "\$5 / month",
    1000 to "\$10 / month",
    2500 to "\$25 / month",
)

object SettingsAiScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.pref_category_ai

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val aiPreferences = remember { context.appGraph.aiPreferences }
        val vault = remember { context.appGraph.aiCredentialVault }
        val hub = remember { context.appGraph.aiProviderHub }
        val budgetTracker = remember { context.appGraph.aiBudgetTracker }
        val networkHelper = remember { context.appGraph.networkHelper }
        val consent = remember { context.appGraph.remoteAiConsent }
        val familyModeGate = remember { context.appGraph.familyModeGate }
        val translationCache = remember { context.appGraph.translationDiskCache }

        val familySnapshot by familyModeGate.snapshot.collectAsState()
        val familyModeOn = familySnapshot.config.enabled

        return listOf(
            getMasterPrivacyGroup(aiPreferences, hub, familyModeOn),
            getProviderVaultGroup(
                aiPreferences = aiPreferences,
                vault = vault,
                hub = hub,
                budgetTracker = budgetTracker,
                networkHelper = networkHelper,
                consent = consent,
                familyModeOn = familyModeOn,
            ),
            getFeaturesGroup(aiPreferences, familyModeOn),
            getBudgetAndCacheGroup(aiPreferences, hub, budgetTracker, translationCache),
        )
    }

    @Composable
    private fun getMasterPrivacyGroup(
        aiPreferences: AiPreferences,
        hub: AiProviderHub,
        familyModeOn: Boolean,
    ): Preference.PreferenceGroup {
        val aiEnabled by aiPreferences.aiEnabled.collectAsState()
        val items = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        items += Preference.PreferenceItem.SwitchPreference(
            preference = aiPreferences.aiEnabled,
            title = stringResource(MR.strings.pref_ai_enable),
            subtitle = stringResource(MR.strings.pref_ai_enable_summary),
            onValueChanged = { enabled ->
                if (!enabled) hub.clearCache()
                true
            },
        )
        if (familyModeOn) {
            items += Preference.PreferenceItem.InfoPreference(
                stringResource(MR.strings.ai_family_mode_locked),
            )
        }
        items += Preference.PreferenceItem.SwitchPreference(
            preference = aiPreferences.cloudImageUploadConsent,
            title = stringResource(MR.strings.ai_cloud_image_consent),
            subtitle = stringResource(MR.strings.ai_cloud_image_consent_summary),
            enabled = aiEnabled && !familyModeOn,
        )
        items += Preference.PreferenceItem.SwitchPreference(
            preference = aiPreferences.translationWifiOnly,
            title = stringResource(MR.strings.ai_translation_wifi_only),
            subtitle = stringResource(MR.strings.ai_translation_wifi_only_summary),
            enabled = aiEnabled,
        )
        items += Preference.PreferenceItem.InfoPreference(
            stringResource(MR.strings.pref_ai_privacy_summary),
        )
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.ai_master_group),
            preferenceItems = items,
        )
    }

    @Composable
    private fun getProviderVaultGroup(
        aiPreferences: AiPreferences,
        vault: AiCredentialVault,
        hub: AiProviderHub,
        budgetTracker: AiBudgetTracker,
        networkHelper: NetworkHelper,
        consent: RemoteAiConsent,
        familyModeOn: Boolean,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val aiEnabled by aiPreferences.aiEnabled.collectAsState()
        val activeProviderPref by aiPreferences.activeProvider.collectAsState()
        val customBaseUrl by aiPreferences.customAiBaseUrl.collectAsState()
        val rpmLimit by aiPreferences.rpmLimit.collectAsState()
        val spendCapCents by aiPreferences.monthlySpendCapCents.collectAsState()
        val spentMicroCents by aiPreferences.monthlySpentMicroCents.collectAsState()

        var vaultVersion by remember { mutableIntStateOf(0) }
        var editingKeyProvider by remember { mutableStateOf<AiProviderId?>(null) }
        var isTesting by remember { mutableStateOf(false) }
        var testState by remember { mutableStateOf(AiTestState.UNTESTED) }
        var testDetail by remember { mutableStateOf<String?>(null) }

        val targetProvider = remember(activeProviderPref, vaultVersion, customBaseUrl) {
            AiProviderId.fromId(activeProviderPref)
                ?: hub.resolveActiveProvider()?.first
                ?: AiProviderId.GEMINI
        }
        val providerKey = remember(targetProvider, vaultVersion) { vault.getApiKey(targetProvider) }
        val activeModel = aiPreferences.modelPreferenceFor(targetProvider).collectAsState().value
        val providerEntries = remember {
            linkedMapOf("auto" to context.stringResource(MR.strings.ai_provider_auto)).apply {
                AiProviderId.entries.forEach { put(it.id, it.displayName) }
            }
        }
        val status = remember(targetProvider, providerKey, customBaseUrl, activeModel, testState, testDetail) {
            AiProviderStatus(
                provider = targetProvider,
                credentialState = AiSetupHelper.credentialStateFor(targetProvider, providerKey, customBaseUrl),
                maskedKey = AiSetupHelper.maskApiKey(providerKey),
                activeModel = activeModel,
                testState = testState,
                detail = testDetail,
            )
        }
        val lastMode = remember(vaultVersion, testState, spentMicroCents) {
            hub.ledger.latestEntry()?.executionMode
        }
        val currentSpendCents = remember(spentMicroCents) {
            budgetTracker.currentMonthlySpendCents()
        }

        val items = mutableListOf<Preference.PreferenceItem<out Any, out Any>>()
        items += Preference.PreferenceItem.CustomPreference(title = targetProvider.displayName) {
            AiConnectionStatusCard(
                status = status,
                lastExecutionMode = lastMode,
                monthlySpendCents = currentSpendCents,
                monthlySpendCapCents = spendCapCents,
                rpmLimit = rpmLimit,
            )
        }

        items += Preference.PreferenceItem.ListPreference(
            preference = aiPreferences.activeProvider,
            entries = providerEntries,
            title = stringResource(MR.strings.ai_provider_active),
            enabled = aiEnabled && !familyModeOn,
            onValueChanged = {
                testState = AiTestState.UNTESTED
                testDetail = null
                true
            },
        )

        items += Preference.PreferenceItem.TextPreference(
            title = stringResource(MR.strings.ai_provider_key_title, targetProvider.displayName),
            subtitle = if (providerKey.isNotBlank()) {
                stringResource(MR.strings.ai_provider_key_summary_configured, AiSetupHelper.maskApiKey(providerKey))
            } else {
                stringResource(MR.strings.ai_provider_key_summary_missing)
            },
            enabled = aiEnabled,
            onClick = { editingKeyProvider = targetProvider },
        )

        if (targetProvider == AiProviderId.CUSTOM) {
            items += Preference.PreferenceItem.EditTextPreference(
                preference = aiPreferences.customAiBaseUrl,
                title = stringResource(MR.strings.ai_provider_custom_base_url),
                subtitle = stringResource(MR.strings.ai_provider_custom_base_url_summary),
                enabled = aiEnabled && !familyModeOn,
                onValueChanged = { value ->
                    val ok = value.isBlank() || AiSetupHelper.validateBaseUrl(value).isSuccess
                    if (!ok) context.toast(MR.strings.ai_provider_custom_base_url_invalid)
                    ok
                },
            )
        }

        if (targetProvider == AiProviderId.GEMINI) {
            items += geminiModelPreferences(
                modelPreference = aiPreferences.geminiModel,
                apiKey = providerKey,
                autoLoad = aiEnabled && !familyModeOn && providerKey.isNotBlank(),
                enabled = aiEnabled && !familyModeOn,
                loadModels = { key, refresh ->
                    withContext(Dispatchers.IO) {
                        GeminiApi(networkHelper.client.forAiContext()).listTextModels(key, refresh)
                    }
                },
            )
        } else {
            items += Preference.PreferenceItem.EditTextPreference(
                preference = aiPreferences.modelPreferenceFor(targetProvider),
                title = stringResource(MR.strings.ai_provider_model),
                subtitle = stringResource(MR.strings.ai_provider_model_summary),
                enabled = aiEnabled && !familyModeOn,
            )
        }

        items += Preference.PreferenceItem.TextPreference(
            title = stringResource(MR.strings.connection_test),
            subtitle = stringResource(MR.strings.connection_test_summary),
            enabled = aiEnabled && !familyModeOn && !isTesting,
            onClick = {
                val key = vault.getApiKey(targetProvider)
                if (key.isBlank()) {
                    testState = AiTestState.FAILED
                    testDetail = context.stringResource(MR.strings.gemini_catalog_key_needed)
                    context.toast(MR.strings.gemini_catalog_key_needed)
                } else if (targetProvider == AiProviderId.CUSTOM &&
                    AiSetupHelper.validateBaseUrl(aiPreferences.customAiBaseUrl.get()).isFailure
                ) {
                    testState = AiTestState.FAILED
                    testDetail = context.stringResource(MR.strings.ai_provider_custom_base_url_invalid)
                } else if (!isTesting) {
                    isTesting = true
                    testState = AiTestState.TESTING
                    testDetail = null
                    scope.launch {
                        try {
                            val start = System.currentTimeMillis()
                            val destination = hub.destinationFor(targetProvider)
                            val answeredModel = sendApprovedAiCall(
                                destination = destination,
                                prompt = GEMINI_TEST_PROMPT,
                                authorize = { dest, prompt ->
                                    consent.authorizeSimple(dest, prompt, MR.strings.ai_consent_title)
                                },
                                send = {
                                    hub.testProvider(targetProvider).getOrThrow().modelId
                                },
                            )
                            val latency = System.currentTimeMillis() - start
                            testState = AiTestState.CONNECTED
                            testDetail = context.stringResource(
                                MR.strings.ai_connection_success_detail,
                                answeredModel,
                                latency,
                            )
                        } catch (_: AiConsentDeclined) {
                            testState = AiTestState.UNTESTED
                            testDetail = context.stringResource(MR.strings.ai_consent_declined)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            testState = AiTestState.FAILED
                            testDetail = AiSetupHelper.redactSecret(
                                message = e.message ?: "Request failed",
                                secrets = vault.allConfiguredSecrets(),
                                maxLength = 300,
                            )
                        } finally {
                            isTesting = false
                        }
                    }
                }
            },
        )

        val dialogProvider = editingKeyProvider
        if (dialogProvider != null) {
            ApiKeyVaultDialog(
                provider = dialogProvider,
                hasExistingKey = vault.hasApiKey(dialogProvider),
                onSave = { raw ->
                    vault.setApiKey(dialogProvider, raw)
                    vaultVersion++
                    testState = AiTestState.UNTESTED
                    testDetail = null
                    editingKeyProvider = null
                },
                onClear = {
                    vault.clearApiKey(dialogProvider)
                    vaultVersion++
                    testState = AiTestState.UNTESTED
                    testDetail = null
                    editingKeyProvider = null
                },
                onDismiss = { editingKeyProvider = null },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.ai_provider_vault_group),
            preferenceItems = items,
        )
    }

    @Composable
    private fun getFeaturesGroup(
        aiPreferences: AiPreferences,
        familyModeOn: Boolean,
    ): Preference.PreferenceGroup {
        val aiEnabled by aiPreferences.aiEnabled.collectAsState()
        val translationEnabled by aiPreferences.translationEnabled.collectAsState()
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.ai_features_group),
            preferenceItems = listOf(
                Preference.PreferenceItem.SwitchPreference(
                    preference = aiPreferences.recapEnabled,
                    title = stringResource(MR.strings.pref_ai_recap_enable),
                    subtitle = stringResource(MR.strings.pref_ai_recap_enable_summary),
                    enabled = aiEnabled && !familyModeOn,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = aiPreferences.smartPanelZoomEnabled,
                    title = stringResource(MR.strings.pref_ai_smart_panel_zoom_enable),
                    subtitle = stringResource(MR.strings.pref_ai_smart_panel_zoom_enable_summary),
                    enabled = aiEnabled,
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = aiPreferences.translationEnabled,
                    title = stringResource(MR.strings.pref_ai_translation_enable),
                    subtitle = stringResource(MR.strings.pref_ai_translation_enable_summary),
                    enabled = aiEnabled && !familyModeOn,
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = aiPreferences.translationTargetLanguage,
                    entries = TRANSLATION_LANGUAGE_ENTRIES,
                    title = stringResource(MR.strings.pref_ai_translation_language),
                    enabled = aiEnabled && !familyModeOn && translationEnabled,
                ),
            ),
        )
    }

    @Composable
    private fun getBudgetAndCacheGroup(
        aiPreferences: AiPreferences,
        hub: AiProviderHub,
        budgetTracker: AiBudgetTracker,
        translationCache: tachiyomi.domain.ai.translation.TranslationDiskCache,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val aiEnabled by aiPreferences.aiEnabled.collectAsState()
        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.ai_budget_group),
            preferenceItems = listOf(
                Preference.PreferenceItem.ListPreference(
                    preference = aiPreferences.rpmLimit,
                    entries = RPM_LIMIT_ENTRIES,
                    title = stringResource(MR.strings.pref_ai_rpm_limit),
                    enabled = aiEnabled,
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = aiPreferences.monthlySpendCapCents,
                    entries = SPEND_CAP_ENTRIES,
                    title = stringResource(MR.strings.pref_ai_monthly_spend_cap),
                    enabled = aiEnabled,
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.ai_budget_reset_spend),
                    onClick = {
                        budgetTracker.resetMonthlySpend()
                        context.toast(MR.strings.ai_budget_reset_spend_done)
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.ai_cache_clear),
                    subtitle = stringResource(MR.strings.ai_cache_clear_summary),
                    onClick = {
                        hub.clearCache()
                        translationCache.clear()
                        context.toast(MR.strings.ai_cache_cleared)
                    },
                ),
            ),
        )
    }
}

@Composable
private fun ApiKeyVaultDialog(
    provider: AiProviderId,
    hasExistingKey: Boolean,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember(provider) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.ai_provider_key_title, provider.displayName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(MR.strings.ai_provider_key_hint)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(input) },
                enabled = input.isNotBlank(),
            ) {
                Text(stringResource(MR.strings.ai_provider_key_save))
            }
        },
        dismissButton = {
            if (hasExistingKey) {
                TextButton(onClick = onClear) {
                    Text(stringResource(MR.strings.ai_provider_key_clear))
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            }
        },
    )
}
