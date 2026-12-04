package ca.mpreg.webgpuviewer.viewer

import ca.mpreg.webgpuviewer.renderer.Image
import ca.mpreg.webgpuviewer.renderer.Mipmap
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.ceil
import kotlin.math.min

/**
 * Regression tests for the blank-bubble defect: Bubble Zoom enlarged the bubble's mask but
 * the crop inside drew zero tiles - page background only - and [BubbleZoom.enlarge] cached
 * that first, blank attempt for the bubble's whole life.
 *
 * The GPU draw itself can't run in a unit test, so these test the pure maths the draw is
 * built from - the same pattern as `ImageCappedSizeTest`: [BubbleZoomMath.cropOffset] (the
 * offset solve, extracted from drawCrop), [Image.placementRect] (the placement
 * forEachPlacedImage resolves to), [Mipmap.tilesInRectIndices] (the grid maths of
 * tilesInRect), and [BubbleZoomMath.keepEnlargement] (the rule enlarge now keeps by).
 * Chained together they answer the question the defect poses: for a real page, bubble and
 * screen, does the solved crop land on the tiles that hold the bubble's lettering?
 */
class BubbleZoomFixTest {

    // Image's TILESIZE: every mipmap level is cut into tiles at most this many pixels across.
    private val tileSize = 2048

    // region keepEnlargement: a background-only enlargement is never kept

    @Test
    fun `zero tiles is never kept as the bubble source`() {
        assertFalse(BubbleZoomMath.keepEnlargement(0))
        assertTrue(BubbleZoomMath.keepEnlargement(1))
        assertTrue(BubbleZoomMath.keepEnlargement(6))
    }

    @Test
    fun `undecoded tiles are retried until an attempt draws some`() {
        // enlarge's contract across frames, as draw() re-invokes it while no source is kept:
        // attempts that draw nothing keep nothing; the first attempt with tiles is kept.
        val attempts = listOf(0, 0, 3)
        var keptAt = -1
        for ((index, tiles) in attempts.withIndex()) {
            if (BubbleZoomMath.keepEnlargement(tiles)) {
                keptAt = index
                break
            }
        }
        assertEquals(2, keptAt)
    }

    // endregion

    // region tilesInRectIndices: the geometry signature of a missed crop

    @Test
    fun `a rect missing the level entirely draws no tiles`() {
        // Off the right edge: clamped to a degenerate rect, so nothing.
        assertTrue(
            Mipmap.tilesInRectIndices(1600, 2400, tileSize, 1, 2, 3000f, 0f, 4000f, 500f)
                .isEmpty()
        )
        // Degenerate: zero width.
        assertTrue(
            Mipmap.tilesInRectIndices(1600, 2400, tileSize, 1, 2, 500f, 500f, 500f, 900f)
                .isEmpty()
        )
    }

    @Test
    fun `tile indices cover exactly the tiles a rect overlaps`() {
        // Top-left corner, partly outside: just tile 0.
        assertEquals(
            listOf(0),
            Mipmap.tilesInRectIndices(1600, 2400, tileSize, 1, 2, -500f, -500f, 100f, 100f)
        )
        // A band across the level's full width, straddling the row seam at 2048: both rows.
        assertEquals(
            listOf(0, 1),
            Mipmap.tilesInRectIndices(1600, 2400, tileSize, 1, 2, 0f, 2000f, 1600f, 2400f)
        )
    }

    // endregion

    // region The crop chain: offset solve -> placement -> tile grid

    /** What one chained crop computation found: where the bubble's corner landed, and the tiles. */
    private class CropResult(val cornerX: Float, val cornerY: Float, val tiles: List<Int>)

