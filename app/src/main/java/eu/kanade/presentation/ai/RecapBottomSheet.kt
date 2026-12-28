package eu.kanade.presentation.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.RemoteAiConsent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tachiyomi.domain.ai.AiConsentDeclined
import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.ai.recap.RecapLength
import tachiyomi.domain.ai.recap.RecapMode
import tachiyomi.domain.ai.recap.RecapRequest
import tachiyomi.domain.ai.recap.RecapResult
import tachiyomi.domain.ai.recap.SpoilerSafeRecapService
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Spoiler-safe recap bottom sheet shared by Series Details and the Reader.
 * Renders an immediate offline deterministic summary capped at the reader's
 * highest read chapter; cloud generation runs strictly on explicit tap behind
 * [RemoteAiConsent]. Zero hardcoded colors, zero Modifier.blur().
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecapBottomSheet(
    manga: Manga,
    chapters: List<Chapter>,
    recapService: SpoilerSafeRecapService,
    consent: RemoteAiConsent,
    isIncognito: Boolean,
    cloudRecapAvailable: Boolean,
    onDismissRequest: () -> Unit,
    currentChapter: Chapter? = null,
    currentPage: Int? = null,
    initialMode: RecapMode = RecapMode.PREVIOUSLY_ON,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var selectedMode by remember(manga.id, initialMode) {
        mutableStateOf(
            if (isIncognito && initialMode == RecapMode.INACTIVITY_RETURN_RECAP) {
                RecapMode.SERIES_OVERVIEW
            } else {
                initialMode
            },
        )
    }
    var result by remember(manga.id) { mutableStateOf<RecapResult?>(null) }
    var rawTextForReveal by remember(manga.id) { mutableStateOf<String?>(null) }
    var revealSpoilers by remember(manga.id) { mutableStateOf(false) }
    var isLoading by remember(manga.id) { mutableStateOf(false) }
    var statusMessage by remember(manga.id) { mutableStateOf<String?>(null) }

    val availableModes = remember(isIncognito) {
        RecapMode.entries.filterNot { isIncognito && it == RecapMode.INACTIVITY_RETURN_RECAP }
    }

    val consentDeclinedText = stringResource(MR.strings.ai_consent_declined)

    fun loadRecap(preferCloud: Boolean, forceRegenerate: Boolean) {
        scope.launch {
            isLoading = true
            statusMessage = null
            revealSpoilers = false
            try {
                val request = RecapRequest(
                    manga = manga,
                    chapters = chapters,
                    mode = selectedMode,
                    length = RecapLength.STANDARD,
                    currentChapter = currentChapter,
                    currentPage = currentPage,
                    isIncognito = isIncognito,
                    forceRegenerate = forceRegenerate,
                )
                val next = recapService.generate(
                    request = request,
                    preferCloud = preferCloud,
                    authorize = { destination, prompt ->
                        consent.authorize(destination, prompt, MR.strings.ai_recap_consent_title)
                    },
                )
                result = next
                rawTextForReveal = next?.unredactedText
            } catch (_: AiConsentDeclined) {
                statusMessage = consentDeclinedText
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                statusMessage = e.message
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(manga.id, selectedMode) {
        loadRecap(preferCloud = false, forceRegenerate = false)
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(MR.strings.ai_recap_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = manga.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                availableModes.forEach { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        label = {
                            Text(
                                text = stringResource(mode.labelRes()),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }

            val currentResult = result
            if (currentResult != null) {
                val safeLabel = if (currentResult.safeThroughChapter > 0.0) {
                    val formatted = if (currentResult.safeThroughChapter % 1.0 == 0.0) {
                        currentResult.safeThroughChapter.toInt().toString()
                    } else {
                        currentResult.safeThroughChapter.toString()
                    }
                    stringResource(MR.strings.ai_recap_safe_through, formatted)
                } else {
                    stringResource(MR.strings.ai_recap_safe_no_progress)
                }
                val modeBadge = when (currentResult.executionMode) {
                    AiExecutionMode.CLOUD_GEMINI -> stringResource(MR.strings.ai_mode_cloud_gemini)
                    AiExecutionMode.CLOUD_OPENAI_COMPATIBLE -> stringResource(MR.strings.ai_mode_cloud_openai)
                    AiExecutionMode.ON_DEVICE_LOCAL -> stringResource(MR.strings.ai_mode_on_device)
                    AiExecutionMode.OFFLINE_DETERMINISTIC -> stringResource(MR.strings.ai_mode_offline)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BadgePill(text = safeLabel, emphasized = true)
                    BadgePill(
                        text = if (currentResult.providerLabel.isNotBlank()) {
                            "$modeBadge · ${currentResult.providerLabel}"
                        } else {
                            modeBadge
                        },
                        emphasized = false,
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 300.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(MR.strings.ai_recap_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (currentResult != null) {
                        val displayText = if (revealSpoilers && !rawTextForReveal.isNullOrBlank()) {
                            rawTextForReveal!!
                        } else {
                            currentResult.filtered.visibleText
                        }
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (currentResult.filtered.hiddenSpoilerCount > 0) {
                            TextButton(onClick = { revealSpoilers = !revealSpoilers }) {
                                Text(
                                    text = if (revealSpoilers) {
                                        stringResource(MR.strings.ai_recap_hide_spoilers)
                                    } else {
                                        stringResource(
                                            MR.strings.ai_recap_reveal_spoilers,
                                            currentResult.filtered.hiddenSpoilerCount,
                                        )
                                    },
                                )
                            }
                        }
                        if (!currentResult.fallbackReason.isNullOrBlank() &&
                            currentResult.executionMode == AiExecutionMode.OFFLINE_DETERMINISTIC
                        ) {
                            Text(
                                text = stringResource(MR.strings.ai_recap_fallback_notice, currentResult.fallbackReason!!),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (cloudRecapAvailable) {
                Button(
                    onClick = { loadRecap(preferCloud = true, forceRegenerate = true) },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(MR.strings.ai_recap_generate_cloud))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { loadRecap(preferCloud = false, forceRegenerate = true) },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(MR.strings.ai_recap_refresh_offline),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                Button(
                    onClick = onDismissRequest,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(MR.strings.ai_recap_continue))
                }
            }
        }
    }
}

@Composable
private fun BadgePill(text: String, emphasized: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (emphasized) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (emphasized) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun RecapMode.labelRes() = when (this) {
    RecapMode.SERIES_OVERVIEW -> MR.strings.ai_recap_mode_overview
    RecapMode.CHAPTER_RECAP -> MR.strings.ai_recap_mode_chapter
    RecapMode.PREVIOUSLY_ON -> MR.strings.ai_recap_mode_previously
    RecapMode.CHARACTER_REFRESHER -> MR.strings.ai_recap_mode_characters
    RecapMode.STORY_ARC_RECAP -> MR.strings.ai_recap_mode_arc
    RecapMode.INACTIVITY_RETURN_RECAP -> MR.strings.ai_recap_mode_return
}
