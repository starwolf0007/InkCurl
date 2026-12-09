package eu.kanade.tachiyomi.ui.reader.upscale

import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.util.lang.Hash
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.manga.model.Manga
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.CopyOnWriteArrayList

class JaNaiUpscaledPageCacheTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `buildJaNaiPageIdentity handles empty url null imageUrl nullable chapter id and re-downloads`() {
        val mangaA = Manga.create().copy(id = 101L, source = 7L)
        val mangaB = Manga.create().copy(id = 202L, source = 7L)

        val chapterA = ChapterImpl().apply {
            id = 55L
            manga_id = 101L
            url = "/series/a/ch1"
            name = "Ch 1"
        }
        val chapterB = ChapterImpl().apply {
            id = 56L
            manga_id = 202L
            url = "/series/b/ch1"
            name = "Ch 1"
        }

        // Offline/local/archive loader pattern: url == "" and imageUrl == null
        val pageA = ReaderPage(index = 0, url = "", imageUrl = null).apply {
            chapter = ReaderChapter(chapterA)
        }
        val pageB = ReaderPage(index = 0, url = "", imageUrl = null).apply {
            chapter = ReaderChapter(chapterB)
        }

        val idA = buildJaNaiPageIdentity(mangaA, pageA)
        val idB = buildJaNaiPageIdentity(mangaB, pageB)
        (idA == idB) shouldBe false

        // Nullable chapter.id with scanlator differentiation
        val scanA = ChapterImpl().apply {
            id = null
            manga_id = 101L
            url = "/ch/1"
            name = "Ch 1"
            scanlator = "ScanA"
        }
        val scanB = ChapterImpl().apply {
            id = null
            manga_id = 101L
            url = "/ch/1"
            name = "Ch 1"
            scanlator = "ScanB"
        }
        val scanIdentityA = buildJaNaiPageIdentity(
            mangaA,
            ReaderPage(0, "", null).apply { chapter = ReaderChapter(scanA) },
        )
        val scanIdentityB = buildJaNaiPageIdentity(
            mangaA,
            ReaderPage(0, "", null).apply { chapter = ReaderChapter(scanB) },
        )
        (scanIdentityA == scanIdentityB) shouldBe false

        // Numeric chapter id "123" vs null id with url "123" never collide
        val numericIdChapter = ChapterImpl().apply {
            id = 123L
            manga_id = 101L
            url = "other"
            name = "Ch"
        }
        val numericUrlChapter = ChapterImpl().apply {
            id = null
            manga_id = 101L
            url = "123"
            name = "Ch"
        }
        val numericIdIdentity = buildJaNaiPageIdentity(
            mangaA,
            ReaderPage(0, "", null).apply { chapter = ReaderChapter(numericIdChapter) },
        )
        val numericUrlIdentity = buildJaNaiPageIdentity(
            mangaA,
            ReaderPage(0, "", null).apply { chapter = ReaderChapter(numericUrlChapter) },
        )
        (numericIdIdentity == numericUrlIdentity) shouldBe false

