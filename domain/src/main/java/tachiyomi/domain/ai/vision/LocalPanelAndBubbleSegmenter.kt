package tachiyomi.domain.ai.vision

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin local panel gutter & enclosed speech-bubble segmenter.
 * Zero Android framework imports — runs deterministically on JVM unit tests
 * and offline FOSS builds alike.
 */
object LocalPanelAndBubbleSegmenter {

    private const val MAX_GRID_SIDE = 144

    /**
     * Splits a page into reading-order panels using recursive projection
     * profiles across bright (white/paper) and dark (black) gutters.
     */
    fun segmentPanels(
        pixels: IntArray,
        width: Int,
        height: Int,
        direction: ReadingOrderDirection,
    ): List<SegmentedRegion> {
        if (width < 12 || height < 12 || pixels.size < width * height) return emptyList()
        val grid = downsample(pixels, width, height, MAX_GRID_SIDE)
        val rects = mutableListOf<GridRect>()
        splitRecursive(grid, GridRect(0, 0, grid.w, grid.h), depth = 0, out = rects)
        if (rects.isEmpty()) return emptyList()

        val regions = rects.mapIndexed { idx, r ->
            SegmentedRegion(
                id = "panel-$idx",
                bounds = NormalizedBox(
                    left = (r.x0.toFloat() / grid.w).coerceIn(0f, 1f),
                    top = (r.y0.toFloat() / grid.h).coerceIn(0f, 1f),
                    right = (r.x1.toFloat() / grid.w).coerceIn(0f, 1f),
                    bottom = (r.y1.toFloat() / grid.h).coerceIn(0f, 1f),
                ),
                kind = RegionKind.PANEL,
            )
        }
        return SmartRegionNavigator.sortByReadingOrder(regions, direction)
    }

    /**
     * Detects bright low-chroma enclosed speech bubbles containing dark
     * lettering strokes and surrounded by darker art/borders on >= 2 sides.
     */
    fun detectSpeechBubbles(
        pixels: IntArray,
        width: Int,
        height: Int,
        direction: ReadingOrderDirection,
        maxBubbles: Int = 20,
    ): List<SegmentedRegion> {
        if (width < 24 || height < 24 || pixels.size < width * height) return emptyList()
        val grid = downsample(pixels, width, height, MAX_GRID_SIDE)
        val visited = BooleanArray(grid.w * grid.h)
        val found = mutableListOf<SegmentedRegion>()

        val step = 3
        for (y in 2 until grid.h - 2 step step) {
            for (x in 2 until grid.w - 2 step step) {
                val idx = y * grid.w + x
                if (visited[idx]) continue
                if (!isBrightLowChroma(grid.pixels[idx], minLuma = 205, maxChroma = 46)) continue
                val region = floodFillBubble(grid, x, y, visited, "bubble-${found.size}")
                if (region != null && found.none { overlapsSignificantly(it.bounds, region.bounds) }) {
                    found += region
                    if (found.size >= maxBubbles) {
                        return SmartRegionNavigator.sortByReadingOrder(found, direction)
                    }
                }
            }
        }
        return SmartRegionNavigator.sortByReadingOrder(found, direction)
    }

    /** Detects a single enclosed speech bubble containing normalized point ([normX], [normY]). */
    fun detectBubbleAtPoint(
        pixels: IntArray,
        width: Int,
        height: Int,
        normX: Float,
        normY: Float,
    ): SegmentedRegion? {
        if (width < 24 || height < 24 || pixels.size < width * height) return null
        if (!normX.isFinite() || !normY.isFinite() || normX !in 0f..1f || normY !in 0f..1f) return null
        val grid = downsample(pixels, width, height, MAX_GRID_SIDE)
        val cx = (normX * (grid.w - 1)).roundToInt().coerceIn(0, grid.w - 1)
        val cy = (normY * (grid.h - 1)).roundToInt().coerceIn(0, grid.h - 1)

        var seedX = -1
        var seedY = -1
        outer@ for (dy in -1..1) {
            for (dx in -1..1) {
                val nx = (cx + dx).coerceIn(0, grid.w - 1)
                val ny = (cy + dy).coerceIn(0, grid.h - 1)
                if (isBrightLowChroma(grid.pixels[ny * grid.w + nx], minLuma = 205, maxChroma = 46)) {
                    seedX = nx
                    seedY = ny
                    break@outer
                }
            }
        }
        if (seedX < 0 || seedY < 0) return null
        return floodFillBubble(grid, seedX, seedY, BooleanArray(grid.w * grid.h), "bubble-tap")
    }

