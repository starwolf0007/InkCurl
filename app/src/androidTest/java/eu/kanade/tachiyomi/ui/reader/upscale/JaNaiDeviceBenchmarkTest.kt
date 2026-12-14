package eu.kanade.tachiyomi.ui.reader.upscale

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceProfile
import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * InkCurl Performance Lab — Phase 3 (Crosswalk #eq68i1): on-device JaNai /
 * ONNX Runtime 1.32 performance measurements for the Motorola Razr Fold and
 * the 6 GB TCL tablets.
 *
 * Runs the REAL production path: the app's own [JaNaiPageUpscaler] singleton
 * from the Metro graph, real model weights from `filesDir/models/janai`, real
 * ORT sessions. Synthetic pages are generated in-code (see
 * [JaNaiSyntheticPages]) so both devices upscale byte-identical inputs.
 *
 * What is recorded per run: production-reported `elapsedMs` (measured inside
 * `maybeUpscaleBytes`), wall-clock ms, tile size/count, model variant, and
 * process PSS (sampled for a peak). Memory uses [Debug.getPss] because it is
 * the whole-process number `dumpsys meminfo` reports and includes the ONNX
 * Runtime native arenas, which dominate JaNai's footprint — the Java heap
 * alone would miss them.
 *
 * Results are exported as JSON by [exportResults] to
 * `getExternalFilesDir(null)/benchmarks/janai-benchmark-results.json`
 * (`/sdcard/Android/data/<app>/files/benchmarks/...`, pullable with plain
 * `adb pull`) and mirrored into internal storage as a backup.
 *
 * This class only MEASURES. It never enables the reader preference and never
 * touches production code; the upscaler is called directly, exactly as
 * `WebGpuViewer` calls it when the JaNai toggle is on.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class JaNaiDeviceBenchmarkTest {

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

    // ------------------------------------------------------------------
    // 01 — environment inventory (always runs, weights or not)
    // ------------------------------------------------------------------

    @Test
    fun `01 environment and weights inventory`() {
        val ctx = context
        val activityManager = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val packageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val providers = JaNaiExecutionProvider.detectAvailableProviders()
        val qnn = JaNaiExecutionProvider.probeQnnSupport(
            availableProviders = providers,
            nativeLibraryDir = ctx.applicationInfo.nativeLibraryDir,
        )
        val budget = deviceBudget

        val weights = JSONObject()
        for (variant in JaNaiModelVariant.entries) {
            weights.put(variant.name, modelManager.isModelInstalled(variant))
        }

        root().put(
            "environment",
            JSONObject()
                .put("deviceManufacturer", Build.MANUFACTURER)
                .put("deviceModel", Build.MODEL)
                .put("deviceCodename", Build.DEVICE)
                .put("androidVersion", Build.VERSION.RELEASE)
                .put("sdkInt", Build.VERSION.SDK_INT)
                .put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
                .put("totalRamMiB", memInfo.totalMem / (1024 * 1024))
                .put("packageName", ctx.packageName)
                .put("versionName", packageInfo.versionName ?: "unknown")
                .put("versionCode", packageInfo.longVersionCode)
                .put(
                    "productionBudget",
                    JSONObject()
                        .put("tier", budget.tier.name)
                        .put("artCnnTileSize", budget.artCnnTileSize)
                        .put("preloadAhead", budget.preloadAhead)
                        .put("preloadBehind", budget.preloadBehind)
                        .put("decodedCacheCap", budget.decodedCacheCap)
                        .put("allowPageLevelNeuralBake", budget.allowPageLevelNeuralBake),
                )
                .put("onnxRuntimeProviders", JSONArray(providers.map { it.name }))
                .put("qnnHtpAvailable", qnn.isAvailable)
                .put("thermalStatusAtStart", thermalStatus(ctx))
                .put("weightsInstalled", weights)
                .put("hasAnyInstalledModel", modelManager.hasAnyInstalledModel()),
        )
        Log.i(TAG, "Environment recorded: ${Build.MANUFACTURER} ${Build.MODEL}, budget=$budget")
    }

    // ------------------------------------------------------------------
    // 02/03 — fallback behaviour (always runs, no weights needed)
    // ------------------------------------------------------------------

    @Test(timeout = 120_000)
    fun `02 fallback when weights are missing passes the original page through`() {
        // Deterministic missing-weights path: a lookup that reports no models.
        // The codec/runtime stubs throw if touched, proving the fallback is
        // decided before any decode or ORT work happens (production order:
        // format guard -> weights check -> decode -> session).
        val stubUpscaler = JaNaiPageUpscaler(
            modelLookup = NoWeightsLookup,
            upscaledPageCache = null,
            coordinator = null,
            bitmapCodec = FailIfCalledCodec,
            ortRuntime = FailIfCalledRuntime,
        )
        val page = JaNaiSyntheticPages.mangaPagePng(width = 800, height = 1200)
        val budget = deviceBudget

        val outcome = stubUpscaler.maybeUpscaleBytes(
            pageIdentity = null,
            rawBytes = page,
            budget = budget,
        )
        assertTrue(
            "Expected MissingWeights, got $outcome",
            outcome is JaNaiUpscaleOutcome.MissingWeights,
        )

        val streamResult = stubUpscaler.maybeUpscaleStream(
            pageIdentity = null,
            input = ByteArrayInputStream(page),
            budget = budget,
        )
        val passthrough = streamResult.stream.readBytes()
        assertTrue(
            "Fallback stream must return the original page bytes untouched",
            passthrough.contentEquals(page),
        )

        addRun(
            JSONObject()
                .put("name", "fallback_missing_weights")
                .put("outcome", "MissingWeights")
                .put("fallbackEngaged", true)
                .put("streamPassthroughIdentical", true)
                .put("page", pageJson("manga", 800, 1200, page.size)),
        )
    }

    @Test(timeout = 120_000)
    fun `03 fallback skips animated pages before any upscale work`() {
        val gif = JaNaiSyntheticPages.tinyGifBytes()
        val result = upscaler.maybeUpscaleStream(
            pageIdentity = null,
            input = ByteArrayInputStream(gif),
            budget = deviceBudget,
        )
        val outcome = result.outcome
        assertTrue("Expected Skipped, got $outcome", outcome is JaNaiUpscaleOutcome.Skipped)
        assertEquals(
            JaNaiUpscaleSkipReason.ANIMATED_IMAGE,
            (outcome as JaNaiUpscaleOutcome.Skipped).reason,
        )
        assertTrue(
            "Animated page must pass through byte-identical",
            result.stream.readBytes().contentEquals(gif),
        )
        addRun(
            JSONObject()
                .put("name", "fallback_animated_gif")
                .put("outcome", "Skipped")
                .put("skipReason", JaNaiUpscaleSkipReason.ANIMATED_IMAGE.name)
                .put("fallbackEngaged", true)
                .put("streamPassthroughIdentical", true),
        )
    }

    // ------------------------------------------------------------------
    // 04 — policy eligibility boundaries (needs the B&W pack)
    // ------------------------------------------------------------------

    @Test(timeout = 300_000)
    fun `04 policy boundaries skip high-res and upscale just under the caps`() {
        assumeTrue(
            "JaNai B&W weights not installed in this build; skipping boundary tests",
            modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1200P),
        )
        val budget = deviceBudget

        // Width cap: >= 1200 px wide is ALREADY_HIGH_RES even at low pixel count.
        val widthCapped = JaNaiSyntheticPages.mangaPagePng(width = 1200, height = 800, seed = 11L)
        val widthOutcome = measure(upscaler, widthCapped, budget)
        recordRun("boundary_width_1200x800", "manga", 1200, 800, widthCapped.size, budget, widthOutcome)
        assertTrue(
            "1200px-wide page must be skipped, got ${widthOutcome.outcome}",
            widthOutcome.outcome is JaNaiUpscaleOutcome.Skipped &&
                (widthOutcome.outcome as JaNaiUpscaleOutcome.Skipped).reason ==
                JaNaiUpscaleSkipReason.ALREADY_HIGH_RES,
        )

        // Pixel cap: 1150 x 1610 = 1,851,500 px >= 1.85 MP is ALREADY_HIGH_RES.
        val pixelCapped = JaNaiSyntheticPages.mangaPagePng(width = 1150, height = 1610, seed = 12L)
        val pixelOutcome = measure(upscaler, pixelCapped, budget)
        recordRun("boundary_pixels_1150x1610", "manga", 1150, 1610, pixelCapped.size, budget, pixelOutcome)
        assertTrue(
            "1.85 MP page must be skipped, got ${pixelOutcome.outcome}",
            pixelOutcome.outcome is JaNaiUpscaleOutcome.Skipped &&
                (pixelOutcome.outcome as JaNaiUpscaleOutcome.Skipped).reason ==
                JaNaiUpscaleSkipReason.ALREADY_HIGH_RES,
        )

        // Just under both caps: 1100 x 1680 = 1,848,000 px upscales via MANGA_1600P.
        assumeTrue(
            "MANGA_1600P weights not installed; skipping the just-under-cap upscale",
            modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1600P),
        )
        val justUnder = JaNaiSyntheticPages.mangaPagePng(width = 1100, height = 1680, seed = 13L)
        val justUnderOutcome = measure(upscaler, justUnder, budget)
        recordRun("boundary_just_under_1100x1680", "manga", 1100, 1680, justUnder.size, budget, justUnderOutcome)
        assertTrue(
            "Just-under-cap page must upscale, got ${justUnderOutcome.outcome}",
            justUnderOutcome.outcome is JaNaiUpscaleOutcome.Upscaled,
        )
        assertEquals(
            JaNaiModelVariant.MANGA_1600P,
            (justUnderOutcome.outcome as JaNaiUpscaleOutcome.Upscaled).variant,
        )
    }

    // ------------------------------------------------------------------
    // 05 — tile-size comparison: 256 vs 384 vs 512 on identical pages
    // ------------------------------------------------------------------

    @Test(timeout = 600_000)
    fun `05 tile size comparison on identical pages`() {
        val base = deviceBudget
        val mangaPage = JaNaiSyntheticPages.mangaPagePng(width = 800, height = 1200)
        val colorPage = JaNaiSyntheticPages.colorPagePng(width = 800, height = 1200)

        assumeTrue(
            "JaNai B&W weights not installed in this build; skipping tile comparison",
            modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1200P),
        )

        // Tile size reaches the policy only through DevicePerformanceBudget —
        // copying the device's own budget with a different artCnnTileSize is
        // exactly the knob production itself uses per tier, so no production
        // change is needed for this comparison.
        for (tileSize in listOf(256, 384, 512)) {
            val budget = base.copy(artCnnTileSize = tileSize)
            repeat(3) { rep ->
                val measured = measure(upscaler, mangaPage, budget)
                recordRun(
                    "tile${tileSize}_manga_800x1200_rep$rep",
                    "manga", 800, 1200, mangaPage.size, budget, measured,
                )
                assertTrue(
                    "Manga page must upscale at tile $tileSize, got ${measured.outcome}",
                    measured.outcome is JaNaiUpscaleOutcome.Upscaled,
                )
                assertEquals(
                    "Policy must honour the requested tile size",
                    tileSize,
                    JaNaiUpscalePolicy.evaluatePage(
                        width = 800,
                        height = 1200,
                        isGrayscale = true,
                        budget = budget,
                    ).let { (it as JaNaiUpscaleDecision.Upscale).tileSize },
                )
            }
        }

        assumeTrue(
            "JaNai color weights not installed in this build; skipping color tile comparison",
            modelManager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE),
        )
        for (tileSize in listOf(256, 512)) {
            val budget = base.copy(artCnnTileSize = tileSize)
            repeat(2) { rep ->
                val measured = measure(upscaler, colorPage, budget)
                recordRun(
                    "tile${tileSize}_color_800x1200_rep$rep",
                    "color", 800, 1200, colorPage.size, budget, measured,
                )
                assertTrue(
                    "Color page must upscale at tile $tileSize, got ${measured.outcome}",
                    measured.outcome is JaNaiUpscaleOutcome.Upscaled,
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // 06 — the production configuration, as the reader would run it
    // ------------------------------------------------------------------

    @Test(timeout = 600_000)
    fun `06 production configuration timings`() {
        val budget = deviceBudget
        val mangaPage = JaNaiSyntheticPages.mangaPagePng(width = 800, height = 1200)
        val colorPage = JaNaiSyntheticPages.colorPagePng(width = 800, height = 1200)

        assumeTrue(
            "JaNai B&W weights not installed in this build; skipping production timings",
            modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1200P),
        )
        repeat(3) { rep ->
            val measured = measure(upscaler, mangaPage, budget)
            recordRun("production_manga_800x1200_rep$rep", "manga", 800, 1200, mangaPage.size, budget, measured)
            assertTrue(measured.outcome is JaNaiUpscaleOutcome.Upscaled)
        }

        assumeTrue(
            "JaNai color weights not installed in this build; skipping color production timings",
            modelManager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE),
        )
        repeat(3) { rep ->
            val measured = measure(upscaler, colorPage, budget)
            recordRun("production_color_800x1200_rep$rep", "color", 800, 1200, colorPage.size, budget, measured)
            assertTrue(measured.outcome is JaNaiUpscaleOutcome.Upscaled)
        }
    }

    // ------------------------------------------------------------------
    // 07 — sustained session: 20 pages, per-page series (thermal drift)
    // ------------------------------------------------------------------

    @Test(timeout = 900_000)
    fun `07 sustained twenty page session`() {
        assumeTrue(
            "JaNai B&W weights not installed in this build; skipping sustained run",
            modelManager.isModelInstalled(JaNaiModelVariant.MANGA_1200P),
        )
        val budget = deviceBudget
        val thermalBefore = thermalStatus(context)
        val seriesMs = JSONArray()
        val seriesPssKb = JSONArray()
        var peakPssKb = 0L

        for (pageIndex in 0 until SUSTAINED_PAGE_COUNT) {
            val page = JaNaiSyntheticPages.mangaPagePng(
                width = 800,
                height = 1200,
                seed = 1000L + pageIndex,
                pageMarker = pageIndex,
            )
            val measured = measure(upscaler, page, budget)
            val outcome = measured.outcome
            assertTrue(
                "Sustained page $pageIndex must upscale, got $outcome",
                outcome is JaNaiUpscaleOutcome.Upscaled,
            )
            seriesMs.put((outcome as JaNaiUpscaleOutcome.Upscaled).elapsedMs)
            seriesPssKb.put(measured.pssAfterKb)
            peakPssKb = maxOf(peakPssKb, measured.pssPeakKb)
        }

        root().put(
            "sustained",
            JSONObject()
                .put("pageCount", SUSTAINED_PAGE_COUNT)
                .put("pageKind", "manga")
                .put("pageWidth", 800)
                .put("pageHeight", 1200)
                .put("budgetTier", budget.tier.name)
                .put("artCnnTileSize", budget.artCnnTileSize)
                .put("perPageElapsedMs", seriesMs)
                .put("perPagePssAfterKb", seriesPssKb)
                .put("peakPssKb", peakPssKb)
                .put("thermalStatusBefore", thermalBefore)
                .put("thermalStatusAfter", thermalStatus(context)),
        )
        Log.i(TAG, "Sustained run complete: $seriesMs")
    }

    // ------------------------------------------------------------------
    // Measurement plumbing
    // ------------------------------------------------------------------

    private data class Measured(
        val outcome: JaNaiUpscaleOutcome,
        val wallMs: Long,
        val pssBeforeKb: Long,
        val pssPeakKb: Long,
        val pssAfterKb: Long,
        val peakNativeHeapBytes: Long,
        val coldStart: Boolean,
    )

    /** Polls process PSS / native heap while an upscale runs, to catch the peak. */
    private class PssSampler {
        @Volatile
        private var running = false
        private var thread: Thread? = null

        var peakPssKb: Long = 0L
            private set
        var peakNativeHeapBytes: Long = 0L
            private set

        fun start() {
            sample()
            running = true
            thread = Thread {
                while (running) {
                    sample()
                    try {
                        Thread.sleep(SAMPLE_INTERVAL_MS)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
        }

        fun stop() {
            running = false
            thread?.join(1_000)
            sample()
        }

        private fun sample() {
            val pss = Debug.getPss()
            if (pss > peakPssKb) peakPssKb = pss
            val nativeHeap = Debug.getNativeHeapAllocatedSize()
            if (nativeHeap > peakNativeHeapBytes) peakNativeHeapBytes = nativeHeap
        }

        private companion object {
            const val SAMPLE_INTERVAL_MS = 20L
        }
    }

    private fun measure(
        target: JaNaiPageUpscaler,
        rawBytes: ByteArray,
        budget: DevicePerformanceBudget,
    ): Measured {
        // Settle before the baseline sample so the previous run's frees do not
        // inflate this run's delta.
        System.gc()
        val pssBefore = Debug.getPss()
        val sampler = PssSampler()
        sampler.start()
        val startedNs = System.nanoTime()
        val outcome = target.maybeUpscaleBytes(
            pageIdentity = null, // null identity bypasses the disk cache: every run is real work
            rawBytes = rawBytes,
            budget = budget,
        )
        val wallMs = (System.nanoTime() - startedNs) / 1_000_000
        sampler.stop()
        return Measured(
            outcome = outcome,
            wallMs = wallMs,
            pssBeforeKb = pssBefore,
            pssPeakKb = sampler.peakPssKb,
            pssAfterKb = Debug.getPss(),
            peakNativeHeapBytes = sampler.peakNativeHeapBytes,
            coldStart = !processUpscaleSeen.getAndSet(true),
        )
    }

    private fun recordRun(
        name: String,
        pageKind: String,
        width: Int,
        height: Int,
        byteSize: Int,
        budget: DevicePerformanceBudget,
        measured: Measured,
    ) {
        val entry = JSONObject()
            .put("name", name)
            .put("page", pageJson(pageKind, width, height, byteSize))
            .put(
                "budget",
                JSONObject()
                    .put("tier", budget.tier.name)
                    .put("artCnnTileSize", budget.artCnnTileSize),
            )
            .put("wallMs", measured.wallMs)
            .put("pssBeforeKb", measured.pssBeforeKb)
            .put("pssPeakKb", measured.pssPeakKb)
            .put("pssAfterKb", measured.pssAfterKb)
            .put("peakNativeHeapBytes", measured.peakNativeHeapBytes)
            .put("coldStart", measured.coldStart)
        when (val outcome = measured.outcome) {
            is JaNaiUpscaleOutcome.Upscaled -> entry
                .put("outcome", "Upscaled")
                .put("fallbackEngaged", false)
                .put("variant", outcome.variant.name)
                .put("tileCount", outcome.tileCount)
                .put("elapsedMs", outcome.elapsedMs)
                .put("outputWidth", outcome.outputWidth)
                .put("outputHeight", outcome.outputHeight)
                .put("fromCache", outcome.fromCache)

            is JaNaiUpscaleOutcome.Skipped -> entry
                .put("outcome", "Skipped")
                .put("fallbackEngaged", true)
                .put("skipReason", outcome.reason.name)

            is JaNaiUpscaleOutcome.MissingWeights -> entry
                .put("outcome", "MissingWeights")
                .put("fallbackEngaged", true)
                .put("variant", outcome.variant?.name ?: JSONObject.NULL)

            is JaNaiUpscaleOutcome.Failed -> entry
                .put("outcome", "Failed")
                .put("fallbackEngaged", true)
                .put("isOutOfMemory", outcome.isOutOfMemory)
                .put("cause", outcome.cause?.toString() ?: JSONObject.NULL)

            JaNaiUpscaleOutcome.Cancelled -> entry
                .put("outcome", "Cancelled")
                .put("fallbackEngaged", true)
        }
        addRun(entry)
    }

    private fun pageJson(kind: String, width: Int, height: Int, byteSize: Int): JSONObject =
        JSONObject()
            .put("kind", kind)
            .put("width", width)
            .put("height", height)
            .put("pngBytes", byteSize)

    private fun thermalStatus(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.currentThermalStatus
    }

    // ------------------------------------------------------------------
    // Fallback-test doubles. The codec/runtime throw if called: on the
    // missing-weights path production must never reach them.
    // ------------------------------------------------------------------

    private object NoWeightsLookup : JaNaiModelLookup {
        override fun hasAnyInstalledModel(): Boolean = false
        override fun isModelInstalled(variant: JaNaiModelVariant): Boolean = false
        override fun modelFileFor(variant: JaNaiModelVariant): File =
            File("/nonexistent/${variant.fileName}")
    }

    private object FailIfCalledCodec : JaNaiBitmapCodec {
        override fun decodeBounds(rawBytes: ByteArray): JaNaiImageBounds? =
            throw AssertionError("Bitmap codec must not run when weights are missing")

        override fun decodeRgba(rawBytes: ByteArray): JaNaiDecodedRgba? =
            throw AssertionError("Bitmap codec must not run when weights are missing")

        override fun encodePng(pixels: IntArray, width: Int, height: Int): ByteArray =
            throw AssertionError("Bitmap codec must not run when weights are missing")
    }

    private object FailIfCalledRuntime : JaNaiOrtRuntime {
        override fun createSession(
            modelFile: File,
            variant: JaNaiModelVariant,
            budget: DevicePerformanceBudget,
        ): JaNaiOrtSessionHandle =
            throw AssertionError("ORT runtime must not run when weights are missing")

        override fun createRunOptions(): JaNaiOrtRunOptions =
            throw AssertionError("ORT runtime must not run when weights are missing")
    }

    companion object {
        private const val TAG = "JaNaiBenchmark"
        private const val SUSTAINED_PAGE_COUNT = 20
        private const val RESULTS_FILE_NAME = "janai-benchmark-results.json"

        private val processUpscaleSeen = AtomicBoolean(false)

        @Volatile
        private var resultsRoot: JSONObject? = null

        @Volatile
        private var runsArray: JSONArray? = null

        @Synchronized
        fun root(): JSONObject {
            resultsRoot?.let { return it }
            val runs = JSONArray()
            val root = JSONObject()
                .put("schema", "inkcurl-janai-benchmark/1")
                .put("generatedAt", Instant.now().toString())
                .put("runs", runs)
            runsArray = runs
            resultsRoot = root
            return root
        }

        @Synchronized
        fun addRun(entry: JSONObject) {
            root()
            runsArray!!.put(entry)
        }

        /**
         * Writes the accumulated results JSON. Runs even when individual tests
         * were assumption-skipped, so a weights-less device still produces a
         * file that records the environment and the fallback evidence.
         */
        @AfterClass
        @JvmStatic
        fun exportResults() {
            val root = root()
            root.put("exportedAt", Instant.now().toString())
            val json = root.toString(2)
            val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

            val written = mutableListOf<String>()
            val externalDir = targetContext.getExternalFilesDir(null)
            if (externalDir != null) {
                val dir = File(externalDir, "benchmarks").apply { mkdirs() }
                File(dir, RESULTS_FILE_NAME).writeText(json)
                written += File(dir, RESULTS_FILE_NAME).absolutePath
            }
            val internalDir = File(targetContext.filesDir, "benchmarks").apply { mkdirs() }
            File(internalDir, RESULTS_FILE_NAME).writeText(json)
            written += File(internalDir, RESULTS_FILE_NAME).absolutePath

            Log.i(TAG, "JaNai benchmark results written to: $written")
            Log.i(TAG, json)
        }
    }
}
