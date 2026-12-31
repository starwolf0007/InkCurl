package eu.kanade.presentation.reader.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.RemoteAiConsent
import eu.kanade.tachiyomi.ui.reader.ai.PageTextBoxProvider
import eu.kanade.tachiyomi.ui.reader.ai.SafeReaderPageDecoder
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.system.activeNetworkState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.Delete
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiPreferences
import tachiyomi.domain.ai.translation.MangaPageTranslator
import tachiyomi.domain.ai.translation.NetworkAllowance
import tachiyomi.domain.ai.translation.PageTranslationResult
import tachiyomi.domain.ai.translation.TranslationGlossaryStore
import tachiyomi.domain.ai.translation.TranslationNetworkPolicy
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.security.MessageDigest

private val TARGET_LANGUAGES = listOf(
    "English",
    "Spanish",
    "French",
    "German",
    "Portuguese",
    "Japanese",
    "Korean",
    "Chinese (Simplified)",
)

/**
 * On-demand manga page translation sheet: zero background prefetch, Wi-Fi /
 * metered cellular confirmation gate, explicit cloud image-upload consent
 * notice when local OCR is unavailable, atomic disk cache, and inline
 * per-series glossary editor. Zero hardcoded hex, zero Modifier.blur().
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PageTranslationSheet(
    mangaId: Long,
    page: ReaderPage,
    aiPreferences: AiPreferences,
    translator: MangaPageTranslator,
    glossaryStore: TranslationGlossaryStore,
    textBoxProvider: PageTextBoxProvider,
    consent: RemoteAiConsent,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var targetLanguage by remember { mutableStateOf(aiPreferences.translationTargetLanguage.get()) }
    var showOriginal by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var result by remember(page, targetLanguage) { mutableStateOf<PageTranslationResult?>(null) }
    var errorMessage by remember(page, targetLanguage) { mutableStateOf<String?>(null) }
    var showCellularConfirm by remember { mutableStateOf(false) }
    var showGlossaryEditor by remember { mutableStateOf(false) }
    var glossaryEntries by remember(mangaId) { mutableStateOf(glossaryStore.getGlossary(mangaId)) }
    var newSourceTerm by remember { mutableStateOf("") }
    var newTargetTerm by remember { mutableStateOf("") }

    val consentDeclinedMsg = stringResource(MR.strings.ai_consent_declined)
    val offlineMsg = stringResource(MR.strings.ai_translate_offline)
    val visionConsentMsg = stringResource(MR.strings.ai_translate_vision_consent_body)
    val noProviderMsg = stringResource(MR.strings.ai_translate_no_provider)
    val errorFallbackMsg = stringResource(MR.strings.ai_translate_error)

    val pageHash = remember(mangaId, page.index, page.imageUrl, page.url) {
        val seed = "$mangaId|${page.chapter.chapter.id}|${page.index}|${page.imageUrl.orEmpty()}|${page.url}"
        MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun runTranslate(cellularConfirmed: Boolean, forceRefresh: Boolean) {
        val network = context.activeNetworkState()
        val allowance = TranslationNetworkPolicy.evaluate(
            wifiOnlyPref = aiPreferences.translationWifiOnly.get(),
            isConnected = network.isOnline || network.isConnected,
            isMetered = !network.isWifi,
            cellularConfirmedThisAction = cellularConfirmed,
        )
        if (allowance == NetworkAllowance.OFFLINE) {
            errorMessage = offlineMsg
            return
        }
        if (allowance == NetworkAllowance.NEEDS_CELLULAR_CONFIRMATION) {
            showCellularConfirm = true
            return
        }

        scope.launch {
            isLoading = true
            errorMessage = null
            try {
                val translation = SafeReaderPageDecoder.decodeBitmapUse(page) { bitmap ->
                    val ocrTexts = if (textBoxProvider.isOnDeviceOcrAvailable) {
                        textBoxProvider.detectTextBoxes(bitmap)
                            .mapNotNull { it.extractedText.trim().takeIf(String::isNotEmpty) }
                    } else {
                        emptyList()
                    }
                    val base64Jpeg = if (ocrTexts.isEmpty()) {
                        if (!aiPreferences.cloudImageUploadConsent.get()) {
                            throw IllegalStateException(visionConsentMsg)
                        }
                        SafeReaderPageDecoder.encodeBoundedJpegBase64(bitmap)
                    } else {
                        null
                    }
                    translator.translatePage(
                        mangaId = mangaId,
                        pageHash = pageHash,
                        targetLanguage = targetLanguage,
                        extractedTexts = ocrTexts,
                        pageImageBase64Jpeg = base64Jpeg,
                        forceRefresh = forceRefresh,
                        authorize = { destination, prompt ->
                            consent.authorize(destination, prompt, MR.strings.ai_translate_consent_title)
                        },
                    )
                }
                result = translation.getOrElse { err ->
                    when {
                        err is AiConsentDeclined -> {
                            errorMessage = consentDeclinedMsg
                            null
                        }
                        err.message?.contains("No AI provider", ignoreCase = true) == true -> {
                            errorMessage = noProviderMsg
                            null
                        }
                        else -> {
                            errorMessage = err.message ?: errorFallbackMsg
                            null
                        }
                    }
                }
            } catch (_: AiConsentDeclined) {
                errorMessage = consentDeclinedMsg
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                errorMessage = e.message ?: errorFallbackMsg
            } finally {
                isLoading = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(MR.strings.ai_translate_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                result?.let { current ->
                    val label = if (current.fromCache) {
                        stringResource(MR.strings.ai_translate_cached)
                    } else {
                        current.modelId
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TARGET_LANGUAGES.forEach { language ->
                    FilterChip(
                        selected = targetLanguage == language,
                        onClick = {
                            targetLanguage = language
                            aiPreferences.translationTargetLanguage.set(language)
                        },
                        label = { Text(language, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }

            if (!textBoxProvider.isOnDeviceOcrAvailable && !aiPreferences.cloudImageUploadConsent.get()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.ai_translate_vision_consent_required),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = stringResource(MR.strings.ai_translate_vision_consent_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 280.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        isLoading -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(MR.strings.ai_translate_loading),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        !errorMessage.isNullOrBlank() -> Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        result == null -> Text(
                            text = stringResource(MR.strings.ai_translate_empty_result),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> {
                            result!!.bubbles.forEachIndexed { idx, bubble ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (showOriginal && bubble.originalText.isNotBlank()) {
                                        Text(
                                            text = bubble.originalText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = bubble.translatedText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (!bubble.note.isNullOrBlank()) {
                                        Text(
                                            text = bubble.note!!,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(MR.strings.ai_translate_show_original),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(checked = showOriginal, onCheckedChange = { showOriginal = it })
                }
                TextButton(onClick = { showGlossaryEditor = !showGlossaryEditor }) {
                    Text(stringResource(MR.strings.ai_translate_glossary_title))
                }
            }

            if (showGlossaryEditor) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (glossaryEntries.isEmpty()) {
                            Text(
                                text = stringResource(MR.strings.ai_translate_glossary_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            glossaryEntries.forEach { (source, target) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "$source → $target",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        onClick = {
                                            glossaryStore.removeEntry(mangaId, source)
                                            glossaryEntries = glossaryStore.getGlossary(mangaId)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.Delete,
                                            contentDescription = stringResource(MR.strings.action_delete),
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newSourceTerm,
                                onValueChange = { newSourceTerm = it },
                                label = { Text(stringResource(MR.strings.ai_translate_glossary_source_hint)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = newTargetTerm,
                                onValueChange = { newTargetTerm = it },
                                label = { Text(stringResource(MR.strings.ai_translate_glossary_target_hint)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    glossaryStore.upsertEntry(mangaId, newSourceTerm, newTargetTerm)
                                    glossaryEntries = glossaryStore.getGlossary(mangaId)
                                    newSourceTerm = ""
                                    newTargetTerm = ""
                                },
                                enabled = newSourceTerm.isNotBlank() && newTargetTerm.isNotBlank(),
                            ) {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.Add,
                                    contentDescription = stringResource(MR.strings.ai_translate_glossary_add),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { runTranslate(cellularConfirmed = false, forceRefresh = true) },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.ai_translate_retranslate))
                }
                Button(
                    onClick = { runTranslate(cellularConfirmed = false, forceRefresh = false) },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.ai_translate_action))
                }
            }
        }
    }

    if (showCellularConfirm) {
        AlertDialog(
            onDismissRequest = { showCellularConfirm = false },
            title = { Text(stringResource(MR.strings.ai_translate_cellular_title)) },
            text = { Text(stringResource(MR.strings.ai_translate_cellular_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showCellularConfirm = false
                        runTranslate(cellularConfirmed = true, forceRefresh = false)
                    },
                ) {
                    Text(stringResource(MR.strings.ai_translate_cellular_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCellularConfirm = false }) {
                    Text(stringResource(MR.strings.action_cancel))
                }
            },
        )
    }
}