    fun computeCropBounds(
        box: NormalizedBox,
        imageWidth: Int,
        imageHeight: Int,
        marginFraction: Float = 0.14f,
    ): PixelCropBounds {
        if (imageWidth <= 0 || imageHeight <= 0) return PixelCropBounds(0, 0, 0, 0)
        val safeMargin = if (marginFraction.isFinite()) marginFraction.coerceAtLeast(0f) else 0f

        val l = min(box.left, box.right).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
        val r = max(box.left, box.right).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: l
        val t = min(box.top, box.bottom).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f
        val b = max(box.top, box.bottom).takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: t

        val padX = (r - l).coerceAtLeast(0f) * safeMargin
        val padY = (b - t).coerceAtLeast(0f) * safeMargin

        val expLeft = floor((l - padX).coerceIn(0f, 1f) * imageWidth).toInt()
        val expTop = floor((t - padY).coerceIn(0f, 1f) * imageHeight).toInt()
        val expRight = ceil((r + padX).coerceIn(0f, 1f) * imageWidth).toInt()
        val expBottom = ceil((b + padY).coerceIn(0f, 1f) * imageHeight).toInt()

        val clampedLeft = expLeft.coerceIn(0, imageWidth - 1)
        val clampedTop = expTop.coerceIn(0, imageHeight - 1)
        val clampedRight = expRight.coerceIn(clampedLeft + 1, imageWidth)
        val clampedBottom = expBottom.coerceIn(clampedTop + 1, imageHeight)

        return PixelCropBounds(
            left = clampedLeft,
            top = clampedTop,
            width = clampedRight - clampedLeft,
            height = clampedBottom - clampedTop,
        )
    }

    private data class Grid(val w: Int, val h: Int, val pixels: IntArray)
    private data class GridRect(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val w: Int get() = x1 - x0
        val h: Int get() = y1 - y0
    }

    private fun downsample(pixels: IntArray, width: Int, height: Int, maxSide: Int): Grid {
        val longest = max(width, height)
        if (longest <= maxSide) return Grid(width, height, pixels)
        val scale = maxSide.toFloat() / longest.toFloat()
        val gw = (width * scale).roundToInt().coerceIn(12, maxSide)
        val gh = (height * scale).roundToInt().coerceIn(12, maxSide)
        val out = IntArray(gw * gh)
        for (y in 0 until gh) {
            val sy = ((y.toLong() * height) / gh).toInt().coerceIn(0, height - 1)
            val srcRow = sy * width
            val dstRow = y * gw
            for (x in 0 until gw) {
                val sx = ((x.toLong() * width) / gw).toInt().coerceIn(0, width - 1)
                out[dstRow + x] = pixels[srcRow + sx]
            }
        }
        return Grid(gw, gh, out)
    }

    private fun splitRecursive(grid: Grid, rect: GridRect, depth: Int, out: MutableList<GridRect>) {
        if (depth >= 4 || rect.w < 12 || rect.h < 12) {
            out += rect
            return
        }
        val minBand = max(2, min(rect.w, rect.h) / 36)
        val hCut = findBestHorizontalGutter(grid, rect, minBand)
        if (hCut != null) {
            val top = GridRect(rect.x0, rect.y0, rect.x1, hCut.first)
            val bottom = GridRect(rect.x0, hCut.second, rect.x1, rect.y1)
            if (top.h >= grid.h / 10 && bottom.h >= grid.h / 10) {
                splitRecursive(grid, top, depth + 1, out)
                splitRecursive(grid, bottom, depth + 1, out)
                return
            }
        }
        val vCut = findBestVerticalGutter(grid, rect, minBand)
        if (vCut != null) {
            val left = GridRect(rect.x0, rect.y0, vCut.first, rect.y1)
            val right = GridRect(vCut.second, rect.y0, rect.x1, rect.y1)
            if (left.w >= grid.w / 10 && right.w >= grid.w / 10) {
                splitRecursive(grid, left, depth + 1, out)
                splitRecursive(grid, right, depth + 1, out)
                return
            }
        }
        out += rect
    }

    private fun findBestHorizontalGutter(grid: Grid, rect: GridRect, minBand: Int): Pair<Int, Int>? {
        val margin = max(2, rect.h / 8)
        var runStart = -1
        var best: Pair<Int, Int>? = null
        var bestLen = 0
        for (y in rect.y0 + margin until rect.y1 - margin) {
            if (isUniformRow(grid, rect, y)) {
                if (runStart < 0) runStart = y
            } else if (runStart >= 0) {
                val len = y - runStart
                if (len >= minBand && len > bestLen) {
                    bestLen = len
                    best = runStart to y
                }
                runStart = -1
            }
        }
        if (runStart >= 0) {
            val len = (rect.y1 - margin) - runStart
            if (len >= minBand && len > bestLen) {
                best = runStart to (rect.y1 - margin)
            }
        }
        return best
    }

