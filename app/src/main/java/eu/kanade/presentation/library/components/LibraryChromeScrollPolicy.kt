package eu.kanade.presentation.library.components

// Use the scroll position, not swipe direction. Once tucked, restore only at the top.
internal fun libraryChromeTucked(
    wasTucked: Boolean,
    firstIndex: Int,
    scrollOffsetPx: Int,
    tuckSlopPx: Int,
): Boolean = firstIndex > 0 || if (wasTucked) scrollOffsetPx > 0 else scrollOffsetPx > tuckSlopPx
