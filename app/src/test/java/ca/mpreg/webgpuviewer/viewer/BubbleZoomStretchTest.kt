package ca.mpreg.webgpuviewer.viewer

import ca.mpreg.webgpuviewer.renderer.Image
import ca.mpreg.webgpuviewer.renderer.Mipmap
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.SmartFitMath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.ceil
import kotlin.math.min

/**
 * Bubble Zoom on a Smart-fit-stretched page. Stretch slice 1 gated bubbles off there:
 * detection and the crop solved their geometry from the scalar page scale, while the draw
 * places the image with `scale * homeStretchY` - so a rect solved without the stretch
 * misplaces every bubble, and taps in the page's stretched-out lower reaches fall off the
 * scalar rect entirely.
 *
 * The fix passes the stretch through the same placement the draw uses
 * ([Image.placementRect] with scaleY = scale * stretch) at BubbleZoom's two rect solves.
 * These tests chain that placement with detect's tap mapping, overlay()'s rect solve and
 * the crop chain - drawCrop's [BubbleZoomMath.cropOffset] solve feeding renderPage's
 * stretched placement - the way production chains them, on the folded Razr geometry of
 * the Dandadan repro - and hold the old scalar solve up as the control, so the
 * assertions can tell the two apart.
 */
class BubbleZoomStretchTest {

    private val tileSize = 2048

    // The folded Razr cover screen, and a B/W manga page at fit-width on it.
    private val screenW = 1080
    private val screenH = 2520
    private val imgW = 1600
    private val imgH = 2400
    private val fitScale = screenW.toFloat() / imgW

    // Smart fit at the 80% fill target: fit-width across, stretched taller down.
    private val stretch = SmartFitMath.smartStretchY(imgW.toFloat(), imgH.toFloat(), screenW.toFloat(), screenH.toFloat(), 80)

    /** The image's rest rect on screen, as placementRect solves it - stretched or not. */
    private fun imageRect(stretched: Boolean): FloatArray {
        val scaleY = if (stretched) fitScale * stretch else fitScale
        return Image.placementRect(
            screenW, screenH, 0f, 0f, imgW, imgH, 0f, 0f, fitScale, scaleY, 0f, 0f
        )
    }

    /** overlay()'s solve: a bubble's image-normalised bounds through its image's rect. */
    private fun bubbleRect(imageRect: FloatArray, u0: Float, v0: Float, u1: Float, v1: Float): FloatArray =
        floatArrayOf(
            imageRect[0] + u0 * (imageRect[2] - imageRect[0]),
            imageRect[1] + v0 * (imageRect[3] - imageRect[1]),
            imageRect[0] + u1 * (imageRect[2] - imageRect[0]),
            imageRect[1] + v1 * (imageRect[3] - imageRect[1]),
        )

    /** detect()'s mapping: a screen tap back to image-normalised coordinates via a rect. */
    private fun tapToImage(rect: FloatArray, tapX: Float, tapY: Float): FloatArray = floatArrayOf(
        (tapX - rect[0]) / (rect[2] - rect[0]),
        (tapY - rect[1]) / (rect[3] - rect[1]),
    )

    @Test
    fun `smart fit really stretches this page`() {
        // The premise of every test below: at 80% on this geometry the stretch is real.
        assertTrue(stretch > 1.2f, "stretch was $stretch")
    }

    @Test
    fun `stretched placement stands taller than the scalar placement, at the same width`() {
        val scalar = imageRect(stretched = false)
        val stretched = imageRect(stretched = true)
        assertEquals(scalar[2] - scalar[0], stretched[2] - stretched[0], 1e-4f)
        assertEquals(
            (scalar[3] - scalar[1]) * stretch, stretched[3] - stretched[1], 1e-3f
        )
    }

    @Test
    fun `a stretch of one leaves the placement unchanged`() {
        // Every other fit, and every spread: the fix must be a no-op there.
        val scalar = Image.placementRect(
            screenW, screenH, 0f, 0f, imgW, imgH, 0f, 0f, fitScale, fitScale, 0f, 0f
        )
        val unit = Image.placementRect(
            screenW, screenH, 0f, 0f, imgW, imgH, 0f, 0f, fitScale, fitScale * 1f, 0f, 0f
        )
        assertTrue(scalar.contentEquals(unit))
    }

    @Test
    fun `a tap on the displayed bubble maps back to that bubble on a stretched page`() {
        // A balloon low on the page, where the stretch has moved things the most.
        val u0 = 0.10f
        val v0 = 0.78f
        val u1 = 0.55f
        val v1 = 0.90f
        val displayed = bubbleRect(imageRect(stretched = true), u0, v0, u1, v1)
        val tapX = (displayed[0] + displayed[2]) / 2
        val tapY = (displayed[1] + displayed[3]) / 2

        // Through the stretched rect - what detect now solves - the tap lands back on the
        // bubble's centre, in image coordinates.
        val hit = tapToImage(imageRect(stretched = true), tapX, tapY)
        assertEquals((u0 + u1) / 2, hit[0], 1e-3f)
        assertEquals((v0 + v1) / 2, hit[1], 1e-3f)

        // The control: through the old scalar rect the same tap reads as a different,
        // higher bubble - the wrong region the slice-1 gate was protecting the crop from.
        val wrong = tapToImage(imageRect(stretched = false), tapX, tapY)
        assertTrue(
            kotlin.math.abs(wrong[1] - (v0 + v1) / 2) > 0.05f,
            "scalar solve read v=${wrong[1]} for a bubble centred at v=${(v0 + v1) / 2}",
        )
    }

