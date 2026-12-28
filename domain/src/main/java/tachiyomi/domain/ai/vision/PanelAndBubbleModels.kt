package tachiyomi.domain.ai.vision

data class NormalizedBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

data class PixelCropBounds(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
) {
    val right: Int get() = left + width
    val bottom: Int get() = top + height
}

enum class ReadingOrderDirection {
    RTL,
    LTR,
}

enum class SwipeDirection {
    LEFT,
    RIGHT,
    UP,
    DOWN,
}

enum class RegionKind {
    PANEL,
    SPEECH_BUBBLE,
    OCR_TEXT_BLOCK,
}

data class SegmentedRegion(
    val id: String,
    val bounds: NormalizedBox,
    val kind: RegionKind,
    val readingOrderIndex: Int = 0,
    val extractedText: String = "",
)
