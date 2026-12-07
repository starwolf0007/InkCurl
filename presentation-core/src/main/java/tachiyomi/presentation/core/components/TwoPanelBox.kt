package tachiyomi.presentation.core.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tachiyomi.presentation.core.components.adaptive.AdaptiveListDetailPane

@Composable
fun TwoPanelBox(
    startContent: @Composable BoxScope.() -> Unit,
    endContent: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    contentWindowInsets: WindowInsets = WindowInsets(0),
) {
    AdaptiveListDetailPane(
        startContent = startContent,
        endContent = endContent,
        modifier = modifier,
        contentWindowInsets = contentWindowInsets,
    )
}