    private fun findBestVerticalGutter(grid: Grid, rect: GridRect, minBand: Int): Pair<Int, Int>? {
        val margin = max(2, rect.w / 8)
        var runStart = -1
        var best: Pair<Int, Int>? = null
        var bestLen = 0
        for (x in rect.x0 + margin until rect.x1 - margin) {
            if (isUniformCol(grid, rect, x)) {
                if (runStart < 0) runStart = x
            } else if (runStart >= 0) {
                val len = x - runStart
                if (len >= minBand && len > bestLen) {
                    bestLen = len
                    best = runStart to x
                }
                runStart = -1
            }
        }
        if (runStart >= 0) {
            val len = (rect.x1 - margin) - runStart
            if (len >= minBand && len > bestLen) {
                best = runStart to (rect.x1 - margin)
            }
        }
        return best
    }

    private fun isUniformRow(grid: Grid, rect: GridRect, y: Int): Boolean {
        val row = y * grid.w
        var brightCount = 0
        var darkCount = 0
        val count = rect.w
        for (x in rect.x0 until rect.x1) {
            val l = luma(grid.pixels[row + x])
            if (l >= 225) {
                brightCount++
            } else if (l <= 35) {
                darkCount++
            }
        }
        return brightCount >= count * 0.94f || darkCount >= count * 0.94f
    }

    private fun isUniformCol(grid: Grid, rect: GridRect, x: Int): Boolean {
        var brightCount = 0
        var darkCount = 0
        val count = rect.h
        for (y in rect.y0 until rect.y1) {
            val l = luma(grid.pixels[y * grid.w + x])
            if (l >= 225) {
                brightCount++
            } else if (l <= 35) {
                darkCount++
            }
        }
        return brightCount >= count * 0.94f || darkCount >= count * 0.94f
    }

    private fun floodFillBubble(
        grid: Grid,
        seedX: Int,
        seedY: Int,
        visited: BooleanArray,
        id: String,
    ): SegmentedRegion? {
        val queue = ArrayDeque<Int>()
        val seedIdx = seedY * grid.w + seedX
        visited[seedIdx] = true
        queue.add(seedIdx)

        var minX = seedX
        var maxX = seedX
        var minY = seedY
        var maxY = seedY
        var filled = 0
        var touchesEdges = 0
        val maxFill = (grid.w * grid.h * 0.28f).toInt()

        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % grid.w
            val y = idx / grid.w
            filled++
            if (filled > maxFill) return null

            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            if (x == 0 || x == grid.w - 1 || y == 0 || y == grid.h - 1) touchesEdges++

            fun tryVisit(nx: Int, ny: Int) {
                val n = ny * grid.w + nx
                if (!visited[n] && isBrightLowChroma(grid.pixels[n], minLuma = 192, maxChroma = 52)) {
                    visited[n] = true
                    queue.add(n)
                }
            }
            if (x > 0) tryVisit(x - 1, y)
            if (x + 1 < grid.w) tryVisit(x + 1, y)
            if (y > 0) tryVisit(x, y - 1)
            if (y + 1 < grid.h) tryVisit(x, y + 1)
        }

        val bw = maxX - minX + 1
        val bh = maxY - minY + 1
        val wFrac = bw.toFloat() / grid.w
        val hFrac = bh.toFloat() / grid.h
        val areaFrac = wFrac * hFrac
        if (wFrac < 0.055f || hFrac < 0.035f) return null
        if (wFrac > 0.68f || hFrac > 0.50f || areaFrac > 0.24f) return null
        if (touchesEdges > max(bw, bh) / 2) return null

        var darkCount = 0
        for (y in minY..maxY) {
            val row = y * grid.w
            for (x in minX..maxX) {
                if (luma(grid.pixels[row + x]) < 145) darkCount++
            }
        }
        val darkRatio = darkCount.toFloat() / (bw * bh).coerceAtLeast(1)
        if (darkRatio < 0.015f || darkRatio > 0.52f) return null

