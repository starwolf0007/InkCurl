package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.CloudOff
import mihon.icons.materialsymbols.rounded.Error
import mihon.icons.materialsymbols.rounded.VerifiedUser
import tachiyomi.domain.ai.AiCredentialState
import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.ai.AiProviderStatus
import tachiyomi.domain.ai.AiTestState
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Locale

/**
 * Displays live connection state, credential readiness, masked key, honest
 * execution mode, and local budget guardrails for the active AI provider.
 * Uses MaterialTheme.colorScheme tokens only — zero hardcoded colors or blur.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiConnectionStatusCard(
    status: AiProviderStatus,
    lastExecutionMode: AiExecutionMode?,
    monthlySpendCents: Long,
    monthlySpendCapCents: Int,
    rpmLimit: Int,
    modifier: Modifier = Modifier,
) {
    val credentialLabel = when (status.credentialState) {
        AiCredentialState.CONFIGURED -> stringResource(MR.strings.ai_status_configured)
        AiCredentialState.MISSING_KEY -> stringResource(MR.strings.ai_status_missing_key)
        AiCredentialState.MISSING_BASE_URL -> stringResource(MR.strings.ai_status_missing_base_url)
    }
    val testLabel = when (status.testState) {
        AiTestState.UNTESTED -> stringResource(MR.strings.ai_status_untested)
        AiTestState.TESTING -> stringResource(MR.strings.ai_status_testing)
        AiTestState.CONNECTED -> stringResource(MR.strings.ai_status_connected)
        AiTestState.FAILED -> stringResource(MR.strings.ai_status_failed)
    }
    val containerColor = when (status.testState) {
        AiTestState.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        AiTestState.CONNECTED -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = when (status.testState) {
        AiTestState.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        AiTestState.CONNECTED -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = status.provider.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(status.activeModel.ifBlank { "auto" })
                            if (status.maskedKey.isNotBlank()) {
                                append(" · ")
                                append(status.maskedKey)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when (status.testState) {
                    AiTestState.TESTING -> CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    AiTestState.CONNECTED -> Icon(
                        imageVector = MaterialSymbols.Rounded.Check,
                        contentDescription = testLabel,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    AiTestState.FAILED -> Icon(
                        imageVector = MaterialSymbols.Rounded.Error,
                        contentDescription = testLabel,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    AiTestState.UNTESTED -> Icon(
                        imageVector = if (status.credentialState == AiCredentialState.CONFIGURED) {
                            MaterialSymbols.Rounded.VerifiedUser
                        } else {
                            MaterialSymbols.Rounded.CloudOff
                        },
                        contentDescription = credentialLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = { Text(credentialLabel, style = MaterialTheme.typography.labelSmall) },
                )
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = { Text(testLabel, style = MaterialTheme.typography.labelSmall) },
                )
                if (lastExecutionMode != null) {
                    val modeLabel = when (lastExecutionMode) {
                        AiExecutionMode.CLOUD_GEMINI -> stringResource(MR.strings.ai_mode_cloud_gemini)
                        AiExecutionMode.CLOUD_OPENAI_COMPATIBLE -> stringResource(MR.strings.ai_mode_cloud_openai)
                        AiExecutionMode.ON_DEVICE_LOCAL -> stringResource(MR.strings.ai_mode_on_device)
                        AiExecutionMode.OFFLINE_DETERMINISTIC -> stringResource(MR.strings.ai_mode_offline)
                    }
                    AssistChip(
                        onClick = {},
                        enabled = false,
                        label = {
                            Text(
                                text = stringResource(MR.strings.ai_status_last_mode, modeLabel),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
                    )
                }
            }

            val spendDollars = String.format(Locale.US, "%.2f", monthlySpendCents / 100.0)
            val capDollars = String.format(Locale.US, "%.2f", monthlySpendCapCents / 100.0)
            Text(
                text = stringResource(MR.strings.ai_status_spend_fmt, spendDollars, capDollars) +
                    " · " +
                    stringResource(MR.strings.ai_status_rpm_fmt, rpmLimit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!status.detail.isNullOrBlank()) {
                Text(
                    text = status.detail!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.testState == AiTestState.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