    /**
     * The production chain, with each step the production function itself: the rest placement
     * of the page on screen ([Image.placementRect]), [BubbleZoomMath.cropOffset] solved for
     * [solveFor], forEachPlacedImage's placement of the crop draw (page at the origin, a
     * single image at scale 1, no spread offset; the page's stretch is 1, as in Fit screen),
     * and the level-0 tile grid ([Mipmap.tilesInRectIndices]) over the part of the image the
     * crop target ends up showing. [bubble] is the screen-normalised rect whose corner and
     * tiles are evaluated - normally the same rect the offsets were solved for.
     */
    private fun cropChain(
        screenW: Int, screenH: Int, imgW: Int, imgH: Int,
        pageScale: Float, offX: Float, offY: Float,
        bubble: FloatArray, solveFor: FloatArray,
        drawScale: Float, side: Int, inset: Int,
    ): CropResult {
        // forEachPlacedImage: placeX/placeY for a single image (imgScale 1, no spread offset).
        val dx = BubbleZoomMath.cropOffset(
            solveFor[0] * screenW, screenW, 0f, offX, pageScale, drawScale, side, inset
        )
        val dy = BubbleZoomMath.cropOffset(
            solveFor[1] * screenH, screenH, 0f, offY, pageScale, drawScale, side, inset
        )
        val placeX = (0f + dx + 0f + offX) / 1f - offX
        val placeY = (0f + dy + offY) / 1f - offY
        val placeScale = pageScale * drawScale

        val crop = Image.placementRect(
            side, side, 0f, 0f, imgW, imgH, placeX, placeY, placeScale, placeScale, offX, offY
        )
        val rest = Image.placementRect(
            screenW, screenH, 0f, 0f, imgW, imgH, 0f, 0f, pageScale, pageScale, offX, offY
        )

        // The bubble's top-left corner, in image-normalised coordinates via its rest placement,
        // mapped through the crop's placement into target pixels.
        val iu = (bubble[0] - rest[0]) / (rest[2] - rest[0])
        val iv = (bubble[1] - rest[1]) / (rest[3] - rest[1])
        val cornerX = (crop[0] + iu * (crop[2] - crop[0])) * side
        val cornerY = (crop[1] + iv * (crop[3] - crop[1])) * side

        // The part of the image the target shows, in level-0 pixels, and its tiles.
        val u0 = ((0f - crop[0]) / (crop[2] - crop[0])).coerceIn(0f, 1f)
        val u1 = ((1f - crop[0]) / (crop[2] - crop[0])).coerceIn(0f, 1f)
        val v0 = ((0f - crop[1]) / (crop[3] - crop[1])).coerceIn(0f, 1f)
        val v1 = ((1f - crop[1]) / (crop[3] - crop[1])).coerceIn(0f, 1f)
        val tiles = Mipmap.tilesInRectIndices(
            imgW, imgH, tileSize,
            ceil(imgW.toFloat() / tileSize).toInt(), ceil(imgH.toFloat() / tileSize).toInt(),
            u0 * imgW, v0 * imgH, u1 * imgW, v1 * imgH,
        )
        return CropResult(cornerX, cornerY, tiles)
    }

    /** A bubble's screen-normalised rect from its image-normalised bounds on a placed page. */
    private fun bubbleRect(
        screenW: Int, screenH: Int, imgW: Int, imgH: Int, pageScale: Float,
        u0: Float, v0: Float, u1: Float, v1: Float,
        offX: Float = 0f, offY: Float = 0f,
    ): FloatArray {
        val rest = Image.placementRect(
            screenW, screenH, 0f, 0f, imgW, imgH, 0f, 0f, pageScale, pageScale, offX, offY
        )
        return floatArrayOf(
            rest[0] + u0 * (rest[2] - rest[0]),
            rest[1] + v0 * (rest[3] - rest[1]),
            rest[0] + u1 * (rest[2] - rest[0]),
            rest[1] + v1 * (rest[3] - rest[1]),
        )
    }

    /** The tile holding image-normalised point ([u], [v]) at level 0. */
    private fun tileAt(imgW: Int, imgH: Int, u: Float, v: Float): Int {
        val cols = ceil(imgW.toFloat() / tileSize).toInt()
        return (v * imgH).toInt() / tileSize * cols + (u * imgW).toInt() / tileSize
    }

    /** overlay()'s zoom for a bubble of [wPx] x [hPx] screen pixels: fit 90% x 62%, cap 3.2. */
    private fun zoomFor(wPx: Float, hPx: Float, screenW: Int, screenH: Int): Float =
        min(3.2f, min(0.9f * screenW / wPx, 0.62f * screenH / hPx))

