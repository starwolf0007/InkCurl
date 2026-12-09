package eu.kanade.tachiyomi.ui.reader.upscale

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.ProgressResponseBody
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.buffer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class JaNaiModelManagerTest {

    @TempDir
    lateinit var tempDir: File

    private fun syntheticFixtures(): SyntheticFixtures {
        val m1200 = "manga-1200p-weights-data".repeat(64).encodeToByteArray()
        val m1600 = "manga-1600p-weights-data".repeat(64).encodeToByteArray()
        val m1920 = "manga-1920p-weights-data".repeat(64).encodeToByteArray()
        val colorV3 = "illustration-v3-fdat-m-weights".repeat(48).encodeToByteArray()

        val bwArchiveBytes = "manga-bw-archive-container-bytes".repeat(80).encodeToByteArray()
        val colorArchiveBytes = "color-illustration-archive-bytes".repeat(40).encodeToByteArray()
        val detailV3 = "illustration-v3-detail-span-s-weights".repeat(40).encodeToByteArray()
        val detailArchiveBytes = "color-detail-archive-bytes".repeat(40).encodeToByteArray()

        val bwModels = listOf(
            JaNaiModelSpec(
                variant = JaNaiModelVariant.MANGA_1200P,
                pack = JaNaiModelPack.MANGA_BW,
                fileName = JaNaiModelVariant.MANGA_1200P.fileName,
                sizeBytes = m1200.size.toLong(),
                sha256 = sha256Hex(m1200),
            ),
            JaNaiModelSpec(
                variant = JaNaiModelVariant.MANGA_1600P,
                pack = JaNaiModelPack.MANGA_BW,
                fileName = JaNaiModelVariant.MANGA_1600P.fileName,
                sizeBytes = m1600.size.toLong(),
                sha256 = sha256Hex(m1600),
            ),
            JaNaiModelSpec(
                variant = JaNaiModelVariant.MANGA_1920P,
                pack = JaNaiModelPack.MANGA_BW,
                fileName = JaNaiModelVariant.MANGA_1920P.fileName,
                sizeBytes = m1920.size.toLong(),
                sha256 = sha256Hex(m1920),
            ),
        )
        val colorModels = listOf(
            JaNaiModelSpec(
                variant = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
                pack = JaNaiModelPack.COLOR_DENOISE_SPAN_S,
                fileName = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName,
                sizeBytes = colorV3.size.toLong(),
                sha256 = sha256Hex(colorV3),
            ),
        )
        val detailModels = listOf(
            JaNaiModelSpec(
                variant = JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S,
                pack = JaNaiModelPack.COLOR_DETAIL_SPAN_S,
                fileName = JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S.fileName,
                sizeBytes = detailV3.size.toLong(),
                sha256 = sha256Hex(detailV3),
            ),
        )

        val bwPackSpec = JaNaiPackSpec(
            pack = JaNaiModelPack.MANGA_BW,
            archiveFileName = JaNaiModelPack.MANGA_BW.archiveFileName,
            downloadUrl = JaNaiModelPack.MANGA_BW.downloadUrl,
            archiveSizeBytes = bwArchiveBytes.size.toLong(),
            archiveSha256 = sha256Hex(bwArchiveBytes),
            models = bwModels,
        )
        val colorPackSpec = JaNaiPackSpec(
            pack = JaNaiModelPack.COLOR_DENOISE_SPAN_S,
            archiveFileName = JaNaiModelPack.COLOR_DENOISE_SPAN_S.archiveFileName,
            downloadUrl = JaNaiModelPack.COLOR_DENOISE_SPAN_S.downloadUrl,
            archiveSizeBytes = colorArchiveBytes.size.toLong(),
            archiveSha256 = sha256Hex(colorArchiveBytes),
            models = colorModels,
        )
        val detailPackSpec = JaNaiPackSpec(
            pack = JaNaiModelPack.COLOR_DETAIL_SPAN_S,
            archiveFileName = JaNaiModelPack.COLOR_DETAIL_SPAN_S.archiveFileName,
            downloadUrl = JaNaiModelPack.COLOR_DETAIL_SPAN_S.downloadUrl,
            archiveSizeBytes = detailArchiveBytes.size.toLong(),
            archiveSha256 = sha256Hex(detailArchiveBytes),
            models = detailModels,
        )

        val catalog = object : JaNaiModelCatalogProvider {
            private val packMap = mapOf(
                JaNaiModelPack.MANGA_BW to bwPackSpec,
                JaNaiModelPack.COLOR_DENOISE_SPAN_S to colorPackSpec,
                JaNaiModelPack.COLOR_DETAIL_SPAN_S to detailPackSpec,
            )
            private val modelMap = (bwModels + colorModels + detailModels).associateBy { it.variant }

            override fun packs(): List<JaNaiPackSpec> = listOf(bwPackSpec, colorPackSpec, detailPackSpec)
            override fun packSpec(pack: JaNaiModelPack): JaNaiPackSpec = packMap.getValue(pack)
            override fun modelSpec(variant: JaNaiModelVariant): JaNaiModelSpec = modelMap.getValue(variant)
            override fun modelsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec> = packMap.getValue(pack).models
        }

        val archivesByUrl = mapOf(
            bwPackSpec.downloadUrl to bwArchiveBytes,
            colorPackSpec.downloadUrl to colorArchiveBytes,
            detailPackSpec.downloadUrl to detailArchiveBytes,
        )
        val entriesByArchiveName = mapOf(
            bwPackSpec.archiveFileName to listOf(
                FakeArchiveEntry(JaNaiModelVariant.MANGA_1200P.fileName, m1200),
                FakeArchiveEntry(JaNaiModelVariant.MANGA_1600P.fileName, m1600),
                FakeArchiveEntry(JaNaiModelVariant.MANGA_1920P.fileName, m1920),
            ),
            colorPackSpec.archiveFileName to listOf(
                FakeArchiveEntry(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName, colorV3),
            ),
            detailPackSpec.archiveFileName to listOf(
                FakeArchiveEntry(JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S.fileName, detailV3),
            ),
        )

        return SyntheticFixtures(
            catalog = catalog,
            bwArchiveBytes = bwArchiveBytes,
            colorArchiveBytes = colorArchiveBytes,
            modelPayloads = mapOf(
                JaNaiModelVariant.MANGA_1200P to m1200,
                JaNaiModelVariant.MANGA_1600P to m1600,
                JaNaiModelVariant.MANGA_1920P to m1920,
                JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S to colorV3,
                JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S to detailV3,
            ),
            archivesByUrl = archivesByUrl,
            entriesByArchiveName = entriesByArchiveName,
        )
    }

    private fun TestScope.createManager(
        modelsDir: File = File(tempDir, "models/janai"),
        fixtures: SyntheticFixtures = syntheticFixtures(),
        downloader: JaNaiPackDownloader = JaNaiPackDownloader { url, dest, _, onProgress ->
            val bytes = fixtures.archivesByUrl.getValue(url)
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
            onProgress(bytes.size.toLong(), bytes.size.toLong())
        },
        extractor: JaNaiArchiveEntrySource = JaNaiArchiveEntrySource { archiveFile, onCheckCancelled, onEntry ->
            val entries = fixtures.entriesByArchiveName.getValue(archiveFile.name)
            for (fakeEntry in entries) {
                onCheckCancelled()
                val meta = JaNaiArchiveEntryMeta(
                    pathname = fakeEntry.pathname,
                    isRegularFile = fakeEntry.isRegularFile,
                    isHardlink = fakeEntry.isHardlink,
                    sizeBytes = if (fakeEntry.declareSize) fakeEntry.bytes.size.toLong() else null,
                )
                onEntry(meta) { ByteArrayInputStream(fakeEntry.bytes) }
            }
        },
        diskSpaceChecker: JaNaiDiskSpaceChecker = JaNaiDiskSpaceChecker { 500_000_000L },
        safetyMarginBytes: Long = 1024L,
        managerScope: CoroutineScope = this,
    ): JaNaiModelManager {
        return JaNaiModelManager(
            modelsDir = modelsDir,
            packDownloader = downloader,
            archiveEntrySource = extractor,
            diskSpaceChecker = diskSpaceChecker,
            scope = managerScope,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            catalog = fixtures.catalog,
            storageSafetyMarginBytes = safetyMarginBytes,
        )
    }

    @Test
    fun `empty directory starts NOT_INSTALLED and exact-size check rejects truncated or zero-byte weights`() = runTest {
        val fixtures = syntheticFixtures()
        val modelsDir = File(tempDir, "models/janai")
        val manager = createManager(modelsDir = modelsDir, fixtures = fixtures)

        val initial = manager.state.value
        initial.packs[JaNaiModelPack.MANGA_BW]?.status shouldBe JaNaiPackStatus.NOT_INSTALLED
        initial.packs[JaNaiModelPack.COLOR_DENOISE_SPAN_S]?.status shouldBe JaNaiPackStatus.NOT_INSTALLED
        initial.hasAnyInstalledModel shouldBe false
        initial.areAllModelsInstalled shouldBe false
        manager.hasAnyInstalledModel() shouldBe false

        modelsDir.mkdirs()
        manager.modelFileFor(JaNaiModelVariant.MANGA_1200P).writeBytes(ByteArray(0))
        manager.modelFileFor(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S).writeBytes(byteArrayOf(1, 2, 3))
        manager.refreshStatus()

        manager.isModelInstalled(JaNaiModelVariant.MANGA_1200P) shouldBe false
        manager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S) shouldBe false
        manager.hasAnyInstalledModel() shouldBe false
        manager.state.value.packs[JaNaiModelPack.MANGA_BW]?.status shouldBe JaNaiPackStatus.NOT_INSTALLED
        manager.state.value.packs[JaNaiModelPack.COLOR_DENOISE_SPAN_S]?.status shouldBe JaNaiPackStatus.NOT_INSTALLED
    }

    @Test
    fun `refreshStatus detects externally added and removed valid weights and PARTIALLY_INSTALLED pack state`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai").apply { mkdirs() }
            val manager = createManager(modelsDir = modelsDir, fixtures = fixtures)

            val m1200File = manager.modelFileFor(JaNaiModelVariant.MANGA_1200P)
            m1200File.writeBytes(fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1200P))
            manager.refreshStatus()

            manager.isModelInstalled(JaNaiModelVariant.MANGA_1200P) shouldBe true
            manager.hasAnyInstalledModel() shouldBe true
            val partialBw = manager.state.value.packs.getValue(JaNaiModelPack.MANGA_BW)
            partialBw.status shouldBe JaNaiPackStatus.PARTIALLY_INSTALLED
            partialBw.installedCount shouldBe 1
            partialBw.totalCount shouldBe 3

            m1200File.delete()
            manager.refreshStatus()
            manager.isModelInstalled(JaNaiModelVariant.MANGA_1200P) shouldBe false
            manager.state.value.packs.getValue(JaNaiModelPack.MANGA_BW).status shouldBe JaNaiPackStatus.NOT_INSTALLED
        }

    @Test
    fun `downloadPack downloads verifies extracts all models in single sequential pass and removes temp files`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val extractCalls = AtomicInteger(0)
            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                extractor = { archiveFile, onCheckCancelled, onEntry ->
                    extractCalls.incrementAndGet()
                    val entries = fixtures.entriesByArchiveName.getValue(archiveFile.name)
                    for (fakeEntry in entries) {
                        onCheckCancelled()
                        onEntry(
                            JaNaiArchiveEntryMeta(
                                pathname = fakeEntry.pathname,
                                isRegularFile = true,
                                isHardlink = false,
                                sizeBytes = fakeEntry.bytes.size.toLong(),
                            ),
                        ) {
                            ByteArrayInputStream(fakeEntry.bytes)
                        }
                    }
                },
            )

            val observedPhases = mutableListOf<JaNaiOperationPhase?>()
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                manager.state.collect { state ->
                    observedPhases += state.activeOperation?.phase
                }
            }

            manager.downloadPack(JaNaiModelPack.MANGA_BW)
            advanceUntilIdle()
            collectJob.cancel()

            extractCalls.get() shouldBe 1
            observedPhases shouldContain JaNaiOperationPhase.DOWNLOADING
            observedPhases shouldContain JaNaiOperationPhase.VERIFYING_ARCHIVE
            observedPhases shouldContain JaNaiOperationPhase.EXTRACTING
            observedPhases.last() shouldBe null

            val finalState = manager.state.value
            finalState.lastError shouldBe null
            finalState.packs.getValue(JaNaiModelPack.MANGA_BW).status shouldBe JaNaiPackStatus.INSTALLED
            finalState.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe JaNaiPackStatus.NOT_INSTALLED

            for (variant in JaNaiModelPack.MANGA_BW.variants) {
                val file = manager.modelFileFor(variant)
                file.exists() shouldBe true
                file.readBytes() shouldBe fixtures.modelPayloads.getValue(variant)
            }

            val leftovers = modelsDir.listFiles()?.map { it.name }.orEmpty()
            leftovers.any { it.endsWith(".part") || it.endsWith(".7z") } shouldBe false
        }

    @Test
    fun `downloadPack handles indeterminate contentLength (-1L or null) safely without negative or NaN progress`() =
        runTest {
            val fixtures = syntheticFixtures()
            val observedOps = mutableListOf<JaNaiActiveOperation>()
            val manager = createManager(
                fixtures = fixtures,
                downloader = { url, dest, _, onProgress ->
                    val bytes = fixtures.archivesByUrl.getValue(url)
                    dest.parentFile?.mkdirs()
                    val half = bytes.size / 2
                    dest.writeBytes(bytes.copyOfRange(0, half))
                    onProgress(half.toLong(), null)
                    dest.writeBytes(bytes)
                    onProgress(bytes.size.toLong(), -1L)
                },
            )

            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                manager.state.collect { state ->
                    state.activeOperation?.let { observedOps += it }
                }
            }

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            advanceUntilIdle()
            collectJob.cancel()

            val downloadOps = observedOps.filter {
                it.phase == JaNaiOperationPhase.DOWNLOADING &&
                    it.downloadedBytes > 0L
            }
            downloadOps.isNotEmpty() shouldBe true
            for (op in downloadOps) {
                op.totalBytes shouldBe null
                op.progressFraction shouldBe null
            }
            manager.state.value.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe
                JaNaiPackStatus.INSTALLED
        }

    @Test
    fun `ProgressResponseBody with contentLength -1L streams cleanly and enforces maxAllowedBytes`() {
        val payload = "streaming-model-archive-payload-".repeat(256).encodeToByteArray()
        val unknownLengthBody = object : ResponseBody() {
            override fun contentType(): MediaType = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source(): BufferedSource {
                val rawSource: Source = Buffer().write(payload)
                return rawSource.buffer()
            }
        }

        val reportedTotals = mutableListOf<Long?>()
        val reportedBytes = mutableListOf<Long>()
        val streamActive = AtomicBoolean(true)
        val adapter = JaNaiProgressAdapter(
            streamActive = streamActive,
            minIntervalNs = 0L,
            onProgress = { bytes, total ->
                reportedBytes += bytes
                reportedTotals += total
            },
        )

        val progressBody = ProgressResponseBody(unknownLengthBody, adapter, existingSize = 0L)
        progressBody.contentLength() shouldBe -1L

        val destPart = File(tempDir, "streamed.7z.part")
        val result = streamBufferedSourceToPartFile(
            source = progressBody.source(),
            destinationPartFile = destPart,
            maxAllowedBytes = payload.size.toLong(),
            onCheckCancelled = {},
        )

        result.bytesWritten shouldBe payload.size.toLong()
        result.sha256Hex shouldBe sha256Hex(payload)
        destPart.readBytes() shouldBe payload
        reportedTotals.all { it == null } shouldBe true
        reportedBytes.last() shouldBe payload.size.toLong()

        // Also verify maxAllowedBytes overflow deletes the partial file
        val oversizedBody = object : ResponseBody() {
            override fun contentType(): MediaType = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = -1L
            override fun source(): BufferedSource = Buffer().write(payload)
        }
        val overflowPart = File(tempDir, "overflow.7z.part")
        shouldThrow<IOException> {
            streamBufferedSourceToPartFile(
                source = oversizedBody.source(),
                destinationPartFile = overflowPart,
                maxAllowedBytes = 64L,
                onCheckCancelled = {},
            )
        }
        overflowPart.exists() shouldBe false

        // Zero byte cap (0L) must reject non-empty payload and allow empty payload
        val zeroCapNonEmptyPart = File(tempDir, "zerocap_nonempty.7z.part")
        shouldThrow<IOException> {
            streamBufferedSourceToPartFile(
                source = Buffer().write(byteArrayOf(1)),
                destinationPartFile = zeroCapNonEmptyPart,
                maxAllowedBytes = 0L,
                onCheckCancelled = {},
            )
        }
        zeroCapNonEmptyPart.exists() shouldBe false

        val zeroCapEmptyPart = File(tempDir, "zerocap_empty.7z.part")
        val emptyResult = streamBufferedSourceToPartFile(
            source = Buffer(),
            destinationPartFile = zeroCapEmptyPart,
            maxAllowedBytes = 0L,
            onCheckCancelled = {},
        )
        emptyResult.bytesWritten shouldBe 0L
        zeroCapEmptyPart.exists() shouldBe true
    }

    @Test
    fun `downloadPack fails with InsufficientStorage before touching downloader when usableBytes is below required`() =
        runTest {
            val downloaderCalls = AtomicInteger(0)
            val fixtures = syntheticFixtures()
            val manager = createManager(
                fixtures = fixtures,
                downloader = { _, _, _, _ ->
                    downloaderCalls.incrementAndGet()
                },
                diskSpaceChecker = { 100L },
                safetyMarginBytes = 1024L,
            )

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            advanceUntilIdle()

            downloaderCalls.get() shouldBe 0
            val state = manager.state.value
            val error = state.lastError.shouldBeInstanceOf<JaNaiModelError.InsufficientStorage>()
            error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
            error.availableBytes shouldBe 100L
            state.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe JaNaiPackStatus.ERROR
        }

    @Test
    fun `downloadPack re-checks storage before extraction and deletes archive on shortfall`() = runTest {
        val fixtures = syntheticFixtures()
        val modelsDir = File(tempDir, "models/janai")
        val checkCount = AtomicInteger(0)
        val extractorCalls = AtomicInteger(0)
        val manager = createManager(
            modelsDir = modelsDir,
            fixtures = fixtures,
            diskSpaceChecker = {
                if (checkCount.getAndIncrement() == 0) 500_000_000L else 10L
            },
            extractor = { _, _, _ ->
                extractorCalls.incrementAndGet()
            },
        )

        manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
        advanceUntilIdle()

        extractorCalls.get() shouldBe 0
        val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.InsufficientStorage>()
        error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
        modelsDir.listFiles().orEmpty().any { it.name.endsWith(".7z") || it.name.endsWith(".part") } shouldBe false
    }

    @Test
    fun `downloadPack fails with NetworkError including HTTP status code and deletes archive part file`() = runTest {
        val modelsDir = File(tempDir, "models/janai")
        val manager = createManager(
            modelsDir = modelsDir,
            downloader = { _, dest, _, _ ->
                dest.parentFile?.mkdirs()
                dest.writeText("partial-error-body")
                throw HttpException(503)
            },
        )

        manager.downloadPack(JaNaiModelPack.MANGA_BW)
        advanceUntilIdle()

        val state = manager.state.value
        val error = state.lastError.shouldBeInstanceOf<JaNaiModelError.NetworkError>()
        error.failedPack shouldBe JaNaiModelPack.MANGA_BW
        error.httpStatusCode shouldBe 503
        state.packs.getValue(JaNaiModelPack.MANGA_BW).status shouldBe JaNaiPackStatus.ERROR
        modelsDir.listFiles().orEmpty().any { it.name.endsWith(".part") } shouldBe false
    }

    @Test
    fun `downloadPack fails with ArchiveVerificationFailed on archive SHA-256 or size mismatch and skips extraction`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val extractorCalls = AtomicInteger(0)
            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                downloader = { url, dest, _, _ ->
                    val valid = fixtures.archivesByUrl.getValue(url).copyOf()
                    valid[0] = (valid[0].toInt() xor 0xFF).toByte()
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(valid)
                },
                extractor = { _, _, _ ->
                    extractorCalls.incrementAndGet()
                },
            )

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            advanceUntilIdle()

            extractorCalls.get() shouldBe 0
            val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.ArchiveVerificationFailed>()
            error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
            manager.state.value.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe JaNaiPackStatus.ERROR
            modelsDir.listFiles().orEmpty().any { it.name.endsWith(".part") || it.name.endsWith(".7z") } shouldBe false
        }

    @Test
    fun `downloadPack rejects path traversal, absolute paths, Windows drives, null bytes, and symlink spoofing`() =
        runTest {
            val fixtures = syntheticFixtures()
            val colorPayload = fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
            val maliciousPaths = listOf(
                FakeArchiveEntry("../evil.onnx", colorPayload),
                FakeArchiveEntry("sub/../../${JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName}", colorPayload),
                FakeArchiveEntry("/etc/passwd", colorPayload),
                FakeArchiveEntry("C:\\evil.onnx", colorPayload),
                FakeArchiveEntry("foo\u0000bar.onnx", colorPayload),
                FakeArchiveEntry(
                    pathname = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName,
                    bytes = colorPayload,
                    isRegularFile = false,
                ),
            )

            for (malicious in maliciousPaths) {
                val subDir = File(tempDir, "unsafe_${malicious.pathname.hashCode()}")
                val manager = createManager(
                    modelsDir = subDir,
                    fixtures = fixtures,
                    extractor = { _, _, onEntry ->
                        onEntry(
                            JaNaiArchiveEntryMeta(
                                pathname = malicious.pathname,
                                isRegularFile = malicious.isRegularFile,
                                isHardlink = malicious.isHardlink,
                                sizeBytes = malicious.bytes.size.toLong(),
                            ),
                        ) {
                            ByteArrayInputStream(malicious.bytes)
                        }
                    },
                )

                manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
                advanceUntilIdle()

                val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.UnsafeArchiveEntry>()
                error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
                manager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S) shouldBe false
            }
        }

    @Test
    fun `downloadPack ignores non-cataloged files and directories while extracting cataloged models`() = runTest {
        val fixtures = syntheticFixtures()
        val colorPayload = fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
        val manager = createManager(
            fixtures = fixtures,
            extractor = { _, _, onEntry ->
                onEntry(
                    JaNaiArchiveEntryMeta(".", isRegularFile = false, isHardlink = false, sizeBytes = 0L),
                ) { ByteArrayInputStream(ByteArray(0)) }
                onEntry(
                    JaNaiArchiveEntryMeta(
                        "IllustrationJaNai_V3/",
                        isRegularFile = false,
                        isHardlink = false,
                        sizeBytes = 0L,
                    ),
                ) { ByteArrayInputStream(ByteArray(0)) }
                onEntry(
                    JaNaiArchiveEntryMeta("README.md", isRegularFile = true, isHardlink = false, sizeBytes = 10L),
                ) { ByteArrayInputStream("license-info".encodeToByteArray()) }
                onEntry(
                    JaNaiArchiveEntryMeta(
                        "IllustrationJaNai_V3/4x_extra_model.onnx",
                        isRegularFile = true,
                        isHardlink = false,
                        sizeBytes = 4L,
                    ),
                ) { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) }
                onEntry(
                    JaNaiArchiveEntryMeta(
                        "IllustrationJaNai_V3/${JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName}",
                        isRegularFile = true,
                        isHardlink = false,
                        sizeBytes = colorPayload.size.toLong(),
                    ),
                ) { ByteArrayInputStream(colorPayload) }
            },
        )

        manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
        advanceUntilIdle()

        manager.state.value.lastError shouldBe null
        manager.isModelInstalled(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S) shouldBe true
        File(tempDir, "models/janai/README.md").exists() shouldBe false
        File(tempDir, "models/janai/4x_extra_model.onnx").exists() shouldBe false
    }

    @Test
    fun `downloadPack fails with ModelVerificationFailed on extracted onnx SHA-256 mismatch and leaves no partials`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val valid1200 = fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1200P)
            val corrupt1600 = fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1600P).copyOf().apply {
                this[5] = (this[5].toInt() xor 0xFF).toByte()
            }
            val valid1920 = fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1920P)

            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                extractor = { _, _, onEntry ->
                    onEntry(
                        JaNaiArchiveEntryMeta(
                            JaNaiModelVariant.MANGA_1200P.fileName,
                            isRegularFile = true,
                            isHardlink = false,
                            sizeBytes = valid1200.size.toLong(),
                        ),
                    ) { ByteArrayInputStream(valid1200) }
                    onEntry(
                        JaNaiArchiveEntryMeta(
                            JaNaiModelVariant.MANGA_1600P.fileName,
                            isRegularFile = true,
                            isHardlink = false,
                            sizeBytes = corrupt1600.size.toLong(),
                        ),
                    ) { ByteArrayInputStream(corrupt1600) }
                    onEntry(
                        JaNaiArchiveEntryMeta(
                            JaNaiModelVariant.MANGA_1920P.fileName,
                            isRegularFile = true,
                            isHardlink = false,
                            sizeBytes = valid1920.size.toLong(),
                        ),
                    ) { ByteArrayInputStream(valid1920) }
                },
            )

            manager.downloadPack(JaNaiModelPack.MANGA_BW)
            advanceUntilIdle()

            val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.ModelVerificationFailed>()
            error.failedPack shouldBe JaNaiModelPack.MANGA_BW
            error.variant shouldBe JaNaiModelVariant.MANGA_1600P
            manager.hasAnyInstalledModel() shouldBe false
            modelsDir.listFiles().orEmpty().isEmpty() shouldBe true
        }

    @Test
    fun `downloadPack fails with ExtractionFailed when expected model entry is missing from archive`() = runTest {
        val fixtures = syntheticFixtures()
        val valid1200 = fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1200P)
        val manager = createManager(
            fixtures = fixtures,
            extractor = { _, _, onEntry ->
                onEntry(
                    JaNaiArchiveEntryMeta(
                        JaNaiModelVariant.MANGA_1200P.fileName,
                        isRegularFile = true,
                        isHardlink = false,
                        sizeBytes = valid1200.size.toLong(),
                    ),
                ) { ByteArrayInputStream(valid1200) }
            },
        )

        manager.downloadPack(JaNaiModelPack.MANGA_BW)
        advanceUntilIdle()

        val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.ExtractionFailed>()
        error.failedPack shouldBe JaNaiModelPack.MANGA_BW
        manager.hasAnyInstalledModel() shouldBe false
    }

    @Test
    fun `downloadPack fails with ExtractionFailed when expected model entry is duplicated in archive`() = runTest {
        val fixtures = syntheticFixtures()
        val validColor = fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
        val manager = createManager(
            fixtures = fixtures,
            extractor = { _, _, onEntry ->
                onEntry(
                    JaNaiArchiveEntryMeta(
                        JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName,
                        isRegularFile = true,
                        isHardlink = false,
                        sizeBytes = validColor.size.toLong(),
                    ),
                ) { ByteArrayInputStream(validColor) }
                onEntry(
                    JaNaiArchiveEntryMeta(
                        "subdir/${JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName}",
                        isRegularFile = true,
                        isHardlink = false,
                        sizeBytes = validColor.size.toLong(),
                    ),
                ) { ByteArrayInputStream(validColor) }
            },
        )

        manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
        advanceUntilIdle()

        val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.ExtractionFailed>()
        error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
        manager.hasAnyInstalledModel() shouldBe false
    }

    @Test
    fun `cancelDownload aborts active download cleans up temp files and sets Cancelled without ERROR status`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()

            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                downloader = { _, dest, _, onProgress ->
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(byteArrayOf(1, 2, 3, 4))
                    onProgress(4L, 100L)
                    started.complete(Unit)
                    try {
                        gate.await()
                    } catch (e: CancellationException) {
                        // Simulate real OkHttp socket-close IOException race on cancellation
                        throw IOException("Socket closed due to cancel", e)
                    }
                },
            )

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            started.await()
            manager.cancelDownload()
            advanceUntilIdle()

            val state = manager.state.value
            state.isBusy shouldBe false
            val error = state.lastError.shouldBeInstanceOf<JaNaiModelError.Cancelled>()
            error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
            state.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe JaNaiPackStatus.NOT_INSTALLED
            modelsDir.listFiles().orEmpty().any { it.name.endsWith(".part") || it.name.endsWith(".7z") } shouldBe false
        }

    @Test
    fun `concurrent downloadPack and downloadAll calls while busy are ignored without disrupting active job`() =
        runTest {
            val fixtures = syntheticFixtures()
            val downloadStarted = CompletableDeferred<Unit>()
            val releaseDownload = CompletableDeferred<Unit>()
            val downloadCalls = AtomicInteger(0)

            val manager = createManager(
                fixtures = fixtures,
                downloader = { url, dest, _, onProgress ->
                    downloadCalls.incrementAndGet()
                    if (!downloadStarted.isCompleted) {
                        downloadStarted.complete(Unit)
                    }
                    releaseDownload.await()
                    val bytes = fixtures.archivesByUrl.getValue(url)
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(bytes)
                    onProgress(bytes.size.toLong(), bytes.size.toLong())
                },
            )

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            downloadStarted.await()

            manager.downloadPack(JaNaiModelPack.MANGA_BW)
            val batchJob = launch { manager.downloadAll() }
            advanceUntilIdle()

            downloadCalls.get() shouldBe 1
            manager.state.value.activeOperation?.activePack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S

            releaseDownload.complete(Unit)
            advanceUntilIdle()
            batchJob.join()

            downloadCalls.get() shouldBe 1
            manager.isPackInstalled(JaNaiModelPack.COLOR_DENOISE_SPAN_S) shouldBe true
            manager.isPackInstalled(JaNaiModelPack.MANGA_BW) shouldBe false
        }

    @Test
    fun `downloadAll skips already-installed packs and installs remaining packs sequentially`() = runTest {
        val fixtures = syntheticFixtures()
        val modelsDir = File(tempDir, "models/janai").apply { mkdirs() }
        val downloadedUrls = mutableListOf<String>()

        val manager = createManager(
            modelsDir = modelsDir,
            fixtures = fixtures,
            downloader = { url, dest, _, onProgress ->
                downloadedUrls += url
                val bytes = fixtures.archivesByUrl.getValue(url)
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
                onProgress(bytes.size.toLong(), bytes.size.toLong())
            },
        )

        // Pre-install COLOR_DENOISE_SPAN_S
        manager.modelFileFor(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
            .writeBytes(fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S))
        manager.refreshStatus()

        manager.downloadAll()
        advanceUntilIdle()

        downloadedUrls shouldBe listOf(
            JaNaiModelPack.MANGA_BW.downloadUrl,
            JaNaiModelPack.COLOR_DETAIL_SPAN_S.downloadUrl,
        )
        manager.state.value.areAllModelsInstalled shouldBe true
        manager.isPackInstalled(JaNaiModelPack.MANGA_BW) shouldBe true
        manager.isPackInstalled(JaNaiModelPack.COLOR_DENOISE_SPAN_S) shouldBe true
    }

    @Test
    fun `clearModels invokes registered cleanup hooks BEFORE deleting onnx and part files and updates state`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val manager = createManager(modelsDir = modelsDir, fixtures = fixtures)

            manager.downloadAll()
            advanceUntilIdle()
            manager.state.value.areAllModelsInstalled shouldBe true

            File(modelsDir, "leftover.part").writeText("stale")

            var filesPresentDuringHook = false
            val hookCalls = AtomicInteger(0)
            val handle = manager.registerCleanupHook {
                hookCalls.incrementAndGet()
                filesPresentDuringHook = manager.modelFileFor(JaNaiModelVariant.MANGA_1200P).exists()
            }

            val disposedCalls = AtomicInteger(0)
            val disposedHandle = manager.registerCleanupHook {
                disposedCalls.incrementAndGet()
            }
            disposedHandle.dispose()

            manager.clearModels()
            advanceUntilIdle()

            hookCalls.get() shouldBe 1
            disposedCalls.get() shouldBe 0
            filesPresentDuringHook shouldBe true
            manager.hasAnyInstalledModel() shouldBe false
            manager.state.value.hasAnyInstalledModel shouldBe false
            manager.state.value.totalInstalledBytes shouldBe 0L
            modelsDir.listFiles().orEmpty().isEmpty() shouldBe true
            handle.dispose()
        }

    @Test
    fun `clearModels cancels an active download and serializes cleanup so no orphaned files remain`() = runTest {
        val fixtures = syntheticFixtures()
        val modelsDir = File(tempDir, "models/janai")
        val downloadStarted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()

        val manager = createManager(
            modelsDir = modelsDir,
            fixtures = fixtures,
            downloader = { _, dest, _, onProgress ->
                dest.parentFile?.mkdirs()
                dest.writeBytes(byteArrayOf(9, 8, 7))
                onProgress(3L, 100L)
                downloadStarted.complete(Unit)
                gate.await()
            },
        )

        // Pre-install one valid model so clearModels also deletes existing weights
        modelsDir.mkdirs()
        manager.modelFileFor(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
            .writeBytes(fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S))
        manager.refreshStatus()

        manager.downloadPack(JaNaiModelPack.MANGA_BW)
        downloadStarted.await()

        val hookCount = AtomicInteger(0)
        manager.registerCleanupHook { hookCount.incrementAndGet() }

        manager.clearModels()
        advanceUntilIdle()

        hookCount.get() shouldBe 1
        manager.state.value.isBusy shouldBe false
        manager.state.value.lastError shouldBe null
        manager.hasAnyInstalledModel() shouldBe false
        modelsDir.listFiles().orEmpty().isEmpty() shouldBe true
    }

    @Test
    fun `downloadPack rejects trailing slash on regular archive entry and hardlink spoofing`() = runTest {
        val fixtures = syntheticFixtures()
        val bwPayload1200 = fixtures.modelPayloads.getValue(JaNaiModelVariant.MANGA_1200P)
        val colorPayload = fixtures.modelPayloads.getValue(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)

        val unsafeCases = listOf(
            Triple(
                JaNaiModelPack.MANGA_BW,
                FakeArchiveEntry(
                    pathname = "${JaNaiModelVariant.MANGA_1200P.fileName}/",
                    bytes = bwPayload1200,
                    isRegularFile = true,
                    isHardlink = false,
                ),
                JaNaiModelVariant.MANGA_1200P,
            ),
            Triple(
                JaNaiModelPack.COLOR_DENOISE_SPAN_S,
                FakeArchiveEntry(
                    pathname = "${JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName}/",
                    bytes = colorPayload,
                    isRegularFile = true,
                    isHardlink = false,
                ),
                JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
            ),
            Triple(
                JaNaiModelPack.COLOR_DENOISE_SPAN_S,
                FakeArchiveEntry(
                    pathname = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName,
                    bytes = colorPayload,
                    isRegularFile = true,
                    isHardlink = true,
                ),
                JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
            ),
            Triple(
                JaNaiModelPack.MANGA_BW,
                FakeArchiveEntry(
                    pathname = JaNaiModelVariant.MANGA_1200P.fileName,
                    bytes = bwPayload1200,
                    isRegularFile = true,
                    isHardlink = true,
                ),
                JaNaiModelVariant.MANGA_1200P,
            ),
        )

        for ((index, testCase) in unsafeCases.withIndex()) {
            val (pack, unsafeEntry, expectedVariant) = testCase
            val subDir = File(tempDir, "unsafe_entry_$index")
            val manager = createManager(
                modelsDir = subDir,
                fixtures = fixtures,
                extractor = { _, _, onEntry ->
                    onEntry(
                        JaNaiArchiveEntryMeta(
                            pathname = unsafeEntry.pathname,
                            isRegularFile = unsafeEntry.isRegularFile,
                            isHardlink = unsafeEntry.isHardlink,
                            sizeBytes = unsafeEntry.bytes.size.toLong(),
                        ),
                    ) {
                        ByteArrayInputStream(unsafeEntry.bytes)
                    }
                },
            )

            manager.downloadPack(pack)
            advanceUntilIdle()

            val error = manager.state.value.lastError.shouldBeInstanceOf<JaNaiModelError.UnsafeArchiveEntry>()
            error.failedPack shouldBe pack
            manager.isModelInstalled(expectedVariant) shouldBe false
        }
    }

    @Test
    fun `immediate cancelDownload before dispatch on StandardTestDispatcher settles cleanly to Cancelled`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val downloaderCalls = AtomicInteger(0)
            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                downloader = { url, dest, _, onProgress ->
                    downloaderCalls.incrementAndGet()
                    val bytes = fixtures.archivesByUrl.getValue(url)
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(bytes)
                    onProgress(bytes.size.toLong(), bytes.size.toLong())
                },
            )

            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            manager.cancelDownload()
            manager.cancelDownload()
            advanceUntilIdle()

            downloaderCalls.get() shouldBe 0
            val state = manager.state.value
            state.isBusy shouldBe false
            state.isDownloading shouldBe false
            state.activeOperation shouldBe null
            state.packs.getValue(JaNaiModelPack.COLOR_DENOISE_SPAN_S).status shouldBe JaNaiPackStatus.NOT_INSTALLED
            val error = state.lastError.shouldBeInstanceOf<JaNaiModelError.Cancelled>()
            error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S

            // Manager remains completely usable for subsequent downloads
            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            advanceUntilIdle()
            downloaderCalls.get() shouldBe 1
            manager.isPackInstalled(JaNaiModelPack.COLOR_DENOISE_SPAN_S) shouldBe true
            manager.state.value.lastError shouldBe null
        }

    @Test
    fun `downloadPack on already-cancelled CoroutineScope does not wedge isBusy`() = runTest {
        val fixtures = syntheticFixtures()
        val downloaderCalls = AtomicInteger(0)
        val cancelledScope = CoroutineScope(SupervisorJob().apply { cancel() })

        val manager = JaNaiModelManager(
            modelsDir = File(tempDir, "models/janai"),
            packDownloader = { _, _, _, _ ->
                downloaderCalls.incrementAndGet()
            },
            archiveEntrySource = { _, _, _ -> },
            diskSpaceChecker = { 500_000_000L },
            scope = cancelledScope,
            ioDispatcher = Dispatchers.IO,
            catalog = fixtures.catalog,
            storageSafetyMarginBytes = 1024L,
        )

        manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)

        downloaderCalls.get() shouldBe 0
        val state = manager.state.value
        state.isBusy shouldBe false
        state.isDownloading shouldBe false
        state.activeOperation shouldBe null
        val error = state.lastError.shouldBeInstanceOf<JaNaiModelError.Cancelled>()
        error.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
    }

    @Test
    fun `rapid Dispatchers IO pre-dispatch cancelDownload race never leaves isBusy wedged`() = runBlocking {
        val fixtures = syntheticFixtures()
        val modelsDir = File(tempDir, "models/janai")
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            val manager = JaNaiModelManager(
                modelsDir = modelsDir,
                packDownloader = { _, _, _, _ ->
                    delay(5_000L)
                },
                archiveEntrySource = { _, _, _ -> },
                diskSpaceChecker = { 500_000_000L },
                scope = ioScope,
                ioDispatcher = Dispatchers.IO,
                catalog = fixtures.catalog,
                storageSafetyMarginBytes = 1024L,
            )

            repeat(100) {
                manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
                manager.cancelDownload()
                val settled = withTimeout(2_000L) {
                    manager.state.first { !it.isBusy }
                }
                settled.isBusy shouldBe false
                settled.isDownloading shouldBe false
                val err = settled.lastError.shouldBeInstanceOf<JaNaiModelError.Cancelled>()
                err.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
            }

            repeat(40) {
                val gate = CountDownLatch(1)
                val t1 = Thread {
                    gate.await()
                    manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
                }
                val t2 = Thread {
                    gate.await()
                    manager.cancelDownload()
                }
                t1.start()
                t2.start()
                gate.countDown()
                t1.join(2_000L)
                t2.join(2_000L)
                manager.cancelDownload()

                val settled = withTimeout(2_000L) {
                    manager.state.first { !it.isBusy }
                }
                settled.isBusy shouldBe false
                settled.isDownloading shouldBe false
            }
        } finally {
            ioScope.cancel()
        }
    }

    @Test
    fun `clearModels cancelling an active download emits zero transient Cancelled errors in state history`() =
        runTest {
            val fixtures = syntheticFixtures()
            val modelsDir = File(tempDir, "models/janai")
            val downloadStarted = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()

            val manager = createManager(
                modelsDir = modelsDir,
                fixtures = fixtures,
                downloader = { _, dest, _, onProgress ->
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(byteArrayOf(1, 2, 3))
                    onProgress(3L, 100L)
                    if (!downloadStarted.isCompleted) {
                        downloadStarted.complete(Unit)
                    }
                    gate.await()
                },
            )

            val observedStates = mutableListOf<JaNaiModelManagerState>()
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                manager.state.collect { observedStates += it }
            }

            // 1) Active mid-download clearModels
            manager.downloadPack(JaNaiModelPack.MANGA_BW)
            downloadStarted.await()
            manager.clearModels()
            advanceUntilIdle()

            // 2) Pre-dispatch immediate clearModels before ioDispatcher runs
            manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
            manager.clearModels()
            advanceUntilIdle()

            collectJob.cancel()

            observedStates.any { it.lastError is JaNaiModelError.Cancelled } shouldBe false
            observedStates.all { it.lastError == null } shouldBe true
            manager.state.value.isBusy shouldBe false
            manager.state.value.lastError shouldBe null
        }

    @Test
    fun `OkHttpJaNaiPackDownloader aborts stalled localhost socket read promptly on cancelDownload`() {
        val modelsDir = File(tempDir, "models/janai")
        val httpClient = OkHttpClient()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            runAgainstStalledHttpServer { url ->
                val fixtures = fixturesWithColorUrl(url, archiveSizeBytes = 65_536L)
                val manager = JaNaiModelManager(
                    modelsDir = modelsDir,
                    packDownloader = OkHttpJaNaiPackDownloader { httpClient },
                    archiveEntrySource = { _, _, _ -> },
                    diskSpaceChecker = { 500_000_000L },
                    scope = ioScope,
                    ioDispatcher = Dispatchers.IO,
                    catalog = fixtures.catalog,
                    storageSafetyMarginBytes = 1024L,
                )

                manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
                withTimeout(3_000L) {
                    manager.state.first { (it.activeOperation?.downloadedBytes ?: 0L) >= 512L }
                }
                delay(25L)

                val cancelStartNs = System.nanoTime()
                manager.cancelDownload()
                val settled = withTimeout(1_500L) {
                    manager.state.first { !it.isBusy }
                }
                val elapsedMs = (System.nanoTime() - cancelStartNs) / 1_000_000L

                (elapsedMs < 1_500L) shouldBe true
                settled.isBusy shouldBe false
                settled.isDownloading shouldBe false
                val err = settled.lastError.shouldBeInstanceOf<JaNaiModelError.Cancelled>()
                err.failedPack shouldBe JaNaiModelPack.COLOR_DENOISE_SPAN_S
                modelsDir.listFiles().orEmpty().any { it.name.endsWith(".part") || it.name.endsWith(".7z") } shouldBe
                    false
            }
        } finally {
            ioScope.cancel()
            runCatching { httpClient.dispatcher.executorService.shutdown() }
            runCatching { httpClient.connectionPool.evictAll() }
        }
    }

    @Test
    fun `OkHttpJaNaiPackDownloader aborts stalled localhost socket read promptly on clearModels`() {
        val modelsDir = File(tempDir, "models/janai")
        val httpClient = OkHttpClient()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        try {
            runAgainstStalledHttpServer { url ->
                val fixtures = fixturesWithColorUrl(url, archiveSizeBytes = 65_536L)
                val manager = JaNaiModelManager(
                    modelsDir = modelsDir,
                    packDownloader = OkHttpJaNaiPackDownloader { httpClient },
                    archiveEntrySource = { _, _, _ -> },
                    diskSpaceChecker = { 500_000_000L },
                    scope = ioScope,
                    ioDispatcher = Dispatchers.IO,
                    catalog = fixtures.catalog,
                    storageSafetyMarginBytes = 1024L,
                )

                val observedErrors = CopyOnWriteArrayList<JaNaiModelError?>()
                val collectJob = ioScope.launch {
                    manager.state.collect { observedErrors += it.lastError }
                }

                manager.downloadPack(JaNaiModelPack.COLOR_DENOISE_SPAN_S)
                withTimeout(3_000L) {
                    manager.state.first { (it.activeOperation?.downloadedBytes ?: 0L) >= 512L }
                }
                delay(25L)

                val clearStartNs = System.nanoTime()
                withTimeout(1_500L) {
                    manager.clearModels()
                }
                val elapsedMs = (System.nanoTime() - clearStartNs) / 1_000_000L
                collectJob.cancelAndJoin()

                (elapsedMs < 1_500L) shouldBe true
                manager.state.value.isBusy shouldBe false
                manager.state.value.isDownloading shouldBe false
                manager.state.value.lastError shouldBe null
                observedErrors.any { it is JaNaiModelError.Cancelled } shouldBe false
                modelsDir.listFiles().orEmpty().isEmpty() shouldBe true
            }
        } finally {
            ioScope.cancel()
            runCatching { httpClient.dispatcher.executorService.shutdown() }
            runCatching { httpClient.connectionPool.evictAll() }
        }
    }

    private fun fixturesWithColorUrl(
        url: String,
        archiveSizeBytes: Long,
    ): SyntheticFixtures {
        val base = syntheticFixtures()
        val baseBw = base.catalog.packSpec(JaNaiModelPack.MANGA_BW)
        val baseDetail = base.catalog.packSpec(JaNaiModelPack.COLOR_DETAIL_SPAN_S)
        val updatedColor = base.catalog.packSpec(JaNaiModelPack.COLOR_DENOISE_SPAN_S).copy(
            downloadUrl = url,
            archiveSizeBytes = archiveSizeBytes,
        )
        val updatedCatalog = object : JaNaiModelCatalogProvider {
            private val packMap = mapOf(
                JaNaiModelPack.MANGA_BW to baseBw,
                JaNaiModelPack.COLOR_DENOISE_SPAN_S to updatedColor,
                JaNaiModelPack.COLOR_DETAIL_SPAN_S to baseDetail,
            )
            private val modelMap = (baseBw.models + updatedColor.models + baseDetail.models).associateBy { it.variant }

            override fun packs(): List<JaNaiPackSpec> = listOf(baseBw, updatedColor, baseDetail)
            override fun packSpec(pack: JaNaiModelPack): JaNaiPackSpec = packMap.getValue(pack)
            override fun modelSpec(variant: JaNaiModelVariant): JaNaiModelSpec = modelMap.getValue(variant)
            override fun modelsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec> = packMap.getValue(pack).models
        }
        return base.copy(catalog = updatedCatalog)
    }

    private fun runAgainstStalledHttpServer(
        block: suspend (url: String) -> Unit,
    ) {
        val releaseServerLatch = CountDownLatch(1)
        val serverSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            try {
                while (!serverSocket.isClosed) {
                    val client = try {
                        serverSocket.accept()
                    } catch (_: IOException) {
                        break
                    }
                    try {
                        client.use { socket ->
                            val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val output = socket.getOutputStream()
                            val header = buildString {
                                append("HTTP/1.1 200 OK\r\n")
                                append("Content-Type: application/octet-stream\r\n")
                                append("Content-Length: 65536\r\n")
                                append("Connection: close\r\n")
                                append("\r\n")
                            }
                            output.write(header.toByteArray(Charsets.US_ASCII))
                            output.write(ByteArray(512) { 0x42 })
                            output.flush()
                            releaseServerLatch.await(5_000L, TimeUnit.MILLISECONDS)
                        }
                    } catch (_: IOException) {
                        // Client aborted socket on cancel
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            runBlocking {
                block("http://127.0.0.1:${serverSocket.localPort}/pack.7z")
            }
        } finally {
            releaseServerLatch.countDown()
            runCatching { serverSocket.close() }
            serverThread.join(1_000L)
        }
    }

    private data class FakeArchiveEntry(
        val pathname: String,
        val bytes: ByteArray,
        val isRegularFile: Boolean = true,
        val isHardlink: Boolean = false,
        val declareSize: Boolean = true,
    )

    private data class SyntheticFixtures(
        val catalog: JaNaiModelCatalogProvider,
        val bwArchiveBytes: ByteArray,
        val colorArchiveBytes: ByteArray,
        val modelPayloads: Map<JaNaiModelVariant, ByteArray>,
        val archivesByUrl: Map<String, ByteArray>,
        val entriesByArchiveName: Map<String, List<FakeArchiveEntry>>,
    )

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = "") { "%02x".format(it.toInt() and 0xFF) }
    }
}
