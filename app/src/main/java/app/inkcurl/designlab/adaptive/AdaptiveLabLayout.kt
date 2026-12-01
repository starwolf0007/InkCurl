package app.inkcurl.designlab.adaptive

import androidx.compose.runtime.Immutable

enum class WindowWidthBand {
    Compact,
    Medium,
    Expanded,
}

enum class FoldPosture {
    Flat,
    Book,
    Tabletop,
}

enum class TabletUiMode(val label: String) {
    Automatic("Auto"),
    Always("Always Rail"),
    Never("Bottom Bar"),
}

enum class HardwarePreset(
    val label: String,
    val shortLabel: String,
    val simulatedWidthDp: Int?,
    val simulatedHeightDp: Int?,
    val posture: FoldPosture,
    val hingeWidthDp: Int,
    val description: String,
) {
    LiveWindow(
        label = "Live Window",
        shortLabel = "Live",
        simulatedWidthDp = null,
        simulatedHeightDp = null,
        posture = FoldPosture.Flat,
        hingeWidthDp = 0,
        description = "Uses actual live container dimensions",
    ),
    RazrFoldOuter(
        label = "Razr Fold Outer",
        shortLabel = "Razr Outer",
        simulatedWidthDp = 360,
        simulatedHeightDp = 780,
        posture = FoldPosture.Flat,
        hingeWidthDp = 0,
        description = "Narrow outer display — one-handed compact flow",
    ),
    RazrFoldInnerBook(
        label = "Razr Fold Inner (Book)",
        shortLabel = "Razr Book",
        simulatedWidthDp = 780,
        simulatedHeightDp = 820,
        posture = FoldPosture.Book,
        hingeWidthDp = 28,
        description = "Unfolded inner display with vertical hinge gutter",
    ),
    NxtpaperTablet(
        label = "NXTPAPER Tablet",
        shortLabel = "NXTPAPER",
        simulatedWidthDp = 1140,
        simulatedHeightDp = 760,
        posture = FoldPosture.Flat,
        hingeWidthDp = 0,
        description = "Matte landscape tablet — 5-column natural shelf",
    ),
    SplitScreen(
        label = "Split-Screen Pane",
        shortLabel = "Split",
        simulatedWidthDp = 340,
        simulatedHeightDp = 640,
        posture = FoldPosture.Flat,
        hingeWidthDp = 0,
        description = "Multi-window resize preserving active state",
    ),
}

@Immutable
data class AdaptiveLabLayout(
    val widthDp: Int,
    val heightDp: Int,
    val widthBand: WindowWidthBand,
    val posture: FoldPosture,
    val hingeWidthDp: Int,
    val useNavRail: Boolean,
    val useTwoPane: Boolean,
    val horizontalPaddingDp: Int,
    val paneGapDp: Int,
    val gridSpacingDp: Int,
) {
    fun libraryGridColumns(explicitOverride: Int? = null): Int {
        if (explicitOverride != null) {
            return explicitOverride.coerceIn(2, 6)
        }
        return when {
            widthDp < 440 -> 2
            widthDp < 680 -> 3
            widthDp < 940 -> 4
            widthDp < 1200 -> 5
            else -> 6
        }
    }

    fun discoveryResultColumns(): Int = when {
        widthDp < 480 -> 2
        widthDp < 780 -> 3
        widthDp < 1080 -> 4
        else -> 5
    }

    companion object {
        fun calculate(
            widthDp: Int,
            heightDp: Int,
            posture: FoldPosture = FoldPosture.Flat,
            hingeWidthDp: Int = 0,
            tabletUiMode: TabletUiMode = TabletUiMode.Automatic,
        ): AdaptiveLabLayout {
            val safeW = widthDp.coerceAtLeast(280)
            val safeH = heightDp.coerceAtLeast(320)
            val widthBand = when {
                safeW < 600 -> WindowWidthBand.Compact
                safeW < 840 -> WindowWidthBand.Medium
                else -> WindowWidthBand.Expanded
            }
            val useNavRail = when (tabletUiMode) {
                TabletUiMode.Always -> true
                TabletUiMode.Never -> false
                TabletUiMode.Automatic -> safeW >= 640
            }
            val useTwoPane = safeW >= 680 || (posture == FoldPosture.Book && safeW >= 600)
            val horizontalPadding = when (widthBand) {
                WindowWidthBand.Compact -> 16
                WindowWidthBand.Medium -> 20
                WindowWidthBand.Expanded -> 28
            }
            val basePaneGap = if (widthBand == WindowWidthBand.Expanded) 24 else 16
            val paneGap = if (posture == FoldPosture.Book && hingeWidthDp > 0) {
                maxOf(basePaneGap, hingeWidthDp + 12)
            } else {
                basePaneGap
            }
            val gridSpacing = when (widthBand) {
                WindowWidthBand.Compact -> 12
                WindowWidthBand.Medium -> 14
                WindowWidthBand.Expanded -> 16
            }
            return AdaptiveLabLayout(
                widthDp = safeW,
                heightDp = safeH,
                widthBand = widthBand,
                posture = posture,
                hingeWidthDp = hingeWidthDp,
                useNavRail = useNavRail,
                useTwoPane = useTwoPane,
                horizontalPaddingDp = horizontalPadding,
                paneGapDp = paneGap,
                gridSpacingDp = gridSpacing,
            )
        }
    }
}
