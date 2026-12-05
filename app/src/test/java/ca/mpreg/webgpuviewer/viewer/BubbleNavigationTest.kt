package ca.mpreg.webgpuviewer.viewer

import ca.mpreg.webgpuviewer.viewer.BubbleNavigation.BubbleBounds
import ca.mpreg.webgpuviewer.viewer.BubbleNavigation.Swipe
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Directional bubble swipes: [BubbleNavigation] over a page's bubbles in reading order -
 * the order [BubbleZoom.detectAll] hands the viewer - with nothing but the bubbles' bounds.
 *
 * The layout below is a three-line page, two bubbles a line:
 *
 * ```
 * A . . B      (centres x .20 / .70, y .05-.25)
 * C . . D      (y .35-.55)
 * E . . F      (y .65-.85)
 * ```
 *
 * Left-to-right reading order is A B C D E F; right-to-left it is B A D C F E, the same
 * geometry in the order detectAll returns for a right-to-left book. Edge behaviour is
 * CLAMP: a swipe past an end stays on the current bubble - it never wraps.
 */
class BubbleNavigationTest {

    private fun bounds(left: Float, top: Float) = BubbleBounds(left, top, left + 0.30f, top + 0.20f)

    private val a = bounds(0.05f, 0.05f)
    private val b = bounds(0.55f, 0.05f)
    private val c = bounds(0.05f, 0.35f)
    private val d = bounds(0.55f, 0.35f)
    private val e = bounds(0.05f, 0.65f)
    private val f = bounds(0.55f, 0.65f)

    private val ltr = listOf(a, b, c, d, e, f)
    private val rtl = listOf(b, a, d, c, f, e)

    private fun nav(bubbles: List<BubbleBounds>, current: Int, rtl: Boolean, swipe: Swipe) =
        BubbleNavigation.navigate(bubbles, current, rtl, swipe)

    // region Line grouping