        // Delimiter injection safety in JaNaiPageCacheKey.toDiskKey()
        val keyOne = JaNaiPageCacheKey(
            sourceId = 1L,
            mangaId = 2L,
            chapterKey = "a|1",
            pageIndex = 2,
            contentSha256 = "abcd",
            variant = JaNaiModelVariant.MANGA_1200P,
        )
        val keyTwo = JaNaiPageCacheKey(
            sourceId = 1L,
            mangaId = 2L,
            chapterKey = "a",
            pageIndex = 1,
            contentSha256 = "2|4:abcd",
            variant = JaNaiModelVariant.MANGA_1200P,
        )
        (keyOne.toDiskKey() == keyTwo.toDiskKey()) shouldBe false
    }

    @Test
    fun `composite key uniqueness isolates all 7 identity and policy fields`() {
        val cache = JaNaiUpscaledPageCache(File(tempDir, "key-isolation"), maxSizeBytes = 1024L * 1024L)
        val basePayload = "upscaled-png-payload-baseline".encodeToByteArray()
        val baseSha = Hash.sha256("original-bytes-v1".encodeToByteArray())
        val baseKey = JaNaiPageCacheKey(
            sourceId = 10L,
            mangaId = 20L,
            chapterKey = "id:300",
            pageIndex = 4,
            contentSha256 = baseSha,
            variant = JaNaiModelVariant.MANGA_1200P,
            policyVersion = JaNaiUpscalePolicy.POLICY_VERSION,
        )

        baseKey.toDiskKey() shouldMatch Regex("^[0-9a-f]{64}$")
        cache.put(baseKey, basePayload) shouldBe true
        cache.get(baseKey) shouldBe basePayload

        val mutatedKeys = listOf(
            baseKey.copy(sourceId = 11L),
            baseKey.copy(mangaId = 21L),
            baseKey.copy(chapterKey = "id:301"),
            baseKey.copy(pageIndex = 5),
            // Chapter re-download changes contentSha256 even when chapter/page metadata stay identical
            baseKey.copy(contentSha256 = Hash.sha256("original-bytes-v2-redownload".encodeToByteArray())),
            baseKey.copy(variant = JaNaiModelVariant.MANGA_1600P),
            baseKey.copy(policyVersion = JaNaiUpscalePolicy.POLICY_VERSION + 1),
        )

        mutatedKeys.forEachIndexed { idx, mutated ->
            mutated.toDiskKey() shouldMatch Regex("^[0-9a-f]{64}$")
            cache.get(mutated) shouldBe null
            val altPayload = "alt-payload-$idx".encodeToByteArray()
            cache.put(mutated, altPayload) shouldBe true
            cache.get(mutated) shouldBe altPayload
        }

        // Original entry remains completely intact
        cache.get(baseKey) shouldBe basePayload
    }

    @Test
    fun `bounded LRU eviction enforces maxSizeBytes and refreshes recency on get`() {
        val maxBytes = 1_200L
        val cache = JaNaiUpscaledPageCache(File(tempDir, "lru"), maxSizeBytes = maxBytes)
        val sha = Hash.sha256("page".encodeToByteArray())
        val k1 = JaNaiPageCacheKey(1L, 1L, "id:1", 0, sha, JaNaiModelVariant.MANGA_1200P)
        val k2 = JaNaiPageCacheKey(1L, 1L, "id:1", 1, sha, JaNaiModelVariant.MANGA_1200P)
        val k3 = JaNaiPageCacheKey(1L, 1L, "id:1", 2, sha, JaNaiModelVariant.MANGA_1200P)

        val p1 = ByteArray(450) { 1 }
        val p2 = ByteArray(450) { 2 }
        val p3 = ByteArray(450) { 3 }

        cache.put(k1, p1) shouldBe true
        cache.put(k2, p2) shouldBe true
        cache.cacheSizeBytes() shouldBeLessThanOrEqual maxBytes

        // Touch k1 so k2 becomes least recently used
        cache.get(k1) shouldBe p1

        // Adding k3 exceeds 1,200 B (each entry is 28B header + 450B = 478B; 3 * 478 = 1,434 > 1,200)
        cache.put(k3, p3) shouldBe true
        cache.cacheSizeBytes() shouldBeLessThanOrEqual maxBytes
        cache.get(k2) shouldBe null
        cache.get(k1) shouldBe p1
        cache.get(k3) shouldBe p3

        // Empty and oversized payloads are rejected cleanly without evicting existing items
        cache.put(k1.copy(pageIndex = 98), ByteArray(0)) shouldBe false
        cache.put(k1.copy(pageIndex = 99), ByteArray(2_000) { 9 }) shouldBe false
        cache.get(k1) shouldBe p1
        cache.get(k3) shouldBe p3
    }

    @Test
    fun `clear and cacheSizeBytes handle cold uninitialized directories and reopen cleanly`() {
        val cacheDir = File(tempDir, "cold-nonexistent/janai_upscaled_cache")
        val cache = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 1024L * 1024L)

        cache.cacheSizeBytes() shouldBe 0L
        cache.mightContainEntries() shouldBe false
        cacheDir.exists() shouldBe false

        val key = JaNaiPageCacheKey(
            sourceId = 1L,
            mangaId = 2L,
            chapterKey = "id:3",
            pageIndex = 0,
            contentSha256 = Hash.sha256("src".encodeToByteArray()),
            variant = JaNaiModelVariant.MANGA_1200P,
        )
        val payload = "encoded-png-bytes".encodeToByteArray()
        cache.put(key, payload) shouldBe true
        cache.cacheSizeBytes() shouldBeGreaterThan 0L
        cache.mightContainEntries() shouldBe true

        // Fresh cold instance pointing at same dir sees entries and clears without prior reader use
        val coldInstance = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 1024L * 1024L)
        coldInstance.mightContainEntries() shouldBe true
        coldInstance.cacheSizeBytes() shouldBeGreaterThan 0L
        coldInstance.clear()
        coldInstance.cacheSizeBytes() shouldBe 0L
        coldInstance.mightContainEntries() shouldBe false
        coldInstance.get(key) shouldBe null

        // Same cleared instance can be reused immediately without IllegalStateException("cache is closed")
        val nextKey = key.copy(pageIndex = 1)
        val nextPayload = "reopened-after-clear".encodeToByteArray()
        coldInstance.put(nextKey, nextPayload) shouldBe true
        coldInstance.get(nextKey) shouldBe nextPayload
    }

    @Test
    fun `pre-decode lookup completes under 30ms and verifies variant policyVersion and corruption`() {
        val cacheDir = File(tempDir, "predecode")
        val cache = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 16L * 1024L * 1024L)
        val identity = JaNaiPageIdentity(sourceId = 5L, mangaId = 42L, chapterKey = "id:777", pageIndex = 3)
        val contentSha = Hash.sha256("raw-manga-page".encodeToByteArray())
        val payload = ByteArray(1_500_000) { idx -> (idx and 0xFF).toByte() }
        val key = JaNaiPageCacheKey(
            sourceId = identity.sourceId,
            mangaId = identity.mangaId,
            chapterKey = identity.chapterKey,
            pageIndex = identity.pageIndex,
            contentSha256 = contentSha,
            variant = JaNaiModelVariant.MANGA_1200P,
            policyVersion = JaNaiUpscalePolicy.POLICY_VERSION,
        )

        cache.putWithMetadata(
            key = key,
            encodedBytes = payload,
            sourceWidth = 784,
            sourceHeight = 1145,
            isGrayscale = true,
        ) shouldBe true

        // Warm revisit timing (< 30 ms)
        val t0 = System.nanoTime()
        val warmHit = cache.findPreDecodeMatch(identity, contentSha, JaNaiUpscalePolicy.POLICY_VERSION)
        val warmElapsedMs = (System.nanoTime() - t0) / 1_000_000L
        warmHit shouldNotBe null
        warmHit!!.variant shouldBe JaNaiModelVariant.MANGA_1200P
        warmHit.policyVersion shouldBe JaNaiUpscalePolicy.POLICY_VERSION
        warmHit.sourceWidth shouldBe 784
        warmHit.sourceHeight shouldBe 1145
        warmHit.isGrayscale shouldBe true
        warmHit.encodedBytes shouldBe payload
        warmElapsedMs shouldBeLessThan 30L

        // Cold instance (empty variantIndex) hits via 4-variant DiskLruCache probe
        val coldCache = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 16L * 1024L * 1024L)
        val coldHit = coldCache.findPreDecodeMatch(identity, contentSha, JaNaiUpscalePolicy.POLICY_VERSION)
        coldHit shouldNotBe null
        coldHit!!.variant shouldBe JaNaiModelVariant.MANGA_1200P
        coldHit.encodedBytes shouldBe payload

        // Mismatched expectedVariant or policyVersion rejects cleanly
        coldCache.findPreDecodeMatch(
            identity = identity,
            contentSha256 = contentSha,
            policyVersion = JaNaiUpscalePolicy.POLICY_VERSION,
            expectedVariant = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
        ) shouldBe null
        coldCache.findPreDecodeMatch(
            identity = identity,
            contentSha256 = contentSha,
            policyVersion = JaNaiUpscalePolicy.POLICY_VERSION + 1,
        ) shouldBe null
        // Still intact for valid policy version
        coldCache.get(key) shouldBe payload

        // Corrupt the stored file header/payload on disk and verify rejection + cleanup
        val entryFile = File(cacheDir, "${key.toDiskKey()}.0")
        entryFile.exists() shouldBe true
        RandomAccessFile(entryFile, "rw").use { raf ->
            raf.seek(0)
            raf.writeBytes("BAD!")
        }
        coldCache.get(key) shouldBe null
        coldCache.findPreDecodeMatch(identity, contentSha, JaNaiUpscalePolicy.POLICY_VERSION) shouldBe null
    }

    @Test
    fun `JaNaiModelManager clearModels releases upscaler then clears cache before deleting model files`() {
        val modelsDir = File(tempDir, "models-clear-order")
        val cacheDir = File(tempDir, "cache-clear-order")
        modelsDir.mkdirs()

        val modelBytes = "synthetic-onnx-weights".encodeToByteArray()
        val modelSpec = JaNaiModelSpec(
            variant = JaNaiModelVariant.MANGA_1200P,
            pack = JaNaiModelPack.MANGA_BW,
            fileName = JaNaiModelVariant.MANGA_1200P.fileName,
            sizeBytes = modelBytes.size.toLong(),
            sha256 = Hash.sha256(modelBytes),
        )
        val packSpec = JaNaiPackSpec(
            pack = JaNaiModelPack.MANGA_BW,
            archiveFileName = JaNaiModelPack.MANGA_BW.archiveFileName,
            downloadUrl = JaNaiModelPack.MANGA_BW.downloadUrl,
            archiveSizeBytes = modelBytes.size.toLong(),
            archiveSha256 = modelSpec.sha256,
            models = listOf(modelSpec),
        )
        val catalog = object : JaNaiModelCatalogProvider {
            override fun packs(): List<JaNaiPackSpec> = listOf(packSpec)
            override fun packSpec(pack: JaNaiModelPack): JaNaiPackSpec = packSpec
            override fun modelSpec(variant: JaNaiModelVariant): JaNaiModelSpec = modelSpec
            override fun modelsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec> = listOf(modelSpec)
        }
        val noOpDownloader = object : JaNaiPackDownloader {
            override suspend fun download(
                url: String,
                destinationPartFile: File,
                maxAllowedBytes: Long,
                onProgress: (Long, Long?) -> Unit,
            ) = Unit
        }
        val noOpExtractor = object : JaNaiArchiveEntrySource {
            override fun forEachEntry(
                archiveFile: File,
                onCheckCancelled: () -> Unit,
                onEntry: (JaNaiArchiveEntryMeta, () -> InputStream) -> Unit,
            ) = Unit
        }
        val spaceOk = object : JaNaiDiskSpaceChecker {
            override fun usableBytes(directory: File): Long = Long.MAX_VALUE
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val coordinator = JaNaiUpscaleCoordinator()
            val cache = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 1024L * 1024L)
            val manager = JaNaiModelManager(
                modelsDir = modelsDir,
                packDownloader = noOpDownloader,
                archiveEntrySource = noOpExtractor,
                diskSpaceChecker = spaceOk,
                scope = scope,
                ioDispatcher = Dispatchers.IO,
                catalog = catalog,
                storageSafetyMarginBytes = 0L,
            )

            val events = CopyOnWriteArrayList<String>()
            val installedFile = manager.modelFileFor(JaNaiModelVariant.MANGA_1200P)
            installedFile.writeBytes(modelBytes)
            manager.refreshStatus()
            manager.isModelInstalled(JaNaiModelVariant.MANGA_1200P) shouldBe true

            val cachedKey = JaNaiPageCacheKey(
                sourceId = 1L,
                mangaId = 2L,
                chapterKey = "id:3",
                pageIndex = 0,
                contentSha256 = Hash.sha256("page".encodeToByteArray()),
                variant = JaNaiModelVariant.MANGA_1200P,
            )
            cache.put(cachedKey, "upscaled".encodeToByteArray()) shouldBe true

            coordinator.bindUpscaler(
                onRelease = {
                    installedFile.exists() shouldBe true
                    events += "release_upscaler"
                },
                onTrim = {},
            )
            manager.registerCleanupHook {
                installedFile.exists() shouldBe true
                coordinator.releaseUpscaler()
                cache.clear()
                events += "clear_cache"
            }

            runBlocking {
                manager.clearModels()
            }

            events shouldBe listOf("release_upscaler", "clear_cache")
            cache.cacheSizeBytes() shouldBe 0L
            cache.get(cachedKey) shouldBe null
            manager.hasAnyInstalledModel() shouldBe false
            installedFile.exists() shouldBe false

            // Repeat with coordinator unbound (simulating WebGpuViewer never opened): cache still clears
            val freshCoordinator = JaNaiUpscaleCoordinator()
            val freshCache = JaNaiUpscaledPageCache(cacheDir, maxSizeBytes = 1024L * 1024L)
            val freshManager = JaNaiModelManager(
                modelsDir = modelsDir,
                packDownloader = noOpDownloader,
                archiveEntrySource = noOpExtractor,
                diskSpaceChecker = spaceOk,
                scope = scope,
                ioDispatcher = Dispatchers.IO,
                catalog = catalog,
                storageSafetyMarginBytes = 0L,
            )
            installedFile.writeBytes(modelBytes)
            freshCache.put(cachedKey, "upscaled-2".encodeToByteArray()) shouldBe true
            freshManager.registerCleanupHook {
                freshCoordinator.releaseUpscaler()
                freshCache.clear()
            }

            runBlocking {
                freshManager.clearModels()
            }

            freshCache.cacheSizeBytes() shouldBe 0L
            freshCache.get(cachedKey) shouldBe null
            installedFile.exists() shouldBe false
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `concurrent put get findPreDecodeMatch cacheSizeBytes and clear stay thread-safe`() {
        runBlocking {
            val maxSize = 64L * 1024L
            val cache = JaNaiUpscaledPageCache(File(tempDir, "concurrent"), maxSizeBytes = maxSize)
            val errors = CopyOnWriteArrayList<Throwable>()

            val jobs = (0 until 8).map { worker ->
                launch(Dispatchers.IO) {
                    try {
                        repeat(25) { iter ->
                            val identity = JaNaiPageIdentity(
                                sourceId = 1L,
                                mangaId = worker.toLong(),
                                chapterKey = "id:$worker",
                                pageIndex = iter % 6,
                            )
                            val sha = Hash.sha256("raw-$worker-$iter".encodeToByteArray())
                            val key = JaNaiPageCacheKey(
                                sourceId = identity.sourceId,
                                mangaId = identity.mangaId,
                                chapterKey = identity.chapterKey,
                                pageIndex = identity.pageIndex,
                                contentSha256 = sha,
                                variant = JaNaiModelVariant.MANGA_1200P,
                            )
                            val bytes = ByteArray(1024) { ((worker + iter) and 0xFF).toByte() }
                            cache.putWithMetadata(key, bytes, 784, 1145, true)
                            cache.get(key)
                            cache.findPreDecodeMatch(identity, sha, JaNaiUpscalePolicy.POLICY_VERSION)
                            cache.cacheSizeBytes() shouldBeLessThanOrEqual maxSize
                            if (worker == 0 && iter == 12) {
                                cache.clear()
                            }
                        }
                    } catch (t: Throwable) {
                        errors += t
                    }
                }
            }
            jobs.joinAll()

            errors shouldBe emptyList()
            cache.cacheSizeBytes() shouldBeLessThanOrEqual maxSize
        }
    }
}
