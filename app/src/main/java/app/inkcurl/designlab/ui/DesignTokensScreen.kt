package app.inkcurl.designlab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.model.EditorialCoverArt
import app.inkcurl.designlab.model.SampleLabCatalog
import app.inkcurl.designlab.theme.InkCurlFilterChip
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.InkCurlSectionHeader
import app.inkcurl.designlab.theme.LabThemeMode
import app.inkcurl.designlab.theme.inkCurl
import app.inkcurl.designlab.theme.matteCard

@Composable
fun DesignTokensScreen(
    layout: AdaptiveLabLayout,
    themeMode: LabThemeMode,
    onThemeModeChange: (LabThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val hPad = layout.horizontalPaddingDp.dp

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = hPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        InkCurlSectionHeader(
            title = "InkCurl Design Foundations",
            subtitle = "Stage A Reference · Matte-editorial tokens for Stitch & Antigravity",
        )

        // Theme quick switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LabThemeMode.entries.forEach { mode ->
                InkCurlFilterChip(
                    label = mode.label,
                    selected = themeMode == mode,
                    onClick = { onThemeModeChange(mode) },
                )
            }
        }

        // Active adaptive window metrics readout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .matteCard()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "ACTIVE ADAPTIVE METRICS",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
            )
            Text(
                text = "${layout.widthDp} × ${layout.heightDp} dp · ${layout.widthBand.name} · ${layout.posture.name} posture",
                style = MaterialTheme.typography.titleMedium,
                color = palette.inkPrimary,
            )
            Text(
                text = "Navigation: ${if (layout.useNavRail) "NavigationRail" else "Bottom NavigationBar"} · " +
                    "Two-Pane: ${if (layout.useTwoPane) "Enabled (${layout.paneGapDp}dp gap)" else "Single Pane"} · " +
                    "Shelf Columns: ${layout.libraryGridColumns()}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
            )
        }

        // Color Role Swatches
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "COLOR ROLES (${palette.mode.label.uppercase()})",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            val swatches = listOf(
                "Canvas" to palette.canvas,
                "Recessed" to palette.recessedSurface,
                "Card Surface" to palette.cardSurface,
                "Ink Primary" to palette.inkPrimary,
                "Ink Secondary" to palette.inkSecondary,
                "Accent Seal" to palette.accent,
                "Hairline" to palette.hairline,
                "Offline Positive" to palette.positive,
            )
            swatches.chunked(if (layout.useTwoPane) 4 else 2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { (name, color) ->
                        SwatchCard(name = name, color = color, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Cover Aspect-Ratio Preservation Specimen
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "WHOLE-COVER ASPECT RATIO SPECIMEN (ZERO CROPPING)",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val specimens = listOf(
                    SampleLabCatalog.initialStories[8], // 0.58 Tall Strip
                    SampleLabCatalog.initialStories[3], // 0.65 US Issue
                    SampleLabCatalog.initialStories[0], // 0.69 Tankōbon
                    SampleLabCatalog.initialStories[1], // 0.76 BD Album
                    SampleLabCatalog.initialStories[4], // 1.26 Landscape Folio
                )
                specimens.forEach { story ->
                    Column(
                        modifier = Modifier.width(if (story.aspectRatio > 1f) 154.dp else 96.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        EditorialCoverArt(story = story)
                        Text(
                            text = story.formatLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.inkSecondary,
                        )
                    }
                }
            }
        }

        // Typography & Touch Target Specimen
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .matteCard()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "TYPOGRAPHY & ERGONOMICS",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Text("Headline Medium · Editorial Serif 24sp", style = MaterialTheme.typography.headlineMedium, color = palette.inkPrimary)
            Text("Title Large · Section Header 20sp", style = MaterialTheme.typography.titleLarge, color = palette.inkPrimary)
            Text("Title Medium · Card & Story Title 15sp", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
            Text("Body Medium · Calm reading comfort copy 14sp", style = MaterialTheme.typography.bodyMedium, color = palette.inkSecondary)
            Text("Label Medium · Hairline metadata outside covers 11sp", style = MaterialTheme.typography.labelMedium, color = palette.inkMuted)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Minimum interactive touch target: 48dp · Hairline frame: 0.75dp (1.0dp on NXTPAPER)",
                style = MaterialTheme.typography.bodySmall,
                color = palette.accent,
            )
        }
    }
}

@Composable
private fun SwatchCard(
    name: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val hex = String.format("#%06X", 0xFFFFFF and color.toArgb())
    Row(
        modifier = modifier
            .matteCard(radius = InkCurlRadius.chip)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(color)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(6.dp)),
        )
        Column {
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge,
                color = palette.inkPrimary,
                maxLines = 1,
            )
            Text(
                text = hex,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkSecondary,
            )
        }
    }
}
