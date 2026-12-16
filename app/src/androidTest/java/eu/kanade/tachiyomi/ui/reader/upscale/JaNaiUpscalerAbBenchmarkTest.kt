package eu.kanade.tachiyomi.ui.reader.upscale

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.platform.Fp16Conversions
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/**
 * Measurement-only instrumentation harness for Crosswalk #ljslqc / #eq68i1
 * on Firebase Test Lab Pixel 9 Pro Fold (comet, Android 16 / API 36).
 *
 * - No production app code or defaults modified.
 * - Part A: Shipped JaNai timings via production [JaNaiPageUpscaler.maybeUpscaleBytes]
 *   (B&W 1200p/1600p/1920p height tiers + Color SPAN_S DENOISE).
 * - Part B: Color A/B on the same fixed page set (comic_lowres 800x1230 + Dec 9 comic_big 1988x3057):
 *   (1) SPAN_S DENOISE, (2) SPAN_S DETAIL, (3) Real-ESRGAN animevideov3 (async/background-only),
 *   plus B&W MangaJaNai 1200p control on Dec 9 manga_page_original.jpg (784x1145).
 * - Saves lossless lettering & texture crops to external files `benchmarks/crops/`.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class JaNaiUpscalerAbBenchmarkTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val app: App
        get() = context.applicationContext as App

    private val upscaler: JaNaiPageUpscaler
        get() = app.graph.jaNaiPageUpscaler

    private val modelManager: JaNaiModelManager
        get() = app.graph.jaNaiModelManager

    private val deviceBudget: DevicePerformanceBudget
        get() = DevicePerformanceProfile.fromContext(context)

    private fun stagingDir(): File = File(context.cacheDir, "janai_ab").apply { mkdirs() }

    private fun benchmarksDir(): File = File(context.getExternalFilesDir(null), "benchmarks").apply { mkdirs() }

    private fun cropsDir(): File = File(benchmarksDir(), "crops").apply { mkdirs() }

    private fun ensureModelsInstalled() {
        val dstStage = stagingDir()
        val testAssets = InstrumentationRegistry.getInstrumentation().context.assets
        val assetNames = runCatching { testAssets.list("janai_ab").orEmpty() }.getOrDefault(emptyArray())
        for (name in assetNames) {
            val out = File(dstStage, name)
            if (!out.isFile) {
                testAssets.open("janai_ab/$name").use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            }
        }
        val extStage = File(context.getExternalFilesDir(null), "janai_ab")
        val dstDir = File(context.filesDir, JaNaiModelCatalog.MODELS_SUBDIR).apply { mkdirs() }
        for (variant in JaNaiModelVariant.entries) {
            val dst = File(dstDir, variant.fileName)
            if (!dst.isFile) {
                val src = File(dstStage, variant.fileName).takeIf { it.isFile }
                    ?: File(extStage, variant.fileName).takeIf { it.isFile }
                src?.copyTo(dst, overwrite = true)
            }
        }
    }

    @Test
    fun test01EnvironmentAndProviderProbe() {
        ensureModelsInstalled()
        val ctx = context
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        val pkg = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val providers = JaNaiExecutionProvider.detectAvailableProviders()
        val qnn = JaNaiExecutionProvider.probeQnnSupport(
            availableProviders = providers,
            nativeLibraryDir = ctx.applicationInfo.nativeLibraryDir,
        )
        val budget = deviceBudget

        val weightsObj = JSONObject()
        for (variant in JaNaiModelVariant.entries) {
            weightsObj.put(variant.name, modelManager.isModelInstalled(variant))
        }
        val esrganFile = File(stagingDir(), REALESRGAN_FILE)
        weightsObj.put("REALESRGAN_ANIMEVIDEOV3", esrganFile.isFile)

        // Probe actual runtime execution provider chosen by JaNaiExecutionProvider.createSession
        val env = OrtEnvironment.getEnvironment()
        val providerBackends = JSONObject()
        val modelsDir = File(ctx.filesDir, JaNaiModelCatalog.MODELS_SUBDIR)
        for (variant in listOf(
            JaNaiModelVariant.MANGA_1200P,
            JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE,
            JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DETAIL,
        )) {
            val f = File(modelsDir, variant.fileName)
            if (f.isFile) {
                val created = JaNaiExecutionProvider.createSession(
                    env = env,
                    modelFile = f,
                    variant = variant,
                    budget = budget,
                    nativeLibraryDir = ctx.applicationInfo.nativeLibraryDir,
                )
                providerBackends.put(variant.name, created.backend.name)
                created.session.close()
                created.options.close()
            }
        }
        if (esrganFile.isFile) {
            val created = JaNaiExecutionProvider.createSession(
                env = env,
                modelFile = esrganFile,
                variant = JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE,
                budget = budget,
                nativeLibraryDir = ctx.applicationInfo.nativeLibraryDir,
            )
            providerBackends.put("REALESRGAN_ANIMEVIDEOV3", created.backend.name)
            created.session.close()
            created.options.close()
        }

        val envJson = JSONObject()
            .put("timestampUtc", Instant.now().toString())
            .put("deviceManufacturer", Build.MANUFACTURER)
            .put("deviceModel", Build.MODEL)
            .put("deviceCodename", Build.DEVICE)
            .put("androidVersion", Build.VERSION.RELEASE)
            .put("sdkInt", Build.VERSION.SDK_INT)
            .put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
            .put("availableProcessors", Runtime.getRuntime().availableProcessors())
            .put("totalRamMiB", memInfo.totalMem / (1024 * 1024))
            .put("packageName", ctx.packageName)
            .put("versionName", pkg.versionName ?: "unknown")
            .put("versionCode", pkg.longVersionCode)
            .put("budgetTier", budget.tier.name)
            .put("budgetArtCnnTileSize", budget.artCnnTileSize)
            .put("onnxRuntimeProviders", JSONArray(providers.map { it.name }))
            .put("qnnProviderCompiledIn", qnn.providerCompiledIn)
            .put("qnnHtpAvailable", qnn.isAvailable)
            .put("qnnBackendLibPath", qnn.backendLibPath ?: JSONObject.NULL)
            .put("installedWeights", weightsObj)
            .put("resolvedSessionBackends", providerBackends)
            .put("thermalStatusAtStart", readThermalStatus(ctx))

        resultsRoot.put("environment", envJson)
        Log.i(TAG, "ENV: $envJson")
        assertTrue("SPAN_S DENOISE must be installed", modelManager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE))
        assertTrue("SPAN_S DETAIL must be installed", modelManager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DETAIL))
        assertTrue("MANGA_1200P must be installed", modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1200P))
        assertTrue("MANGA_1600P must be installed", modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1600P))
        assertTrue("MANGA_1920P must be installed", modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1920P))
        assertTrue("realesr-animevideov3_fp16.onnx must be staged", esrganFile.isFile)
    }

    @Test
    fun test02ShippedJaNaiTimingsEq68i1() {
        ensureModelsInstalled()
        val shippedResults = JSONArray()
        val budget = deviceBudget
        val staging = stagingDir()

        val mangaDec9File = File(staging, "manga_page_original.jpg")
        assertTrue("manga_page_original.jpg missing", mangaDec9File.isFile)
        val mangaDec9Bytes = mangaDec9File.readBytes()

        val comicLowresFile = File(staging, "comic_lowres.jpg")
        assertTrue("comic_lowres.jpg missing", comicLowresFile.isFile)
        val comicLowresBytes = comicLowresFile.readBytes()

        val bw1600Bytes = generateSyntheticBwMangaPng(width = 960, height = 1500)
        val bw1920Bytes = generateSyntheticBwMangaPng(width = 960, height = 1850)

        val cases = listOf(
            Triple("bw_1200p_dec9_manga", mangaDec9Bytes, true),
            Triple("bw_1600p_synthetic", bw1600Bytes, false),
            Triple("bw_1920p_synthetic", bw1920Bytes, false),
            Triple("color_span_s_denoise_shipped_800x1230", comicLowresBytes, false),
        )

        val env = OrtEnvironment.getEnvironment()
        val modelsDir = File(context.filesDir, JaNaiModelCatalog.MODELS_SUBDIR)

        for ((label, rawBytes, saveMangaCrops) in cases) {
            upscaler.release(waitForActiveRuns = true)
            System.gc()

            val cold = measureShippedPass(label, "cold", rawBytes, budget)
            val warm = measureShippedPass(label, "warm", rawBytes, budget)

            val variantName = cold.optString("variant")
            val variant = runCatching { JaNaiModelVariant.valueOf(variantName) }.getOrNull()
            val backend = if (variant != null) {
                val created = JaNaiExecutionProvider.createSession(
                    env = env,
                    modelFile = File(modelsDir, variant.fileName),
                    variant = variant,
                    budget = budget,
                    nativeLibraryDir = context.applicationInfo.nativeLibraryDir,
                )
                val b = created.backend.name
                created.session.close()
                created.options.close()
                b
            } else {
                "UNKNOWN"
            }

            if (saveMangaCrops && cold.optBoolean("upscaled")) {
                val origBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                val upOutcome = upscaler.maybeUpscaleBytes(
                    pageIdentity = null,
                    rawBytes = rawBytes,
                    budget = budget,
                    skipSynchronousPngEncode = true,
                )
                if (upOutcome is JaNaiUpscaleOutcome.Upscaled && upOutcome.rgbaPixels != null) {
                    val upBmp = Bitmap.createBitmap(
                        upOutcome.rgbaPixels,
                        upOutcome.outputWidth,
                        upOutcome.outputHeight,
                        Bitmap.Config.ARGB_8888,
                    )
                    saveCropPair("manga_bw_control", "original_bicubic", origBmp, scale = 1, targetScale = 2, fxL = 0.28f, fyL = 0.25f, fxT = 0.62f, fyT = 0.55f)
                    saveCropPair("manga_bw_control", "manga_1200p", upBmp, scale = 2, targetScale = 2, fxL = 0.28f, fyL = 0.25f, fxT = 0.62f, fyT = 0.55f)
                    upBmp.recycle()
                }
                origBmp.recycle()
            }

            val entry = JSONObject()
                .put("case", label)
                .put("executionProvider", backend)
                .put("cold", cold)
                .put("warm", warm)
            shippedResults.put(entry)
            Log.i(TAG, "SHIPPED[$label]: $entry")
        }

        upscaler.release(waitForActiveRuns = true)
        resultsRoot.put("shippedJaNaiTimings", shippedResults)
    }

    @Test
    fun test03ColorAbBenchmarkAndCrops() {
        ensureModelsInstalled()
        val abResults = JSONArray()
        val staging = stagingDir()
        val modelsDir = File(context.filesDir, JaNaiModelCatalog.MODELS_SUBDIR)

        val pages = listOf(
            Pair("comic_lowres_800x1230", File(staging, "comic_lowres.jpg")),
            Pair("comic_big_dec9_1988x3057", File(staging, "comic_page_original.webp")),
        )

        val variants = listOf(
            AbVariant(
                id = "span_s_denoise",
                modelFile = File(modelsDir, JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE.fileName),
                policyVariant = JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE,
                modelScale = 2,
                outputScale = 2,
                tileSize = 512,
                overlapPx = 16,
                backgroundOnly = false,
            ),
            AbVariant(
                id = "span_s_detail",
                modelFile = File(modelsDir, JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DETAIL.fileName),
                policyVariant = JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DETAIL,
                modelScale = 2,
                outputScale = 2,
                tileSize = 512,
                overlapPx = 16,
                backgroundOnly = false,
            ),
            AbVariant(
                id = "realesrgan_animevideov3_bg",
                modelFile = File(staging, REALESRGAN_FILE),
                policyVariant = JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE,
                modelScale = 4,
                outputScale = 2, // 4x tile downsampled 2x into 2x canvas for apples-to-apples comparison & mobile RAM safety
                tileSize = 256,
                overlapPx = 16,
                backgroundOnly = true,
            ),
        )

        // Save original bicubic reference crops once per page (exact Dec 9 coordinates: text 0.30,0.30; texture 0.56,0.26)
        for ((pageId, pageFile) in pages) {
            assertTrue("Missing page $pageId", pageFile.isFile)
            val origBmp = BitmapFactory.decodeFile(pageFile.absolutePath)
            saveCropPair(pageId, "original_bicubic", origBmp, scale = 1, targetScale = 2, fxL = 0.30f, fyL = 0.30f, fxT = 0.56f, fyT = 0.26f)
            origBmp.recycle()
        }

        val env = OrtEnvironment.getEnvironment()
        val budget = deviceBudget

        for (v in variants) {
            assertTrue("Missing model ${v.modelFile}", v.modelFile.isFile)
            for ((pageId, pageFile) in pages) {
                System.gc()
                val rawBytes = pageFile.readBytes()
                val srcBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                val srcW = srcBmp.width
                val srcH = srcBmp.height
                val srcPixels = IntArray(srcW * srcH)
                srcBmp.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
                srcBmp.recycle()

                // Cold pass: create fresh session + run inference
                val pssBeforeCold = Debug.getPss()
                val coldStop = AtomicBoolean(false)
                var peakPssCold = pssBeforeCold
                val coldSampler = startPssSampler(coldStop) { sample ->
                    if (sample > peakPssCold) peakPssCold = sample
                }

                val tInit0 = System.nanoTime()
                val created = JaNaiExecutionProvider.createSession(
                    env = env,
                    modelFile = v.modelFile,
                    variant = v.policyVariant,
                    budget = budget,
                    nativeLibraryDir = context.applicationInfo.nativeLibraryDir,
                )
                val sessionInitMs = (System.nanoTime() - tInit0) / 1_000_000L

                val tCold0 = System.nanoTime()
                val coldResult = runBlocking {
                    if (v.backgroundOnly) {
                        withContext(Dispatchers.Default) {
                            runTiledFp16(env, created.session, srcPixels, srcW, srcH, v.tileSize, v.overlapPx, v.modelScale, v.outputScale)
                        }
                    } else {
                        runTiledFp16(env, created.session, srcPixels, srcW, srcH, v.tileSize, v.overlapPx, v.modelScale, v.outputScale)
                    }
                }
                val coldInferMs = (System.nanoTime() - tCold0) / 1_000_000L
                val coldTotalMs = sessionInitMs + coldInferMs
                coldStop.set(true)
                coldSampler.join(500)

                // Save lettering & texture crops from the upscaled output
                val upBmp = Bitmap.createBitmap(
                    coldResult.pixels,
                    coldResult.width,
                    coldResult.height,
                    Bitmap.Config.ARGB_8888,
                )
                saveCropPair(pageId, v.id, upBmp, scale = v.outputScale, targetScale = 2, fxL = 0.30f, fyL = 0.30f, fxT = 0.56f, fyT = 0.26f)
                upBmp.recycle()

                // Warm pass: reuse the already-loaded session
                val pssBeforeWarm = Debug.getPss()
                val warmStop = AtomicBoolean(false)
                var peakPssWarm = pssBeforeWarm
                val warmSampler = startPssSampler(warmStop) { sample ->
                    if (sample > peakPssWarm) peakPssWarm = sample
                }
                val tWarm0 = System.nanoTime()
                runBlocking {
                    if (v.backgroundOnly) {
                        withContext(Dispatchers.Default) {
                            runTiledFp16(env, created.session, srcPixels, srcW, srcH, v.tileSize, v.overlapPx, v.modelScale, v.outputScale)
                        }
                    } else {
                        runTiledFp16(env, created.session, srcPixels, srcW, srcH, v.tileSize, v.overlapPx, v.modelScale, v.outputScale)
                    }
                }
                val warmInferMs = (System.nanoTime() - tWarm0) / 1_000_000L
                warmStop.set(true)
                warmSampler.join(500)

                val backendName = created.backend.name
                created.session.close()
                created.options.close()

                val rec = JSONObject()
                    .put("variant", v.id)
                    .put("page", pageId)
                    .put("backgroundOnly", v.backgroundOnly)
                    .put("sourceWidth", srcW)
                    .put("sourceHeight", srcH)
                    .put("outputWidth", coldResult.width)
                    .put("outputHeight", coldResult.height)
                    .put("modelScale", v.modelScale)
                    .put("outputScale", v.outputScale)
                    .put("tileSize", v.tileSize)
                    .put("overlapPx", v.overlapPx)
                    .put("tileCount", coldResult.tileCount)
                    .put("executionProvider", backendName)
                    .put("sessionInitMs", sessionInitMs)
                    .put("coldInferMs", coldInferMs)
                    .put("coldTotalMs", coldTotalMs)
                    .put("warmInferMs", warmInferMs)
                    .put("pssBeforeColdKiB", pssBeforeCold)
                    .put("peakPssColdKiB", peakPssCold)
                    .put("pssBeforeWarmKiB", pssBeforeWarm)
                    .put("peakPssWarmKiB", peakPssWarm)
                    .put("thermalStatus", readThermalStatus(context))
                abResults.put(rec)
                Log.i(TAG, "AB[${v.id}][$pageId]: $rec")
            }
        }

        resultsRoot.put("colorAb", abResults)
    }

    private fun measureShippedPass(
        label: String,
        phase: String,
        rawBytes: ByteArray,
        budget: DevicePerformanceBudget,
    ): JSONObject {
        val pssBefore = Debug.getPss()
        val stop = AtomicBoolean(false)
        var peakPss = pssBefore
        val sampler = startPssSampler(stop) { sample ->
            if (sample > peakPss) peakPss = sample
        }
        val t0 = System.nanoTime()
        val outcome = upscaler.maybeUpscaleBytes(
            pageIdentity = null,
            rawBytes = rawBytes,
            budget = budget,
            skipSynchronousPngEncode = true,
        )
        val wallMs = (System.nanoTime() - t0) / 1_000_000L
        stop.set(true)
        sampler.join(500)

        val obj = JSONObject()
            .put("phase", phase)
            .put("wallMs", wallMs)
            .put("pssBeforeKiB", pssBefore)
            .put("peakPssKiB", peakPss)
            .put("pssDeltaKiB", max(0L, peakPss - pssBefore))
            .put("thermalStatus", readThermalStatus(context))

        when (outcome) {
            is JaNaiUpscaleOutcome.Upscaled -> {
                obj.put("upscaled", true)
                    .put("variant", outcome.variant.name)
                    .put("elapsedMs", outcome.elapsedMs)
                    .put("sourceWidth", outcome.sourceWidth)
                    .put("sourceHeight", outcome.sourceHeight)
                    .put("outputWidth", outcome.outputWidth)
                    .put("outputHeight", outcome.outputHeight)
                    .put("tileCount", outcome.tileCount)
            }
            is JaNaiUpscaleOutcome.Skipped -> obj.put("upscaled", false).put("skipped", outcome.reason.name)
            is JaNaiUpscaleOutcome.MissingWeights -> obj.put("upscaled", false).put("missingWeights", outcome.variant?.name ?: "ANY")
            is JaNaiUpscaleOutcome.Failed -> obj.put("upscaled", false).put("failed", outcome.cause?.toString() ?: "unknown")
            JaNaiUpscaleOutcome.Cancelled -> obj.put("upscaled", false).put("cancelled", true)
        }
        Log.i(TAG, "SHIPPED_PASS[$label/$phase]: $obj")
        return obj
    }

    private data class AbVariant(
        val id: String,
        val modelFile: File,
        val policyVariant: JaNaiModelVariant,
        val modelScale: Int,
        val outputScale: Int,
        val tileSize: Int,
        val overlapPx: Int,
        val backgroundOnly: Boolean,
    )

    private data class TiledOutput(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val tileCount: Int,
    )

    private fun runTiledFp16(
        env: OrtEnvironment,
        session: OrtSession,
        srcPixels: IntArray,
        srcW: Int,
        srcH: Int,
        tileSize: Int,
        overlapPx: Int,
        modelScale: Int,
        outputScale: Int,
    ): TiledOutput {
        val dstW = srcW * outputScale
        val dstH = srcH * outputScale
        val dstPixels = IntArray(dstW * dstH)
        val inputName = session.inputNames.first()
        val step = (tileSize - overlapPx * 2).coerceAtLeast(64)
        var tileCount = 0

        var ty = 0
        while (ty < srcH) {
            val yEnd = min(ty + step, srcH)
            val padY0 = max(0, ty - overlapPx)
            val padY1 = min(srcH, yEnd + overlapPx)
            val tileH = padY1 - padY0

            var tx = 0
            while (tx < srcW) {
                val xEnd = min(tx + step, srcW)
                val padX0 = max(0, tx - overlapPx)
                val padX1 = min(srcW, xEnd + overlapPx)
                val tileW = padX1 - padX0

                val plane = tileW * tileH
                val inBuf = ByteBuffer.allocateDirect(plane * 3 * 2)
                    .order(ByteOrder.nativeOrder())
                    .asShortBuffer()
                for (y in 0 until tileH) {
                    val rowOff = (padY0 + y) * srcW + padX0
                    for (x in 0 until tileW) {
                        val px = srcPixels[rowOff + x]
                        val idx = y * tileW + x
                        inBuf.put(idx, Fp16Conversions.floatToFp16(((px ushr 16) and 0xFF) / 255f))
                        inBuf.put(plane + idx, Fp16Conversions.floatToFp16(((px ushr 8) and 0xFF) / 255f))
                        inBuf.put(2 * plane + idx, Fp16Conversions.floatToFp16((px and 0xFF) / 255f))
                    }
                }
                inBuf.rewind()

                val shape = longArrayOf(1L, 3L, tileH.toLong(), tileW.toLong())
                OnnxTensor.createTensor(env, inBuf, shape, ai.onnxruntime.OnnxJavaType.FLOAT16).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { result ->
                        val outTensor = result[0] as OnnxTensor
                        val outShort: ShortBuffer = outTensor.shortBuffer
                        val outTileW = tileW * modelScale
                        val outTileH = tileH * modelScale
                        val outPlane = outTileW * outTileH

                        val keepX0 = (tx - padX0) * outputScale
                        val keepY0 = (ty - padY0) * outputScale
                        val keepW = (xEnd - tx) * outputScale
                        val keepH = (yEnd - ty) * outputScale
                        val downRatio = modelScale / outputScale

                        for (oy in 0 until keepH) {
                            val dstRow = (ty * outputScale + oy) * dstW + (tx * outputScale)
                            val sy = (keepY0 + oy) * downRatio
                            for (ox in 0 until keepW) {
                                val sx = (keepX0 + ox) * downRatio
                                val argb = if (downRatio == 1) {
                                    val oIdx = sy * outTileW + sx
                                    val r = fp16ToByte(outShort.get(oIdx))
                                    val g = fp16ToByte(outShort.get(outPlane + oIdx))
                                    val b = fp16ToByte(outShort.get(2 * outPlane + oIdx))
                                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                                } else {
                                    // 2x2 box downsample from 4x model output to 2x canvas
                                    var rSum = 0
                                    var gSum = 0
                                    var bSum = 0
                                    for (dy in 0 until downRatio) {
                                        val rowBase = (sy + dy) * outTileW + sx
                                        for (dx in 0 until downRatio) {
                                            val oIdx = rowBase + dx
                                            rSum += fp16ToByte(outShort.get(oIdx))
                                            gSum += fp16ToByte(outShort.get(outPlane + oIdx))
                                            bSum += fp16ToByte(outShort.get(2 * outPlane + oIdx))
                                        }
                                    }
                                    val count = downRatio * downRatio
                                    (0xFF shl 24) or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                                }
                                dstPixels[dstRow + ox] = argb
                            }
                        }
                    }
                }
                tileCount++
                tx += step
            }
            ty += step
        }
        return TiledOutput(dstPixels, dstW, dstH, tileCount)
    }

    private fun fp16ToByte(h: Short): Int {
        val f = Fp16Conversions.fp16ToFloat(h)
        return (f.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
    }

    private fun saveCropPair(
        pageId: String,
        variantId: String,
        bmp: Bitmap,
        scale: Int,
        targetScale: Int,
        fxL: Float,
        fyL: Float,
        fxT: Float,
        fyT: Float,
    ) {
        val halfRatio = 0.12f
        saveSingleCrop(pageId, variantId, "lettering", bmp, fxL, fyL, halfRatio, scale, targetScale)
        saveSingleCrop(pageId, variantId, "texture", bmp, fxT, fyT, halfRatio, scale, targetScale)
    }

    private fun saveSingleCrop(
        pageId: String,
        variantId: String,
        cropKind: String,
        bmp: Bitmap,
        fx: Float,
        fy: Float,
        halfRatio: Float,
        scale: Int,
        targetScale: Int,
    ) {
        val w = bmp.width
        val h = bmp.height
        val half = max(48, (w * halfRatio).toInt())
        val cx = (w * fx).toInt()
        val cy = (h * fy).toInt()
        val x0 = (cx - half).coerceIn(0, max(0, w - 2))
        val y0 = (cy - half).coerceIn(0, max(0, h - 2))
        val cw = min(half * 2, w - x0)
        val ch = min(half * 2, h - y0)
        val crop = Bitmap.createBitmap(bmp, x0, y0, cw, ch)
        val finalBmp = if (scale < targetScale) {
            val factor = targetScale / scale
            Bitmap.createScaledBitmap(crop, cw * factor, ch * factor, true).also { crop.recycle() }
        } else {
            crop
        }
        val outFile = File(cropsDir(), "${pageId}__${variantId}__${cropKind}.png")
        FileOutputStream(outFile).use { fos ->
            finalBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        finalBmp.recycle()
    }

    private fun generateSyntheticBwMangaPng(width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Panels
        paint.color = Color.BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        canvas.drawRect(32f, 32f, width - 32f, height * 0.48f, paint)
        canvas.drawRect(32f, height * 0.51f, width - 32f, height - 32f, paint)
        // Screentone dot grid
        paint.style = Paint.Style.FILL
        paint.color = Color.DKGRAY
        var y = 60
        while (y < (height * 0.45f).toInt()) {
            var x = 60
            while (x < width - 60) {
                canvas.drawCircle(x.toFloat(), y.toFloat(), 2.2f, paint)
                x += 8
            }
            y += 8
        }
        // Speech bubble + lettering
        paint.color = Color.WHITE
        canvas.drawOval(width * 0.15f, height * 0.56f, width * 0.85f, height * 0.80f, paint)
        paint.color = Color.BLACK
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        canvas.drawOval(width * 0.15f, height * 0.56f, width * 0.85f, height * 0.80f, paint)
        paint.style = Paint.Style.FILL
        paint.textSize = 36f
        canvas.drawText("INKCURL JANAI BENCH", width * 0.22f, height * 0.68f, paint)
        canvas.drawText("${width}x${height} B&W TIER", width * 0.25f, height * 0.74f, paint)

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()
        return baos.toByteArray()
    }

    private fun startPssSampler(stop: AtomicBoolean, onSample: (Long) -> Unit): Thread =
        Thread {
            while (!stop.get()) {
                onSample(Debug.getPss())
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply { start() }

    private fun readThermalStatus(ctx: Context): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.currentThermalStatus ?: -1
        } else {
            -1
        }

    companion object {
        private const val TAG = "JaNaiUpscalerAB"
        private const val REALESRGAN_FILE = "realesr-animevideov3_fp16.onnx"
        private val resultsRoot = JSONObject()

        @JvmStatic
        @AfterClass
        fun exportResults() {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            val outDir = File(ctx.getExternalFilesDir(null), "benchmarks").apply { mkdirs() }
            val outFile = File(outDir, "upscaler-ab-results.json")
            outFile.writeText(resultsRoot.toString(2))
            Log.i(TAG, "EXPORTED: ${outFile.absolutePath} (${outFile.length()} bytes)")
        }
    }
}
