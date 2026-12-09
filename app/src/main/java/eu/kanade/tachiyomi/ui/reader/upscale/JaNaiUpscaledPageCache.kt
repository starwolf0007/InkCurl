package eu.kanade.tachiyomi.ui.reader.upscale

import android.content.Context
import com.jakewharton.disklrucache.DiskLruCache
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceProfile
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import eu.kanade.tachiyomi.util.lang.Hash
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class JaNaiPageIdentity(
    val sourceId: Long,
    val mangaId: Long,
    val chapterKey: String,
    val pageIndex: Int,
)

data class JaNaiPageCacheKey(
    val sourceId: Long,
    val mangaId: Long,
    val chapterKey: String,
    val pageIndex: Int,
    val contentSha256: String,
    val variant: JaNaiModelVariant,
    val policyVersion: Int = JaNaiUpscalePolicy.POLICY_VERSION,
) {
    fun toDiskKey(): String {
        val normalizedSha = contentSha256.lowercase()
        val canonical = buildString(128) {
            append("jnc2")
            append('|').append(sourceId)
            append('|').append(mangaId)
            append('|').append(chapterKey.length).append(':').append(chapterKey)
            append('|').append(pageIndex)
            append('|').append(normalizedSha.length).append(':').append(normalizedSha)
            append('|').append(variant.name.length).append(':').append(variant.name)
            append('|').append(policyVersion)
        }
        return Hash.sha256(canonical.toByteArray(Charsets.UTF_8))
    }
}

data class JaNaiCachedPage(
    val variant: JaNaiModelVariant,
    val policyVersion: Int,
    val encodedBytes: ByteArray,
    val sourceWidth: Int = -1,
    val sourceHeight: Int = -1,
    val isGrayscale: Boolean? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is JaNaiCachedPage) return false
        return variant == other.variant &&
            policyVersion == other.policyVersion &&
            encodedBytes.contentEquals(other.encodedBytes) &&
            sourceWidth == other.sourceWidth &&
            sourceHeight == other.sourceHeight &&
            isGrayscale == other.isGrayscale
    }

    override fun hashCode(): Int {
        var result = variant.hashCode()
        result = 31 * result + policyVersion
        result = 31 * result + encodedBytes.contentHashCode()
        result = 31 * result + sourceWidth
        result = 31 * result + sourceHeight
        result = 31 * result + (isGrayscale?.hashCode() ?: 0)
        return result
    }
}

/**
 * Builds a collision-free [JaNaiPageIdentity] across all InkCurl page loaders, including
 * offline/local/archive loaders where [ReaderPage.url] is `""` and [ReaderPage.imageUrl] is `null`.
 */
fun buildJaNaiPageIdentity(
    manga: Manga?,
    readerPage: ReaderPage,
): JaNaiPageIdentity {
    val dbChapter = runCatching { readerPage.chapter.chapter }.getOrNull()
    val sourceId = manga?.source ?: -1L
    val mangaId = manga?.id ?: dbChapter?.manga_id ?: -1L
    val chapterKey = when {
        dbChapter?.id != null -> "id:${dbChapter.id}"
        dbChapter != null -> buildString {
            val url = runCatching { dbChapter.url }.getOrDefault("")
            val scanlator = runCatching { dbChapter.scanlator }.getOrNull()
            append("url:")
            append(url)
            if (!scanlator.isNullOrEmpty()) {
                append("|scan:")
                append(scanlator)
            }
        }
        else -> "page_url:${readerPage.url}"
    }
    return JaNaiPageIdentity(
        sourceId = sourceId,
        mangaId = mangaId,
        chapterKey = chapterKey,
        pageIndex = readerPage.index,
    )
}