    @Test
    fun `a tap in the stretched-out lower page still lands on the image`() {
        // The displayed page runs to 90% of the screen height; the scalar rect ends at
        // about 82%. A tap between them is on the page as drawn, and off the page as the
        // old solve had it - imageAt returned null and no bubble could ever engage there.
        val stretched = imageRect(stretched = true)
        val scalar = imageRect(stretched = false)
        val tapY = 0.86f
        assertTrue(tapY >= stretched[1] && tapY < stretched[3])
        assertFalse(tapY >= scalar[1] && tapY < scalar[3])
    }

    @Test
    fun `the crop chain draws the bubble's tiles on a stretched page`() {
        // The restored crop chain, chained as production chains it: drawCrop solves the
        // offset from the bubble's screen rect - itself solved from the stretched rest
        // placement - via cropOffset, then renderPage's forEachPlacedImage places the
        // image at that offset with the stretch riding in its Y scale. Relative to the
        // stretched rest placement, the crop placement is therefore that same placement
        // scaled by the draw scale on both axes alike, which is all the scalar offset
        // solve ever assumed.
        val u0 = 0.10f
        val v0 = 0.30f
        val u1 = 0.55f
        val v1 = 0.42f
        val rect = bubbleRect(imageRect(stretched = true), u0, v0, u1, v1)
        val bubbleW = (rect[2] - rect[0]) * screenW
        val bubbleH = (rect[3] - rect[1]) * screenH
        // overlay()'s zoom and enlarge()'s direct-draw scale, as in BubbleZoomFixTest.
        val zoom = min(3.2f, min(0.9f * screenW / bubbleW, 0.62f * screenH / bubbleH))
        val bubbleSide = maxOf(bubbleW, bubbleH)
        val scale = min(zoom, 2048f / bubbleSide)
        val side = ceil(bubbleSide * scale).toInt()

        // drawCrop's solve: page at the origin, no renderer offsets, no inset - and the
        // Y offset solved against the Y axis's own rest scale, fitScale * stretch.
        val dx = BubbleZoomMath.cropOffset(rect[0] * screenW, screenW, 0f, 0f, fitScale, scale, side, 0)
        val dy = BubbleZoomMath.cropOffset(rect[1] * screenH, screenH, 0f, 0f, fitScale * stretch, scale, side, 0)

        // forEachPlacedImage for a single image (imgScale 1, no spread offset): the crop
        // target gets the page at the solved offset, stretched on Y like the rest draw.
        val placeScale = fitScale * scale
        val crop = Image.placementRect(
            side, side, 0f, 0f, imgW, imgH, dx, dy, placeScale, placeScale * stretch, 0f, 0f
        )
        val rest = imageRect(stretched = true)

        // The bubble's top-left corner lands at the target's origin on both axes.
        val iu = (rect[0] - rest[0]) / (rest[2] - rest[0])
        val iv = (rect[1] - rest[1]) / (rest[3] - rest[1])
        val cornerX = (crop[0] + iu * (crop[2] - crop[0])) * side
        val cornerY = (crop[1] + iv * (crop[3] - crop[1])) * side
        assertEquals(0f, cornerX, 2f)
        assertEquals(0f, cornerY, 2f)

        // And the part of the scan the crop target shows is the bubble's own tiles.
        val cu0 = ((0f - crop[0]) / (crop[2] - crop[0])).coerceIn(0f, 1f)
        val cu1 = ((1f - crop[0]) / (crop[2] - crop[0])).coerceIn(0f, 1f)
        val cv0 = ((0f - crop[1]) / (crop[3] - crop[1])).coerceIn(0f, 1f)
        val cv1 = ((1f - crop[1]) / (crop[3] - crop[1])).coerceIn(0f, 1f)
        val tiles = Mipmap.tilesInRectIndices(
            imgW, imgH, tileSize,
            ceil(imgW.toFloat() / tileSize).toInt(), ceil(imgH.toFloat() / tileSize).toInt(),
            cu0 * imgW, cv0 * imgH, cu1 * imgW, cv1 * imgH,
        )
        assertTrue(tiles.isNotEmpty())
        val centreTile = ((v0 + v1) / 2 * imgH).toInt() / tileSize *
            ceil(imgW.toFloat() / tileSize).toInt() + ((u0 + u1) / 2 * imgW).toInt() / tileSize
        assertTrue(tiles.contains(centreTile))
    }
}
