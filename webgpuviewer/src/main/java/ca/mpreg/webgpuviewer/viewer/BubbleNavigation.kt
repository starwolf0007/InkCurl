package ca.mpreg.webgpuviewer.viewer

import kotlin.math.abs
import kotlin.math.min

/**
 * The pure navigation maths of directional bubble swipes, split out of the viewer so it can
 * be unit-tested off the GPU and off Android - the same pattern as [BubbleZoomMath].
 *
 * The input is the page's bubbles in reading order, exactly as [BubbleZoom.detectAll]
 * orders them (panel by panel, rows top to bottom, each row in reading direction), each
 * reduced to its bounds. Nothing here detects, reorders or enlarges a bubble: given that
 * order, the current bubble, the reading direction and a swipe, it only picks the target.
 *
 * Edge behaviour is CLAMP everywhere: a swipe that would run past the first or last bubble,
 * or past the first or last line, stays on the current bubble. It never wraps, and -
 * unlike the older linear stepping - it never dismisses the zoom at an end.
 */
object BubbleNavigation {

    /** A bubble's bounds, in any one consistent coordinate space (the viewer uses normalised screen coordinates). */
    data class BubbleBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
        val height: Float get() = bottom - top

        fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
    }

    /** A swipe, named by the direction the finger moved. */
    enum class Swipe { LEFT, RIGHT, UP, DOWN }

    /**
     * Share of the shorter bubble's height by which two bubbles' vertical spans must overlap
     * for them to count as one line - the same rule, and the same figure, as the row grouping
     * [BubbleZoom.detectAll] applies when it orders a page's bubbles.
     */
    private const val ROW_OVERLAP = 0.4f

    /**
     * [bubbles] grouped into lines: lists of indices into [bubbles], lines ordered top to
     * bottom, each line's indices in reading order (ascending index). Deterministic: bubbles
     * are visited by ascending top (ties keep reading order), a bubble joins the line being
     * built when its top sits above the previous bubble's bottom less [ROW_OVERLAP] of the
     * shorter height - the detectAll rule - and starts a new line otherwise.
     */
    fun lines(bubbles: List<BubbleBounds>): List<List<Int>> {
        if (bubbles.isEmpty()) return emptyList()
        val byTop = bubbles.indices.sortedWith(compareBy({ bubbles[it].top }, { it }))
        val lines = ArrayList<MutableList<Int>>()
        var last = -1
        for (index in byTop) {
            val p = bubbles[index]
            val joins = last >= 0 && p.top < bubbles[last].bottom -
                ROW_OVERLAP * min(bubbles[last].height, p.height)
            if (joins) {
                lines.last() += index
            } else {
                lines += mutableListOf(index)
            }
            last = index
        }
        for (line in lines) line.sort()
        return lines
    }

    /**
     * The index a [swipe] from [current] lands on, clamped to stay on [current] at an edge.
     * -1 for an empty list; an out-of-range [current] is clamped into range first.
     *
     * Horizontal swipes follow the reading direction, the way the existing vertical stepping
     * follows reading running down the page: a swipe TOWARDS where reading goes next is
     * "next", away from it is "previous". Reading goes right in a left-to-right book and
     * left in a right-to-left one, so RIGHT is next only when ![rightToLeft], and LEFT is
     * next only when [rightToLeft]. "Next" is simply the next index: [bubbles] already
     * arrives in reading order.
     *
     * Vertical swipes move a whole line: DOWN to the next line, UP to the previous one,
     * landing on that line's bubble whose centre is horizontally closest to the current
     * bubble's centre (ties go to the earlier bubble in reading order).
     */
    fun navigate(
        bubbles: List<BubbleBounds>,
        current: Int,
        rightToLeft: Boolean,
        swipe: Swipe,
    ): Int {
        if (bubbles.isEmpty()) return -1
        val at = current.coerceIn(0, bubbles.lastIndex)
        return when (swipe) {
            Swipe.LEFT, Swipe.RIGHT -> {
                val readingNext = if (rightToLeft) swipe == Swipe.LEFT else swipe == Swipe.RIGHT
                (at + if (readingNext) 1 else -1).coerceIn(0, bubbles.lastIndex)
            }
            Swipe.UP, Swipe.DOWN -> {
                val lines = lines(bubbles)
                val lineAt = lines.indexOfFirst { at in it }
                if (lineAt < 0) return at
                val targetLine = (lineAt + if (swipe == Swipe.DOWN) 1 else -1)
                    .coerceIn(0, lines.lastIndex)
                if (targetLine == lineAt) return at
                val centerX = bubbles[at].centerX
                lines[targetLine].minWithOrNull(
                    compareBy({ abs(bubbles[it].centerX - centerX) }, { it })
                ) ?: at
            }
        }
    }

    /**
     * The bubble a tap at ([x], [y]) re-anchors to: the index of the bubble whose bounds
     * hold the point, or null where none does. Overlapping hits go to the smallest bubble -
     * the most specific one under the finger - with ties in reading order.
     */
    fun tappedIndex(bubbles: List<BubbleBounds>, x: Float, y: Float): Int? =
        bubbles.indices
            .filter { bubbles[it].contains(x, y) }
            .minWithOrNull(
                compareBy(
                    { (bubbles[it].right - bubbles[it].left) * bubbles[it].height },
                    { it },
                )
            )
}