    @Test
    fun `known-text crop on a bw manga page draws the tiles holding the text`() {
        // The B/W repro: 20th Century Boys on the Razr cover screen, Fit screen, a balloon in
        // the page's top area. Page fitted to the screen's width, centred vertically.
        val screenW = 1080
        val screenH = 2520
        val imgW = 1600
        val imgH = 2400
        val pageScale = screenW.toFloat() / imgW
        // Non-zero renderer offsets, as a live surface has: the solve must absorb them, and
        // the detected rect lives on that same surface, so it is derived with them too.
        val offX = 0.01f
        val offY = -0.02f
        val bubble = bubbleRect(
            screenW, screenH, imgW, imgH, pageScale, 0.08f, 0.06f, 0.55f, 0.20f, offX, offY
        )
        val bubbleSide = maxOf(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH
        )
        val zoom = zoomFor(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH, screenW, screenH
        )
        // enlarge()'s direct draw: full zoom, capped by MAX_DIRECT over the bubble's side.
        val drawScale = min(zoom, 2048f / bubbleSide)
        val side = (bubbleSide * drawScale).toInt().coerceAtLeast(1)

        val result = cropChain(
            screenW, screenH, imgW, imgH, pageScale, offX, offY,
            bubble, bubble, drawScale, side, inset = 0,
        )

        // The bubble's corner lands at the target's inset, and the draw covers real tiles -
        // including the one holding the bubble centre's lettering.
        assertEquals(0f, result.cornerX, 2f)
        assertEquals(0f, result.cornerY, 2f)
        assertTrue(result.tiles.isNotEmpty())
        assertTrue(result.tiles.contains(tileAt(imgW, imgH, 0.315f, 0.13f)))
    }

    @Test
    fun `known-text crop through the artcnn input geometry draws tiles`() {
        // The same bubble, drawn the way enlarge() draws it for ArtCNN: into a capped,
        // step-rounded input texture, the bubble's corner at the network's halo inset.
        val screenW = 1080
        val screenH = 2520
        val imgW = 1600
        val imgH = 2400
        val pageScale = screenW.toFloat() / imgW
        val bubble = bubbleRect(screenW, screenH, imgW, imgH, pageScale, 0.08f, 0.06f, 0.55f, 0.20f)
        val bubbleSide = maxOf(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH
        )
        val zoom = zoomFor(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH, screenW, screenH
        )
        // enlarge()'s ArtCNN scale: the scan's native resolution, clamped to half the zoom at
        // least and to what fits the capped input; side rounded up to INPUT_STEP, capped.
        val halo = 8
        val native = 1f / pageScale
        var drawScale = native.coerceIn(zoom / 2, zoom)
        drawScale = min(drawScale, (512 - 2 * halo) / bubbleSide)
        val side = min(
            512, ((bubbleSide * drawScale + 2 * halo).toInt() + 64 - 1) / 64 * 64
        )

        val result = cropChain(
            screenW, screenH, imgW, imgH, pageScale, 0f, 0f,
            bubble, bubble, drawScale, side, inset = halo,
        )

        assertEquals(halo.toFloat(), result.cornerX, 2f)
        assertEquals(halo.toFloat(), result.cornerY, 2f)
        assertTrue(result.tiles.isNotEmpty())
        assertTrue(result.tiles.contains(tileAt(imgW, imgH, 0.315f, 0.13f)))
    }

    @Test
    fun `known-text crop on a western comic page draws the tiles holding the text`() {
        // The Lady Killer repro's shape: a tall western page, a balloon on its right side.
        val screenW = 1080
        val screenH = 2520
        val imgW = 1988
        val imgH = 3056
        val pageScale = screenW.toFloat() / imgW
        val bubble = bubbleRect(screenW, screenH, imgW, imgH, pageScale, 0.55f, 0.30f, 0.95f, 0.42f)
        val bubbleSide = maxOf(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH
        )
        val zoom = zoomFor(
            (bubble[2] - bubble[0]) * screenW, (bubble[3] - bubble[1]) * screenH, screenW, screenH
        )
        val drawScale = min(zoom, 2048f / bubbleSide)
        val side = (bubbleSide * drawScale).toInt().coerceAtLeast(1)

        val result = cropChain(
            screenW, screenH, imgW, imgH, pageScale, 0f, 0f,
            bubble, bubble, drawScale, side, inset = 0,
        )

        assertEquals(0f, result.cornerX, 2f)
        assertEquals(0f, result.cornerY, 2f)
        assertTrue(result.tiles.isNotEmpty())
        assertTrue(result.tiles.contains(tileAt(imgW, imgH, 0.75f, 0.36f)))
    }