/**
 * Bounded disk cache for 2x JaNai-upscaled PNG pages under `cacheDir/janai_upscaled_cache`.
 *
 * Uses a single `DiskLruCache` entry per key (`valueCount = 1`) prefixed with a 28-byte big-endian
 * metadata header (`JNC2`) so revisits confirm `(variant, policyVersion, sourceWidth, sourceHeight,
 * isGrayscale)` and return upscaled bytes before invoking `BitmapFactory` or ONNX Runtime.
 */
@SingleIn(AppScope::class)
class JaNaiUpscaledPageCache internal constructor(
    private val cacheDir: File,
    private val maxSizeBytesProvider: () -> Long,
) {

    @Inject
    constructor(context: Context) : this(
        cacheDir = File(context.cacheDir, CACHE_DIR_NAME),
        maxSizeBytesProvider = { resolveMaxCacheBytes(context) },
    )

    internal constructor(
        cacheDir: File,
        maxSizeBytes: Long = DEFAULT_MAX_SIZE_BYTES,
    ) : this(
        cacheDir = cacheDir,
        maxSizeBytesProvider = { maxSizeBytes },
    )

    private data class PreDecodeLookupKey(
        val sourceId: Long,
        val mangaId: Long,
        val chapterKey: String,
        val pageIndex: Int,
        val contentSha256: String,
        val policyVersion: Int,
    )

    private val cacheLock = Any()

    private var diskCache: DiskLruCache? = null
    private var resolvedMaxSizeBytes: Long = -1L

    private val variantIndex = object : LinkedHashMap<PreDecodeLookupKey, JaNaiModelVariant>(256, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<PreDecodeLookupKey, JaNaiModelVariant>?,
        ): Boolean = size > MAX_VARIANT_INDEX_ENTRIES
    }

    fun get(key: JaNaiPageCacheKey): ByteArray? {
        synchronized(cacheLock) {
            if (!hasCacheOrJournalLocked()) return null
            val cache = getOrOpenCacheLocked() ?: return null
            val entry = readEntryLocked(
                cache = cache,
                diskKey = key.toDiskKey(),
                expectedVariant = key.variant,
                expectedPolicyVersion = key.policyVersion,
                lookupKeyToEvict = key.toLookupKey(),
            )
            return entry?.encodedBytes
        }
    }

    fun put(
        key: JaNaiPageCacheKey,
        encodedBytes: ByteArray,
    ): Boolean = putWithMetadata(
        key = key,
        encodedBytes = encodedBytes,
        sourceWidth = -1,
        sourceHeight = -1,
        isGrayscale = null,
    )

    internal fun putWithMetadata(
        key: JaNaiPageCacheKey,
        encodedBytes: ByteArray,
        sourceWidth: Int,
        sourceHeight: Int,
        isGrayscale: Boolean?,
    ): Boolean {
        if (encodedBytes.isEmpty()) return false
        synchronized(cacheLock) {
            val maxSize = resolveMaxSizeLocked()
            val totalEntryBytes = HEADER_SIZE_BYTES.toLong() + encodedBytes.size.toLong()
            if (maxSize <= HEADER_SIZE_BYTES || totalEntryBytes > maxSize) return false

            val header = encodeHeader(
                policyVersion = key.policyVersion,
                variant = key.variant,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                isGrayscale = isGrayscale,
                payloadLength = encodedBytes.size,
            )
            val diskKey = key.toDiskKey()

            repeat(2) { attempt ->
                val cache = getOrOpenCacheLocked() ?: return false
                var editor: DiskLruCache.Editor? = null
                try {
                    editor = cache.edit(diskKey) ?: return false
                    editor.newOutputStream(ENTRY_INDEX).use { out ->
                        out.write(header)
                        out.write(encodedBytes)
                    }
                    editor.commit()
                    cache.flush()
                    variantIndex[key.toLookupKey()] = key.variant
                    return true
                } catch (e: IOException) {
                    runCatching { editor?.abort() }
                    logcat(LogPriority.WARN, e) {
                        "Failed writing JaNai cache entry (attempt ${attempt + 1})"
                    }
                    resetBrokenCacheLocked()
                } catch (t: Throwable) {
                    runCatching { editor?.abort() }
                    throw t
                }
            }
            return false
        }
    }

    fun findPreDecodeMatch(
        identity: JaNaiPageIdentity,
        contentSha256: String,
        policyVersion: Int = JaNaiUpscalePolicy.POLICY_VERSION,
        expectedVariant: JaNaiModelVariant? = null,
    ): JaNaiCachedPage? {
        if (contentSha256.isBlank()) return null
        val normalizedSha = contentSha256.lowercase()
        synchronized(cacheLock) {
            if (!hasCacheOrJournalLocked()) return null
            val cache = getOrOpenCacheLocked() ?: return null
            val lookupKey = PreDecodeLookupKey(
                sourceId = identity.sourceId,
                mangaId = identity.mangaId,
                chapterKey = identity.chapterKey,
                pageIndex = identity.pageIndex,
                contentSha256 = normalizedSha,
                policyVersion = policyVersion,
            )

            if (expectedVariant != null) {
                val diskKey = buildKey(identity, normalizedSha, expectedVariant, policyVersion).toDiskKey()
                return readEntryLocked(
                    cache = cache,
                    diskKey = diskKey,
                    expectedVariant = expectedVariant,
                    expectedPolicyVersion = policyVersion,
                    lookupKeyToEvict = lookupKey,
                )
            }

            val indexedVariant = variantIndex[lookupKey]
            if (indexedVariant != null) {
                val diskKey = buildKey(identity, normalizedSha, indexedVariant, policyVersion).toDiskKey()
                val hit = readEntryLocked(
                    cache = cache,
                    diskKey = diskKey,
                    expectedVariant = indexedVariant,
                    expectedPolicyVersion = policyVersion,
                    lookupKeyToEvict = lookupKey,
                )
                if (hit != null) return hit
                variantIndex.remove(lookupKey)
            }

            for (candidate in JaNaiModelVariant.entries) {
                if (candidate == indexedVariant) continue
                val diskKey = buildKey(identity, normalizedSha, candidate, policyVersion).toDiskKey()
                val hit = readEntryLocked(
                    cache = cache,
                    diskKey = diskKey,
                    expectedVariant = candidate,
                    expectedPolicyVersion = policyVersion,
                    lookupKeyToEvict = lookupKey,
                )
                if (hit != null) {
                    variantIndex[lookupKey] = candidate
                    return hit
                }
            }

            return null
        }
    }

    fun mightContainEntries(): Boolean {
        synchronized(cacheLock) {
            val current = diskCache
            if (current != null && !current.isClosed) {
                return current.size() > 0L
            }
            return hasJournalFiles()
        }
    }

    fun cacheSizeBytes(): Long {
        synchronized(cacheLock) {
            val current = diskCache
            if (current != null && !current.isClosed) {
                return current.size()
            }
            if (!hasJournalFiles()) {
                return 0L
            }
            return getOrOpenCacheLocked()?.size() ?: 0L
        }
    }

    fun clear() {
        synchronized(cacheLock) {
            variantIndex.clear()
            val current = diskCache
            diskCache = null
            if (current != null && !current.isClosed) {
                runCatching { current.delete() }
            }
            if (cacheDir.exists()) {
                cacheDir.listFiles()?.forEach { child ->
                    runCatching { child.deleteRecursively() }
                }
            }
        }
    }

    private fun buildKey(
        identity: JaNaiPageIdentity,
        normalizedSha: String,
        variant: JaNaiModelVariant,
        policyVersion: Int,
    ): JaNaiPageCacheKey = JaNaiPageCacheKey(
        sourceId = identity.sourceId,
        mangaId = identity.mangaId,
        chapterKey = identity.chapterKey,
        pageIndex = identity.pageIndex,
        contentSha256 = normalizedSha,
        variant = variant,
        policyVersion = policyVersion,
    )

    private fun JaNaiPageCacheKey.toLookupKey(): PreDecodeLookupKey = PreDecodeLookupKey(
        sourceId = sourceId,
        mangaId = mangaId,
        chapterKey = chapterKey,
        pageIndex = pageIndex,
        contentSha256 = contentSha256.lowercase(),
        policyVersion = policyVersion,
    )

    private fun hasJournalFiles(): Boolean =
        File(cacheDir, JOURNAL_FILE).exists() || File(cacheDir, JOURNAL_BACKUP_FILE).exists()

    private fun hasCacheOrJournalLocked(): Boolean {
        val current = diskCache
        return (current != null && !current.isClosed) || hasJournalFiles()
    }

    private fun resolveMaxSizeLocked(): Long {
        if (resolvedMaxSizeBytes <= 0L) {
            resolvedMaxSizeBytes = maxSizeBytesProvider().coerceAtLeast(0L)
        }
        return resolvedMaxSizeBytes
    }

    private fun getOrOpenCacheLocked(): DiskLruCache? {
        val existing = diskCache
        if (existing != null && !existing.isClosed) {
            return existing
        }
        val maxSize = resolveMaxSizeLocked()
        if (maxSize <= 0L) return null
        return try {
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            DiskLruCache.open(cacheDir, CACHE_APP_VERSION, VALUE_COUNT, maxSize).also {
                diskCache = it
            }
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Failed to open JaNai page disk cache at ${cacheDir.absolutePath}" }
            null
        }
    }

    private fun resetBrokenCacheLocked() {
        val current = diskCache
        diskCache = null
        if (current != null && !current.isClosed) {
            runCatching { current.close() }
        }
    }

    private fun readEntryLocked(
        cache: DiskLruCache,
        diskKey: String,
        expectedVariant: JaNaiModelVariant,
        expectedPolicyVersion: Int,
        lookupKeyToEvict: PreDecodeLookupKey,
    ): JaNaiCachedPage? {
        val snapshot = try {
            cache.get(diskKey)
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Failed reading JaNai cache entry $diskKey" }
            return null
        } ?: return null

        var removeCorrupt = false
        try {
            val totalLength = snapshot.getLength(ENTRY_INDEX)
            if (totalLength <= HEADER_SIZE_BYTES || totalLength > Int.MAX_VALUE.toLong()) {
                removeCorrupt = true
                return null
            }

            val headerBytes = ByteArray(HEADER_SIZE_BYTES)
            return snapshot.getInputStream(ENTRY_INDEX).use { input ->
                if (!readFully(input, headerBytes, HEADER_SIZE_BYTES)) {
                    removeCorrupt = true
                    return@use null
                }
                val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.BIG_ENDIAN)
                val magic = buf.getInt()
                if (magic != HEADER_MAGIC) {
                    removeCorrupt = true
                    return@use null
                }
                val policyVersion = buf.getInt()
                val variantId = buf.getInt()
                val sourceWidth = buf.getInt()
                val sourceHeight = buf.getInt()
                val colorFlag = buf.get().toInt()
                buf.get() // reserved
                buf.get() // reserved
                buf.get() // reserved
                val payloadLength = buf.getInt()

                val parsedVariant = variantFromId(variantId)
                if (parsedVariant == null ||
                    payloadLength <= 0 ||
                    totalLength != HEADER_SIZE_BYTES.toLong() + payloadLength.toLong()
                ) {
                    removeCorrupt = true
                    return@use null
                }
                if (parsedVariant != expectedVariant) {
                    removeCorrupt = true
                    return@use null
                }
                if (policyVersion != expectedPolicyVersion) {
                    return@use null
                }

                val isGrayscale = when (colorFlag) {
                    COLOR_FLAG_GRAYSCALE -> true
                    COLOR_FLAG_COLOR -> false
                    else -> null
                }

                val payload = ByteArray(payloadLength)
                if (!readFully(input, payload, payloadLength) || input.read() != -1) {
                    removeCorrupt = true
                    return@use null
                }

                JaNaiCachedPage(
                    variant = parsedVariant,
                    policyVersion = policyVersion,
                    encodedBytes = payload,
                    sourceWidth = sourceWidth,
                    sourceHeight = sourceHeight,
                    isGrayscale = isGrayscale,
                )
            }
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Error decoding JaNai cache entry $diskKey" }
            removeCorrupt = true
            return null
        } finally {
            snapshot.close()
            if (removeCorrupt) {
                variantIndex.remove(lookupKeyToEvict)
                runCatching { cache.remove(diskKey) }
            }
        }
    }

    private fun readFully(input: InputStream, dest: ByteArray, length: Int): Boolean {
        var offset = 0
        while (offset < length) {
            val read = input.read(dest, offset, length - offset)
            if (read <= 0) return false
            offset += read
        }
        return true
    }

    private fun encodeHeader(
        policyVersion: Int,
        variant: JaNaiModelVariant,
        sourceWidth: Int,
        sourceHeight: Int,
        isGrayscale: Boolean?,
        payloadLength: Int,
    ): ByteArray {
        val colorFlag: Byte = when (isGrayscale) {
            true -> COLOR_FLAG_GRAYSCALE.toByte()
            false -> COLOR_FLAG_COLOR.toByte()
            null -> COLOR_FLAG_UNSPECIFIED.toByte()
        }
        return ByteBuffer.allocate(HEADER_SIZE_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(HEADER_MAGIC)
            .putInt(policyVersion)
            .putInt(variantToId(variant))
            .putInt(sourceWidth)
            .putInt(sourceHeight)
            .put(colorFlag)
            .put(0)
            .put(0)
            .put(0)
            .putInt(payloadLength)
            .array()
    }

    companion object {
        const val CACHE_DIR_NAME = "janai_upscaled_cache"
        const val DEFAULT_MAX_SIZE_BYTES = 256L * 1024L * 1024L
        const val FLAGSHIP_MAX_SIZE_BYTES = 512L * 1024L * 1024L

        internal const val CACHE_APP_VERSION = 2
        internal const val VALUE_COUNT = 1
        internal const val HEADER_SIZE_BYTES = 28
        internal const val HEADER_MAGIC = 0x4A4E4332 // "JNC2"

        private const val ENTRY_INDEX = 0
        private const val MAX_VARIANT_INDEX_ENTRIES = 2048
        private const val JOURNAL_FILE = "journal"
        private const val JOURNAL_BACKUP_FILE = "journal.bkp"

        private const val COLOR_FLAG_UNSPECIFIED = -1
        private const val COLOR_FLAG_COLOR = 0
        private const val COLOR_FLAG_GRAYSCALE = 1

        internal fun resolveMaxCacheBytes(context: Context): Long {
            val tier = runCatching { DevicePerformanceProfile.fromContext(context).tier }
                .getOrDefault(DevicePerformanceTier.CONSTRAINED)
            return if (tier == DevicePerformanceTier.FLAGSHIP) {
                FLAGSHIP_MAX_SIZE_BYTES
            } else {
                DEFAULT_MAX_SIZE_BYTES
            }
        }

        internal fun variantToId(variant: JaNaiModelVariant): Int = when (variant) {
            JaNaiModelVariant.MANGA_1200P -> 1
            JaNaiModelVariant.MANGA_1600P -> 2
            JaNaiModelVariant.MANGA_1920P -> 3
            // 4 was the retired FDAT_M color model; never reuse it.
            JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S -> 5
            JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S -> 6
        }

        internal fun variantFromId(id: Int): JaNaiModelVariant? = when (id) {
            1 -> JaNaiModelVariant.MANGA_1200P
            2 -> JaNaiModelVariant.MANGA_1600P
            3 -> JaNaiModelVariant.MANGA_1920P
            5 -> JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S
            6 -> JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S
            else -> null
        }
    }
}
