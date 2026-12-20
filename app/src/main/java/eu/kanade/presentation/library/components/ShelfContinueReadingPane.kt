package eu.kanade.presentation.library.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.paperBackground
import kotlinx.coroutines.launch

@Composable
internal fun ShelfContinueReadingPane(
    showContinueReading: Boolean,
    mode: ShelfContinueReadingMode,
    onModeChange: (ShelfContinueReadingMode) -> Unit,
    scrollState: ScrollState,
    contentPadding: PaddingValues,
    bottomViewportInset: Dp,
    fullDeck: @Composable (onCollapse: () -> Unit) -> Unit,
    miniStrip: @Composable (onExpand: () -> Unit) -> Unit,
    shelf: @Composable (Modifier, PaddingValues, (@Composable () -> Unit)?) -> Unit,
) {
    if (!showContinueReading) {
        shelf(Modifier, contentPadding, null)
        return
    }

    val density = LocalDensity.current
    var deckHeightPx by remember { mutableIntStateOf(0) }
    var shelfHeightPx by remember { mutableIntStateOf(0) }
    val manualScrollAwayPx = with(density) { CONTINUE_COLLAPSE_THRESHOLD_DP.dp.roundToPx() }
    val autoCollapsePx by rememberUpdatedState(
        with(density) {
            shelfAutoCollapseThreshold(
                defaultPx = manualScrollAwayPx,
                deckHeightPx = deckHeightPx,
                viewportHeightPx = (shelfHeightPx - bottomViewportInset.roundToPx()).coerceAtLeast(0),
                // 16dp above the deck plus 24dp of room to tap Resume.
                revealMarginPx = 40.dp.roundToPx(),
            )
        },
    )
    val expandPx = with(density) { CONTINUE_EXPAND_HYSTERESIS_DP.dp.roundToPx().coerceAtLeast(1) }
    val latestMode by rememberUpdatedState(mode)
    val changeMode by rememberUpdatedState(onModeChange)
    val scrollObserver = remember(scrollState, expandPx, manualScrollAwayPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val next = updateShelfContinueReadingMode(
                    mode = latestMode,
                    offsetPx = scrollState.value,
                    consumedY = consumed.y,
                    availableY = available.y,
                    autoCollapseThresholdPx = autoCollapsePx,
                    manualScrollAwayThresholdPx = manualScrollAwayPx,
                    expandThresholdPx = expandPx,
                )
                if (next != latestMode) changeMode(next)
                // Leave Shelf and its horizontal cover deck in charge of their own gestures.
                return Offset.Zero
            }
        }
    }
    val scope = rememberCoroutineScope()
    val collapsed = mode != ShelfContinueReadingMode.Expanded
    val leadingContent: (@Composable () -> Unit)? = if (collapsed) {
        null
    } else {
        {
            Box(Modifier.fillMaxWidth().onSizeChanged { deckHeightPx = it.height }) {
                fullDeck { onModeChange(ShelfContinueReadingMode.ManualCollapsed) }
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(top = contentPadding.calculateTopPadding())) {
        AnimatedVisibility(
            visible = collapsed,
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.paperBackground),
            enter = expandVertically(
                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
            ) + fadeIn(animationSpec = tween(durationMillis = 300)),
            exit = shrinkVertically(
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            ) + fadeOut(animationSpec = tween(durationMillis = 250)),
        ) {
            miniStrip {
                scope.launch {
                    scrollState.scrollTo(0)
                    onModeChange(ShelfContinueReadingMode.Expanded)
                }
            }
        }
        shelf(
            Modifier
                .weight(1f)
                .onSizeChanged { shelfHeightPx = it.height }
                .nestedScroll(scrollObserver),
            PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            leadingContent,
        )
    }
}