    @Test
    fun `offsets solved for one bubble do not land another bubble at the inset`() {
        // The chain must be able to tell a wrong solve from a right one: solve for the top
        // balloon, then evaluate a different balloon lower on the same page - its corner must
        // land nowhere near the inset, or the assertions above would be vacuous.
        val screenW = 1080
        val screenH = 2520
        val imgW = 1600
        val imgH = 2400
        val pageScale = screenW.toFloat() / imgW
        val solved = bubbleRect(screenW, screenH, imgW, imgH, pageScale, 0.08f, 0.06f, 0.55f, 0.20f)
        val other = bubbleRect(screenW, screenH, imgW, imgH, pageScale, 0.10f, 0.55f, 0.60f, 0.68f)
        val bubbleSide = maxOf(
            (solved[2] - solved[0]) * screenW, (solved[3] - solved[1]) * screenH
        )
        val zoom = zoomFor(
            (solved[2] - solved[0]) * screenW, (solved[3] - solved[1]) * screenH, screenW, screenH
        )
        val drawScale = min(zoom, 2048f / bubbleSide)
        val side = (bubbleSide * drawScale).toInt().coerceAtLeast(1)

        val result = cropChain(
            screenW, screenH, imgW, imgH, pageScale, 0f, 0f,
            other, solved, drawScale, side, inset = 0,
        )

        assertTrue(kotlin.math.abs(result.cornerX) > 50f || kotlin.math.abs(result.cornerY) > 50f)
    }

    // endregion

    @Test
    fun `source ROI maps to the crop and back`() {
        val x = requireNotNull(BubbleZoomMath.sourceCropAxis(0.25f, 0.75f, 1600, 600f, 0))
        assertEquals(0f, x.destination(400f), 0.001f)
        assertEquals(600f, x.destination(1200f), 0.001f)
        assertEquals(800f, x.source(300f), 0.001f)
    }

    @Test
    fun `source crop supports different axes and a halo`() {
        val x = requireNotNull(BubbleZoomMath.sourceCropAxis(0.2f, 0.6f, 2000, 400f, 8))
        val y = requireNotNull(BubbleZoomMath.sourceCropAxis(0.5f, 0.75f, 3000, 600f, 8))
        assertEquals(8f, x.destination(400f), 0.001f)
        assertEquals(408f, x.destination(1200f), 0.001f)
        assertEquals(8f, y.destination(1500f), 0.001f)
        assertEquals(608f, y.destination(2250f), 0.001f)
    }

    @Test
    fun `tile shader coordinates meet at the source tile seam`() {
        val axis = requireNotNull(BubbleZoomMath.sourceCropAxis(0.45f, 0.60f, 4096, 600f, 0))
        val seam = axis.destination(2048f)
        assertTrue(seam > 0f && seam < 600f)
        assertEquals(2048f, axis.source(seam), 0.001f)
        // Same vertex equation as RenderPage.TILE_VS_MAIN.
        val leftEnd = axis.pixelsPerSourcePixel * (axis.tileOffset(0, 600) * 600 + 2048)
        val rightStart = axis.pixelsPerSourcePixel * axis.tileOffset(2048, 600) * 600
        assertEquals(seam, leftEnd, 0.001f)
        assertEquals(seam, rightStart, 0.001f)
        assertEquals(listOf(0, 1), Mipmap.tilesInRectIndices(4096, 1000, 2048, 2, 1,
            axis.source(0f), 0f, axis.source(600f), 1000f))
    }

    @Test
    fun `invalid source crops cannot issue a draw`() {
        assertEquals(null, BubbleZoomMath.sourceCropAxis(0.5f, 0.5f, 1000, 300f, 0))
        assertEquals(null, BubbleZoomMath.sourceCropAxis(-0.1f, 0.5f, 1000, 300f, 0))
        assertEquals(null, BubbleZoomMath.sourceCropAxis(0.1f, 0.5f, 1000, 0f, 0))
    }

    // region clampedBubbleTransform: the opening stays inside the safe rect

