package eu.kanade.tachiyomi.ui.reader.upscale

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * Spike implementation of on-device 2x page-level upscaling using ONNX Runtime Android
 * (supports both MangaJaNai 2x ESRGAN and IllustrationJaNai-DeJPEG 2x FDAT M through one runtime).
 *
 * Open-weight `.onnx` files are loaded on-demand from `filesDir/models/janai/<fileName>`.
 * If weights are absent or a page is above the conditional resolution cutoff, the original
 * stream is returned untouched with zero crash and zero extra allocation.
 */
object JaNaiPageUpscaler {

    private const val MODELS_SUBDIR = "models/janai"

    private val sessionLock = Any()
    private var cachedVariant: JaNaiModelVariant? = null
    private var cachedSession: OrtSession? = null

    fun modelFileFor(context: Context, variant: JaNaiModelVariant): File {
        return File(File(context.filesDir, MODELS_SUBDIR), variant.fileName)
    }

    /**
     * Reads [input] and, when eligible and model weights are present locally, returns a
     * PNG-encoded 2x upscaled stream ready for WebGPU `ImageDecoder.open(...)`.
     * Always falls back cleanly to the original bytes on skip, missing weights, or error.
     */
    fun maybeUpscaleStream(
        context: Context,
        input: InputStream,
        budget: DevicePerformanceBudget,
    ): InputStream {
        val rawBytes = input.readBytes()
        if (rawBytes.isEmpty()) return ByteArrayInputStream(rawBytes)

        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: return ByteArrayInputStream(rawBytes)

        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val isGrayscale = JaNaiUpscalePolicy.isGrayscaleArgb(pixels, width, height)
            when (val decision = JaNaiUpscalePolicy.evaluatePage(width, height, isGrayscale, budget)) {
                is JaNaiUpscaleDecision.Skip -> {
                    logcat(LogPriority.DEBUG) {
                        "JaNai skip ${width}x${height} (gray=$isGrayscale): ${decision.reason}"
                    }
                    ByteArrayInputStream(rawBytes)
                }

                is JaNaiUpscaleDecision.Upscale -> {
                    val modelFile = modelFileFor(context, decision.variant)
                    if (!modelFile.exists() || modelFile.length() == 0L) {
                        logcat(LogPriority.INFO) {
                            "JaNai model ${decision.variant.fileName} not installed at ${modelFile.absolutePath}; passing original page"
                        }
                        return ByteArrayInputStream(rawBytes)
                    }

                    val startMs = SystemClock.elapsedRealtime()
                    val upscaled = upscaleTiled(
                        modelFile = modelFile,
                        variant = decision.variant,
                        srcPixels = pixels,
                        width = width,
                        height = height,
                        tileSize = decision.tileSize,
                        overlap = decision.overlapPx,
                    )
                    val elapsedMs = SystemClock.elapsedRealtime() - startMs
                    logcat(LogPriority.INFO) {
                        "JaNai 2x ${decision.variant.name} ${width}x${height} -> ${upscaled.width}x${upscaled.height} " +
                            "(${decision.tileCount} tiles @ ${decision.tileSize}px) in ${elapsedMs}ms"
                    }

                    val out = ByteArrayOutputStream(rawBytes.size * 2)
                    try {
                        upscaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } finally {
                        upscaled.recycle()
                    }
                    ByteArrayInputStream(out.toByteArray())
                }
            }
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "JaNai upscale failed; falling back to original page" }
            ByteArrayInputStream(rawBytes)
        } finally {
            bitmap.recycle()
        }
    }

    private fun getOrCreateSession(modelFile: File, variant: JaNaiModelVariant): OrtSession {
        synchronized(sessionLock) {
            if (cachedVariant == variant && cachedSession != null) {
                return cachedSession!!
            }
            cachedSession?.close()
            cachedSession = null
            cachedVariant = null

            val env = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                runCatching { addNnapi() }
            }
            val session = env.createSession(modelFile.absolutePath, options)
            cachedVariant = variant
            cachedSession = session
            return session
        }
    }

    private fun upscaleTiled(
        modelFile: File,
        variant: JaNaiModelVariant,
        srcPixels: IntArray,
        width: Int,
        height: Int,
        tileSize: Int,
        overlap: Int,
    ): Bitmap {
        val scale = JaNaiUpscalePolicy.SCALE_FACTOR
        val outWidth = width * scale
        val outHeight = height * scale
        val outPixels = IntArray(outWidth * outHeight)

        val env = OrtEnvironment.getEnvironment()
        val session = getOrCreateSession(modelFile, variant)
        val inputName = session.inputNames.first()
        val step = (tileSize - overlap * 2).coerceAtLeast(64)

        var y = 0
        while (y < height) {
            val tileTop = (y - overlap).coerceAtLeast(0)
            val tileBottom = min(y + step + overlap, height)
            val tileH = tileBottom - tileTop

            var x = 0
            while (x < width) {
                val tileLeft = (x - overlap).coerceAtLeast(0)
                val tileRight = min(x + step + overlap, width)
                val tileW = tileRight - tileLeft

                val inputData = FloatArray(3 * tileW * tileH)
                val planeSize = tileW * tileH
                for (ty in 0 until tileH) {
                    val srcRow = (tileTop + ty) * width + tileLeft
                    val dstRow = ty * tileW
                    for (tx in 0 until tileW) {
                        val argb = srcPixels[srcRow + tx]
                        val idx = dstRow + tx
                        inputData[idx] = ((argb ushr 16) and 0xFF) / 255f
                        inputData[planeSize + idx] = ((argb ushr 8) and 0xFF) / 255f
                        inputData[planeSize * 2 + idx] = (argb and 0xFF) / 255f
                    }
                }

                val shape = longArrayOf(1L, 3L, tileH.toLong(), tileW.toLong())
                OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val outBuf = outTensor.floatBuffer
                        val outTileW = tileW * scale
                        val outTileH = tileH * scale
                        val outPlane = outTileW * outTileH

                        val validLeft = (x - tileLeft) * scale
                        val validTop = (y - tileTop) * scale
                        val validRight = (min(x + step, width) - tileLeft) * scale
                        val validBottom = (min(y + step, height) - tileTop) * scale

                        for (oy in validTop until validBottom) {
                            val globalY = tileTop * scale + oy
                            val dstRow = globalY * outWidth
                            val srcRow = oy * outTileW
                            for (ox in validLeft until validRight) {
                                val globalX = tileLeft * scale + ox
                                val idx = srcRow + ox
                                val r = (outBuf.get(idx).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                                val g = (outBuf.get(outPlane + idx).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                                val b = (outBuf.get(outPlane * 2 + idx).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                                outPixels[dstRow + globalX] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                            }
                        }
                    }
                }

                x += step
            }
            y += step
        }

        return Bitmap.createBitmap(outPixels, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    fun release() {
        synchronized(sessionLock) {
            cachedSession?.close()
            cachedSession = null
            cachedVariant = null
        }
    }
}
