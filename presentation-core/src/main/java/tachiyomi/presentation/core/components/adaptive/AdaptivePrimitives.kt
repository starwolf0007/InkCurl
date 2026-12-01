package tachiyomi.presentation.core.components.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width

/**
 * Centers single-column reading and utility screens (History, Updates, More, Get New Stories)
 * within a comfortable readable maximum width on unfolded foldables and tablets, preventing
 * rows and cards from stretching edge-to-edge while preserving full-bleed backgrounds.
 */
@Composable
fun AdaptiveContentContainer(
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = 840.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .widthIn(max = maxContentWidth),
            content = content,
        )
    }
}

/**
 * Hinge-aware two-pane layout for wide displays.
 *
 * When a vertical [InkCurlWindowState.hingeBoundsInWindow] is present and leaves usable space
 * on both sides, panes align directly to the physical hinge boundaries so content never sits
 * under a foldable crease. Otherwise falls back to a balanced 40/60 split with the start pane
 * clamped between [minStartPaneWidth] and [maxStartPaneWidth].
 */
@Composable
fun AdaptiveListDetailPane(
    startContent: @Composable BoxScope.() -> Unit,
    endContent: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentWindowInsets: WindowInsets = WindowInsets(0),
    minStartPaneWidth: Dp = 320.dp,
    maxStartPaneWidth: Dp = 450.dp,
) {
    val windowState = LocalInkCurlWindowState.current
    val direction = LocalLayoutDirection.current
    val padding = contentWindowInsets.asPaddingValues()
    val startPadding = padding.calculateStartPadding(direction)
    val endPadding = padding.calculateEndPadding(direction)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val availableWidth = (maxWidth - startPadding - endPadding).coerceAtLeast(0.dp)
        val hinge = windowState.hingeBoundsInWindow
        val useHingeSplit = windowState.hasVerticalHinge && hinge != null

        val firstWidth: Dp
        val secondWidth: Dp
        if (useHingeSplit && hinge != null) {
            firstWidth = (hinge.left - startPadding).coerceIn(0.dp, availableWidth)
            val hingeGap = hinge.width.coerceAtLeast(0.dp)
            secondWidth = (availableWidth - firstWidth - hingeGap).coerceAtLeast(0.dp)
        } else {
            val targetStart = (availableWidth * 0.42f).coerceIn(
                minimumValue = minStartPaneWidth.coerceAtMost(availableWidth / 2),
                maximumValue = maxStartPaneWidth.coerceAtMost(availableWidth / 2),
            )
            firstWidth = targetStart
            secondWidth = (availableWidth - firstWidth).coerceAtLeast(0.dp)
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .width(firstWidth + startPadding),
            content = startContent,
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(secondWidth + endPadding),
            content = endContent,
        )
    }
}

/**
 * Pure responsive column calculation driven by live container width in dp rather than
 * `Configuration.orientation`, so split-screen and foldable inner screens compute accurate
 * shelf and grid densities.
 */
object AdaptiveGridMath {
    fun computeColumns(
        availableWidthDp: Float,
        preferredColumns: Int = 0,
        minCardWidthDp: Float = 152f,
        minColumns: Int = 2,
        maxColumns: Int = 6,
    ): Int {
        if (preferredColumns > 0) return preferredColumns
        if (availableWidthDp <= 0f || minCardWidthDp <= 0f) return minColumns
        return (availableWidthDp / minCardWidthDp).toInt().coerceIn(minColumns, maxColumns)
    }
}
