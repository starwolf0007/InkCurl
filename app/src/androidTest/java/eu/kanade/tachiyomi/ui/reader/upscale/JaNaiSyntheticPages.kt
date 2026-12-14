package eu.kanade.tachiyomi.ui.reader.upscale

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Deterministic synthetic pages for the JaNai device benchmark.
 *
 * Pages are generated in-code from fixed seeds — no external assets and no
 * copyrighted content — so a Razr Fold run and a TCL tablet run upscale
 * byte-identical inputs and their timings are comparable.
 */
internal object JaNaiSyntheticPages {

    /**
     * A grayscale manga-like page: white paper, black panel borders, rows of
     * short "text" strokes and a screentone dot field. [pageMarker] shifts a
     * black bar so sustained-run pages differ slightly from each other while
     * keeping identical dimensions and near-identical ink coverage.
     */
    fun mangaPagePng(width: Int, height: Int, seed: Long = 42L, pageMarker: Int = 0): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val random = Random(seed)
            val ink = Paint().apply {
                color = Color.BLACK
                style = Paint.Style.FILL
            }
            val border = Paint().apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = (width / 200f).coerceAtLeast(2f)
            }

            // Panel grid: 2 columns x 3 rows.
            val cols = 2
            val rows = 3
            val margin = width * 0.05f
            val gutter = width * 0.03f
            val panelW = (width - margin * 2 - gutter * (cols - 1)) / cols
            val panelH = (height - margin * 2 - gutter * (rows - 1)) / rows
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    val left = margin + col * (panelW + gutter)
                    val top = margin + row * (panelH + gutter)
                    canvas.drawRect(left, top, left + panelW, top + panelH, border)
                    if ((row + col) % 2 == 0) {
                        drawTextBlock(canvas, ink, random, left, top, panelW, panelH)
                    } else {
                        drawScreentone(canvas, ink, random, left, top, panelW, panelH)
                    }
                }
            }

            // Page marker bar (varies sustained-run pages without changing size).
            val barY = margin + (pageMarker * 37 % (height / 2).coerceAtLeast(1))
            canvas.drawRect(margin, barY, margin + width * 0.2f, barY + height * 0.01f, ink)

            return bitmap.toPngBytes()
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * A saturated color page (comic/illustration-like). Well over the policy's
     * 1.5% chroma threshold, so [JaNaiUpscalePolicy] routes it to the color
     * SPAN_S model rather than a grayscale MangaJaNai variant.
     */
    fun colorPagePng(width: Int, height: Int, seed: Long = 7L): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val random = Random(seed)
            val paint = Paint().apply { style = Paint.Style.FILL }
            val palette = intArrayOf(
                Color.rgb(198, 42, 32),
                Color.rgb(28, 110, 198),
                Color.rgb(240, 178, 28),
                Color.rgb(38, 160, 92),
                Color.rgb(140, 60, 190),
                Color.rgb(232, 110, 40),
            )
            // Saturated vertical bands.
            val bandH = height / palette.size.toFloat()
            palette.forEachIndexed { index, color ->
                paint.color = color
                canvas.drawRect(0f, index * bandH, width.toFloat(), (index + 1) * bandH, paint)
            }
            // Contrasting shapes on top.
            repeat(24) {
                paint.color = palette[random.nextInt(palette.size)]
                val cx = random.nextFloat() * width
                val cy = random.nextFloat() * height
                val r = (0.03f + random.nextFloat() * 0.08f) * width
                canvas.drawCircle(cx, cy, r, paint)
            }
            // Dark outline strokes for line-art-like high frequencies.
            paint.color = Color.rgb(24, 24, 24)
            repeat(12) {
                val y = random.nextFloat() * height
                canvas.drawRect(0f, y, width.toFloat(), y + height * 0.004f, paint)
            }
            return bitmap.toPngBytes()
        } finally {
            bitmap.recycle()
        }
    }

    /** A real 1x1 transparent GIF89a — enough for the format guard to classify it as animated. */
    fun tinyGifBytes(): ByteArray = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, // "GIF89a"
        0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x21, 0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00,
        0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
        0x02, 0x02, 0x44, 0x01, 0x00, 0x3B,
    )

    private fun drawTextBlock(
        canvas: Canvas,
        ink: Paint,
        random: Random,
        left: Float,
        top: Float,
        panelW: Float,
        panelH: Float,
    ) {
        val lineH = panelH * 0.09f
        val innerLeft = left + panelW * 0.08f
        val innerRight = left + panelW * (0.55f + random.nextFloat() * 0.35f)
        var y = top + panelH * 0.1f
        while (y < top + panelH * 0.9f) {
            var x = innerLeft
            while (x < innerRight) {
                val wordW = panelW * (0.04f + random.nextFloat() * 0.07f)
                canvas.drawRect(x, y, minOf(x + wordW, innerRight), y + lineH * 0.55f, ink)
                x += wordW + panelW * 0.03f
            }
            y += lineH
        }
    }

    private fun drawScreentone(
        canvas: Canvas,
        ink: Paint,
        random: Random,
        left: Float,
        top: Float,
        panelW: Float,
        panelH: Float,
    ) {
        val step = panelW * 0.045f
        val radius = step * (0.16f + random.nextFloat() * 0.1f)
        var y = top + step
        while (y < top + panelH - step * 0.5f) {
            var x = left + step
            while (x < left + panelW - step * 0.5f) {
                canvas.drawCircle(x, y, radius, ink)
                x += step
            }
            y += step
        }
    }

    private fun Bitmap.toPngBytes(): ByteArray {
        val out = ByteArrayOutputStream(width * height / 2)
        check(compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encode failed for ${width}x$height" }
        return out.toByteArray()
    }
}
