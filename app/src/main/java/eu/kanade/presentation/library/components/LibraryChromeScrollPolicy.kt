package eu.kanade.presentation.library.components

// Use the scroll position, not swipe direction. Once tucked, restore only at the top.
internal fun libraryChromeTucked(
    wasTucked: Boolean,
    firstIndex: Int,
    scrollOffsetPx: Int,
    tuckSlopPx: Int,
): Boolean = firstIndex > 0 || if (wasTucked) scrollOffsetPx > 0 else scrollOffsetPx > tuckSlopPx

internal data class LibraryHeaderTogglePlacement(val compact: Boolean, val showInPill: Boolean)

// Placement is a property of the header's own width, not the window's: in
// two-pane Shelf the header renders inside the start pane, which can be far
// narrower than the window. Deciding from the window width keeps the full
// toggle in a pill that cannot fit it, pushing the Settings action past the
// pill's edge.
internal fun libraryHeaderTogglePlacement(
    headerWidthDp: Float,
    fontScale: Float,
): LibraryHeaderTogglePlacement = LibraryHeaderTogglePlacement(
    compact = headerWidthDp < 435f || fontScale > 1.15f,
    showInPill = headerWidthDp >= 315f && fontScale <= 1.5f,
)