        var boundedSides = 0
        val topY = (minY - 2).coerceAtLeast(0)
        val botY = (maxY + 2).coerceAtMost(grid.h - 1)
        val leftX = (minX - 2).coerceAtLeast(0)
        val rightX = (maxX + 2).coerceAtMost(grid.w - 1)
        if ((minX..maxX).count { !isBrightLowChroma(grid.pixels[topY * grid.w + it], 200, 48) } >=
            bw * 0.25f
        ) {
            boundedSides++
        }
        if ((minX..maxX).count { !isBrightLowChroma(grid.pixels[botY * grid.w + it], 200, 48) } >=
            bw * 0.25f
        ) {
            boundedSides++
        }
        if ((minY..maxY).count { !isBrightLowChroma(grid.pixels[it * grid.w + leftX], 200, 48) } >=
            bh * 0.25f
        ) {
            boundedSides++
        }
        if ((minY..maxY).count { !isBrightLowChroma(grid.pixels[it * grid.w + rightX], 200, 48) } >=
            bh * 0.25f
        ) {
            boundedSides++
        }
        if (boundedSides < 2) return null

        return SegmentedRegion(
            id = id,
            bounds = NormalizedBox(
                left = (minX.toFloat() / grid.w).coerceIn(0f, 1f),
                top = (minY.toFloat() / grid.h).coerceIn(0f, 1f),
                right = ((maxX + 1).toFloat() / grid.w).coerceIn(0f, 1f),
                bottom = ((maxY + 1).toFloat() / grid.h).coerceIn(0f, 1f),
            ),
            kind = RegionKind.SPEECH_BUBBLE,
        )
    }

    private fun overlapsSignificantly(a: NormalizedBox, b: NormalizedBox): Boolean {
        val ix = (min(a.right, b.right) - max(a.left, b.left)).coerceAtLeast(0f)
        val iy = (min(a.bottom, b.bottom) - max(a.top, b.top)).coerceAtLeast(0f)
        val inter = ix * iy
        val minArea = min(a.width * a.height, b.width * b.height).coerceAtLeast(1e-6f)
        return inter / minArea > 0.55f
    }

    private fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 77 + g * 150 + b * 29) shr 8
    }

    private fun isBrightLowChroma(argb: Int, minLuma: Int, maxChroma: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val l = (r * 77 + g * 150 + b * 29) shr 8
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        return l >= minLuma && (hi - lo) <= maxChroma
    }
}

/**
 * Pure-Kotlin reading-order sorter and directional swipe navigator for panels
 * and speech bubbles.
 */
object SmartRegionNavigator {

    fun sortByReadingOrder(
        regions: List<SegmentedRegion>,
        direction: ReadingOrderDirection,
    ): List<SegmentedRegion> {
        val sorted = regions.sortedWith(
            compareBy<SegmentedRegion> { (it.bounds.top / 0.22f).toInt() }
                .thenBy { if (direction == ReadingOrderDirection.RTL) -it.bounds.centerX else it.bounds.centerX },
        )
        return sorted.mapIndexed { idx, region -> region.copy(readingOrderIndex = idx) }
    }

    fun findNextBySwipe(
        regions: List<SegmentedRegion>,
        activeIndex: Int,
        swipe: SwipeDirection,
        direction: ReadingOrderDirection,
    ): Int {
        if (regions.isEmpty()) return 0
        val current = regions.getOrNull(activeIndex) ?: return 0
        val candidates = regions.withIndex().filter { it.index != activeIndex }.filter { (_, r) ->
            val dx = r.bounds.centerX - current.bounds.centerX
            val dy = r.bounds.centerY - current.bounds.centerY
            when (swipe) {
                SwipeDirection.DOWN -> dy > 0.03f
                SwipeDirection.UP -> dy < -0.03f
                SwipeDirection.RIGHT -> dx > 0.03f
                SwipeDirection.LEFT -> dx < -0.03f
            }
        }
        val best = candidates.minByOrNull { (_, r) ->
            val dx = r.bounds.centerX - current.bounds.centerX
            val dy = r.bounds.centerY - current.bounds.centerY
            when (swipe) {
                SwipeDirection.UP, SwipeDirection.DOWN -> abs(dy) + abs(dx) * 1.4f
                SwipeDirection.LEFT, SwipeDirection.RIGHT -> abs(dx) + abs(dy) * 1.4f
            }
        }
        if (best != null) return best.index

        val forward = when (swipe) {
            SwipeDirection.DOWN -> true
            SwipeDirection.UP -> false
            SwipeDirection.LEFT -> direction == ReadingOrderDirection.RTL
            SwipeDirection.RIGHT -> direction != ReadingOrderDirection.RTL
        }
        return if (forward) {
            (activeIndex + 1).coerceAtMost(regions.lastIndex)
        } else {
            (activeIndex - 1).coerceAtLeast(0)
        }
    }
}
