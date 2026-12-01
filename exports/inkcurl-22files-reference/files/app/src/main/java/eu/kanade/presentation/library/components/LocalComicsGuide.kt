package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.InkCurlRadius
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.theme.inkCurl
import eu.kanade.presentation.theme.matteCard
import eu.kanade.presentation.util.AdaptiveWindowLayout
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.Folder
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Adaptive empty library guide: presents clear local-files onboarding alongside a direct path
 * to Get New Stories. Uses a single calm column on narrow outer screens and a balanced two-pane
 * spread on unfolded foldables and tablets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalComicsGuide(
    onOpenStorageSettings: () -> Unit,
    onOpenLocalSource: () -> Unit,
    onOpenGettingStarted: () -> Unit,
    modifier: Modifier = Modifier,
    onBrowseSources: (() -> Unit)? = null,
    adaptiveLayout: AdaptiveWindowLayout = AdaptiveWindowLayout.fromDimensions(412, 892),
) {
    val palette = MaterialTheme.inkCurl

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = adaptiveLayout.horizontalPadding, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (adaptiveLayout.supportsTwoPane) {
            Row(
                modifier = Modifier.widthIn(max = adaptiveLayout.maxGuideWidthDp.dp),
                horizontalArrangement = Arrangement.spacedBy(adaptiveLayout.paneGapDp.dp),
                verticalAlignment = Alignment.Top,
            ) {
                GuideStepsColumn(
                    onOpenStorageSettings = onOpenStorageSettings,
                    onOpenLocalSource = onOpenLocalSource,
                    onOpenGettingStarted = onOpenGettingStarted,
                    onBrowseSources = onBrowseSources,
                    modifier = Modifier.weight(1.1f),
                )
                Column(
                    modifier = Modifier.weight(0.9f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FolderTree()
                    Text(
                        text = stringResource(MR.strings.local_guide_formats),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary,
                    )
                    Text(
                        text = stringResource(MR.strings.local_guide_sources),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.widthIn(max = adaptiveLayout.maxGuideWidthDp.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GuideHeaderAndSteps()
                FolderTree()
                Text(
                    text = stringResource(MR.strings.local_guide_formats),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
                )
                GuideActions(
                    onOpenLocalSource = onOpenLocalSource,
                    onOpenStorageSettings = onOpenStorageSettings,
                    onBrowseSources = onBrowseSources,
                )
                Text(
                    text = stringResource(MR.strings.local_guide_sources),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
                )
                TextButton(onClick = onOpenGettingStarted) {
                    Text(stringResource(MR.strings.getting_started_guide))
                }
            }
        }
    }
}

@Composable
private fun GuideStepsColumn(
    onOpenStorageSettings: () -> Unit,
    onOpenLocalSource: () -> Unit,
    onOpenGettingStarted: () -> Unit,
    onBrowseSources: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GuideHeaderAndSteps()
        GuideActions(
            onOpenLocalSource = onOpenLocalSource,
            onOpenStorageSettings = onOpenStorageSettings,
            onBrowseSources = onBrowseSources,
        )
        TextButton(onClick = onOpenGettingStarted) {
            Text(stringResource(MR.strings.getting_started_guide))
        }
    }
}

@Composable
private fun GuideHeaderAndSteps() {
    val palette = MaterialTheme.inkCurl
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(MR.strings.information_empty_library),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.inkPrimary,
        )
        Text(
            text = stringResource(MR.strings.local_guide_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkSecondary,
        )
        Step(1, stringResource(MR.strings.local_guide_step_storage))
        Step(2, stringResource(MR.strings.local_guide_step_series))
        Step(3, stringResource(MR.strings.local_guide_step_files))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideActions(
    onOpenLocalSource: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onBrowseSources: (() -> Unit)?,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBrowseSources != null) {
            Button(onClick = onBrowseSources) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Explore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(MR.strings.local_guide_browse_sources))
            }
        }
        if (onBrowseSources == null) {
            Button(onClick = onOpenLocalSource) {
                Text(stringResource(MR.strings.local_guide_open_local))
            }
        } else {
            OutlinedButton(onClick = onOpenLocalSource) {
                Text(stringResource(MR.strings.local_guide_open_local))
            }
        }
        OutlinedButton(onClick = onOpenStorageSettings) {
            Text(stringResource(MR.strings.local_guide_storage_settings))
        }
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.inkCurl.accentSoftContainer,
            modifier = Modifier.size(28.dp),
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.inkCurl.accentSoftContent,
                modifier = Modifier.padding(top = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.inkCurl.inkPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

/** What the three steps leave on disk, drawn as the folder tree a file manager would show. */
@Composable
private fun FolderTree() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .matteCard(shape = InkCurlRadius.Card)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TreeRow(0, stringResource(MR.strings.local_guide_tree_storage), folder = true)
        TreeRow(1, "local", folder = true)
        TreeRow(2, "Batman Year One", folder = true)
        TreeRow(3, "Chapter 1.cbz", folder = false)
        TreeRow(3, "Chapter 2.cbz", folder = false)
        TreeRow(2, "Dungeon Meshi", folder = true)
        TreeRow(3, "Volume 01.cbr", folder = false)
    }
}

@Composable
private fun TreeRow(depth: Int, name: String, folder: Boolean) {
    Row(
        modifier = Modifier.padding(start = (depth * 18).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (folder) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Text(
                text = "•",
                color = MaterialTheme.inkCurl.inkMuted,
                modifier = Modifier.padding(horizontal = 5.dp),
            )
        }
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.inkCurl.inkPrimary,
            fontFamily = if (folder) null else FontFamily.Monospace,
        )
    }
}

@Preview(name = "Empty Library Compact Light", widthDp = 360, heightDp = 780)
@Preview(
    name = "Empty Library Tablet Dark",
    widthDp = 960,
    heightDp = 720,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LocalComicsGuidePreview() {
    TachiyomiPreviewTheme {
        LocalComicsGuide(
            onOpenStorageSettings = {},
            onOpenLocalSource = {},
            onOpenGettingStarted = {},
            onBrowseSources = {},
            adaptiveLayout = AdaptiveWindowLayout.fromDimensions(960, 720),
        )
    }
}