    @Test
    fun `a bubble already inside the safe rect keeps its scale and centre`() {
        // The wiring's no-chrome insets on a cover screen: 3% sides, 2% top and bottom.
        val t = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 1080f, viewportHeight = 2520f,
            insetLeft = 32.4f, insetTop = 50.4f, insetRight = 32.4f, insetBottom = 50.4f,
            bubbleLeft = 390f, bubbleTop = 1100f, bubbleWidth = 300f, bubbleHeight = 220f,
            targetScale = 2f,
        )
        assertEquals(2f, t.scale, 0.001f)
        assertEquals(540f, t.centerX, 0.001f)
        assertEquals(1210f, t.centerY, 0.001f)
    }

    @Test
    fun `a tall bubble is capped and settled above the bottom chrome`() {
        // The Dandadan shape: a tall balloon on a screen whose bottom chrome - navigation
        // bar plus the room past it - claims the bottom 400px. The fit scale is set by the
        // safe height, and the popup's bottom edge lands exactly on the safe rect's bottom.
        val t = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 1000f, viewportHeight = 2000f,
            insetLeft = 30f, insetTop = 100f, insetRight = 30f, insetBottom = 400f,
            bubbleLeft = 400f, bubbleTop = 100f, bubbleWidth = 200f, bubbleHeight = 1000f,
            targetScale = 3f,
        )
        assertEquals(1.5f, t.scale, 0.001f)
        assertEquals(500f, t.centerX, 0.001f)
        assertEquals(850f, t.centerY, 0.001f)
        assertEquals(1600f, t.centerY + 1000f * t.scale * 0.5f, 0.001f)
    }

    @Test
    fun `a bubble larger than the safe rect is centred at the fit scale, not an exception`() {
        // Wider and taller than the safe rect: the clamp intervals degenerate, which is
        // where a bare coerceIn would throw. The popup must still land fully inside.
        val t = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 1000f, viewportHeight = 2000f,
            insetLeft = 30f, insetTop = 100f, insetRight = 30f, insetBottom = 400f,
            bubbleLeft = -100f, bubbleTop = 100f, bubbleWidth = 1200f, bubbleHeight = 1800f,
            targetScale = 2f,
        )
        assertEquals(940f / 1200f, t.scale, 0.001f)
        val halfW = 1200f * t.scale * 0.5f
        val halfH = 1800f * t.scale * 0.5f
        assertTrue(t.centerX - halfW >= 30f - 0.01f)
        assertTrue(t.centerX + halfW <= 970f + 0.01f)
        assertTrue(t.centerY - halfH >= 100f - 0.01f)
        assertTrue(t.centerY + halfH <= 1600f + 0.01f)
        // Filled exactly across: the centre is the safe rect's own centre on that axis.
        assertEquals(500f, t.centerX, 0.001f)
    }

    @Test
    fun `an empty safe rect falls back to the viewport centre at the fit scale`() {
        // Chrome claiming the whole height: nothing to clamp into, so the popup centres on
        // the viewport at the smaller of the requested scale and the viewport fit.
        val t = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 1000f, viewportHeight = 2000f,
            insetLeft = 30f, insetTop = 1200f, insetRight = 30f, insetBottom = 900f,
            bubbleLeft = 100f, bubbleTop = 100f, bubbleWidth = 200f, bubbleHeight = 500f,
            targetScale = 3f,
        )
        assertEquals(3f, t.scale, 0.001f)
        assertEquals(500f, t.centerX, 0.001f)
        assertEquals(1000f, t.centerY, 0.001f)

        // And a viewport without a size opens the bubble where it sits, unthrown.
        val dead = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 0f, viewportHeight = 0f,
            insetLeft = 0f, insetTop = 0f, insetRight = 0f, insetBottom = 0f,
            bubbleLeft = 100f, bubbleTop = 100f, bubbleWidth = 200f, bubbleHeight = 500f,
            targetScale = 3f,
        )
        assertEquals(3f, dead.scale, 0.001f)
        assertEquals(200f, dead.centerX, 0.001f)
        assertEquals(350f, dead.centerY, 0.001f)
    }

    @Test
    fun `non-finite and negative insets count as none`() {
        // A NaN top inset must not poison the safe rect: the top falls back to the screen
        // edge, and the fit is set by the remaining safe height alone.
        val t = BubbleZoomMath.clampedBubbleTransform(
            viewportWidth = 1000f, viewportHeight = 2000f,
            insetLeft = -30f, insetTop = Float.NaN, insetRight = 30f, insetBottom = 400f,
            bubbleLeft = 400f, bubbleTop = 100f, bubbleWidth = 200f, bubbleHeight = 1000f,
            targetScale = 3f,
        )
        assertEquals(1.6f, t.scale, 0.001f)
        assertTrue(t.centerY - 1000f * t.scale * 0.5f >= -0.01f)
    }

    // endregion

}