    @Test
    fun `bubbles group into lines top to bottom, each line in reading order`() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), BubbleNavigation.lines(ltr))
        // The same geometry in right-to-left order keeps its lines; only the order within
        // each line - the reading order - changes.
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), BubbleNavigation.lines(rtl))
    }

    @Test
    fun `a staggered bubble whose span overlaps the line above joins that line`() {
        // B starts partway down A but their spans overlap by more than the grouping rule's
        // share of the shorter height, so they are one line; C starts below both, a new line.
        val staggered = listOf(
            BubbleBounds(0.05f, 0.05f, 0.35f, 0.30f),
            BubbleBounds(0.55f, 0.18f, 0.85f, 0.43f),
            BubbleBounds(0.05f, 0.55f, 0.35f, 0.75f),
        )
        assertEquals(listOf(listOf(0, 1), listOf(2)), BubbleNavigation.lines(staggered))
    }

    // endregion

    // region Horizontal: next / previous following the reading direction

    @Test
    fun `horizontal swipes step in reading order in a left-to-right book`() {
        // Reading goes right, so a rightward swipe is next and a leftward one previous -
        // the same convention as the older vertical stepping, where a downward swipe was next.
        assertEquals(1, nav(ltr, 0, rtl = false, Swipe.RIGHT))
        assertEquals(0, nav(ltr, 1, rtl = false, Swipe.LEFT))
        assertEquals(3, nav(ltr, 2, rtl = false, Swipe.RIGHT))
    }

    @Test
    fun `horizontal swipes reverse in a right-to-left book`() {
        // rtl[0] is B, the first bubble read; reading goes left, so LEFT is next (to A)
        // and RIGHT goes back - clamping here, at the first bubble.
        assertEquals(1, nav(rtl, 0, rtl = true, Swipe.LEFT))
        assertEquals(0, nav(rtl, 1, rtl = true, Swipe.RIGHT))
        assertEquals(3, nav(rtl, 2, rtl = true, Swipe.LEFT))
    }

    @Test
    fun `horizontal swipes clamp at the first and last bubble`() {
        assertEquals(0, nav(ltr, 0, rtl = false, Swipe.LEFT))
        assertEquals(5, nav(ltr, 5, rtl = false, Swipe.RIGHT))
        assertEquals(0, nav(rtl, 0, rtl = true, Swipe.RIGHT))
        assertEquals(5, nav(rtl, 5, rtl = true, Swipe.LEFT))
    }

    // endregion

    // region Vertical: next / previous line

    @Test
    fun `vertical swipes drop a line, landing above or below the current bubble`() {
        assertEquals(2, nav(ltr, 0, rtl = false, Swipe.DOWN)) // A -> C
        assertEquals(3, nav(ltr, 1, rtl = false, Swipe.DOWN)) // B -> D
        assertEquals(4, nav(ltr, 2, rtl = false, Swipe.DOWN)) // C -> E
        assertEquals(2, nav(ltr, 4, rtl = false, Swipe.UP)) // E -> C
        assertEquals(1, nav(ltr, 3, rtl = false, Swipe.UP)) // D -> B
    }

    @Test
    fun `vertical swipes land on the horizontally closest bubble of the next line`() {
        // The next line's bubbles sit at centres .20 and .58; from a bubble centred at .50
        // the drop lands on the .58 one, not on the line's first bubble in reading order.
        val layout = listOf(
            BubbleBounds(0.35f, 0.05f, 0.65f, 0.25f),
            BubbleBounds(0.05f, 0.40f, 0.35f, 0.60f),
            BubbleBounds(0.43f, 0.40f, 0.73f, 0.60f),
        )
        assertEquals(2, nav(layout, 0, rtl = false, Swipe.DOWN))
        assertEquals(0, nav(layout, 2, rtl = false, Swipe.UP))
    }

    @Test
    fun `vertical swipes work the same in a right-to-left book`() {
        // rtl[1] is A; below it in its column is C, rtl[3].
        assertEquals(3, nav(rtl, 1, rtl = true, Swipe.DOWN))
        assertEquals(1, nav(rtl, 3, rtl = true, Swipe.UP))
    }

    @Test
    fun `vertical swipes clamp at the first and last line`() {
        assertEquals(0, nav(ltr, 0, rtl = false, Swipe.UP))
        assertEquals(1, nav(ltr, 1, rtl = false, Swipe.UP))
        assertEquals(4, nav(ltr, 4, rtl = false, Swipe.DOWN))
        assertEquals(5, nav(ltr, 5, rtl = false, Swipe.DOWN))
    }

    // endregion

    // region Tap re-anchor

    @Test
    fun `a tap re-anchors to the bubble tapped`() {
        assertEquals(0, BubbleNavigation.tappedIndex(ltr, 0.20f, 0.15f)) // in A
        assertEquals(3, BubbleNavigation.tappedIndex(ltr, 0.70f, 0.45f)) // in D
        assertEquals(5, BubbleNavigation.tappedIndex(ltr, 0.60f, 0.70f)) // in F
    }

    @Test
    fun `a tap between bubbles re-anchors nowhere`() {
        assertNull(BubbleNavigation.tappedIndex(ltr, 0.45f, 0.15f)) // the gutter between A and B
        assertNull(BubbleNavigation.tappedIndex(ltr, 0.20f, 0.30f)) // between the first two lines
    }

    // endregion

    // region Single-bubble page

    @Test
    fun `every swipe stays on a single-bubble page`() {
        val single = listOf(a)
        for (swipe in Swipe.entries) {
            assertEquals(0, nav(single, 0, rtl = false, swipe))
            assertEquals(0, nav(single, 0, rtl = true, swipe))
        }
        assertEquals(listOf(listOf(0)), BubbleNavigation.lines(single))
        assertEquals(0, BubbleNavigation.tappedIndex(single, 0.20f, 0.15f))
    }

    @Test
    fun `an empty page navigates nowhere`() {
        assertEquals(-1, nav(emptyList(), 0, rtl = false, Swipe.RIGHT))
        assertEquals(emptyList<List<Int>>(), BubbleNavigation.lines(emptyList()))
        assertNull(BubbleNavigation.tappedIndex(emptyList(), 0.5f, 0.5f))
    }

    // endregion
}
