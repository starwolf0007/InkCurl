package eu.kanade.tachiyomi.data.cache

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Class used to create cover cache.
 * It is used to store the covers of the library.
 * Names of files are created with the md5 of the thumbnail URL.
 *
 * @param context the application context.
 * @constructor creates an instance of the cover cache.
 */
@Inject
@SingleIn(AppScope::class)
class CoverCache(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
) {

    companion object {
        private const val COVERS_DIR = "covers"
        private const val CUSTOM_COVERS_DIR = "covers/custom"
        private val COVER_FILENAME = Regex("[0-9a-f]{32}")
        private const val LOOKUP_CACHE_MAX_SIZE = 4096
    }

    /**
     * Cache directory used for cache management.
     */
    private val cacheDir by lazy { getCacheDir(COVERS_DIR) }

    private val customCoverCacheDir by lazy {
        File(context.filesDir, CUSTOM_COVERS_DIR).also { it.mkdirs() }
    }

    private val customCoverDiskLock = Any()

    private fun legacyCustomCoverDir(): File? =
        context.getExternalFilesDir(null)?.let { File(it, CUSTOM_COVERS_DIR) }

    private val customCoverNames = mutableSetOf<String>()

    // Deleted while the directory was being listed, so the listing may still contain them
    private val deletedWhileIndexing = mutableSetOf<String>()

    @Volatile
    private var customCoversIndexed = false

    internal val isCustomCoversIndexedForTest: Boolean
        get() = customCoversIndexed

    @Volatile
    private var hasAnyCustomCovers = false

    private val customCoverLookupCache = ConcurrentHashMap<Long, Boolean>()

    init {
        scope.launch {
            legacyCustomCoverDir()?.listFiles()?.forEach { legacy ->
                if (COVER_FILENAME.matches(legacy.name)) {
                    synchronized(customCoverDiskLock) {
                        migrateCustomCover(legacy, File(customCoverCacheDir, legacy.name))
                    }
                }
            }
            val names = customCoverCacheDir.listFiles().orEmpty()
                .filter { COVER_FILENAME.matches(it.name) && it.isFile }
                .map { it.name }
            synchronized(customCoverNames) {
                names.filterNotTo(customCoverNames) { it in deletedWhileIndexing }
                deletedWhileIndexing.clear()
                hasAnyCustomCovers = customCoverNames.isNotEmpty()
                customCoverLookupCache.clear()
                customCoversIndexed = true
            }
        }
    }

    /**
     * Returns the cover from cache.
     *
     * @param mangaThumbnailUrl thumbnail url for the manga.
     * @return cover image.
     */
    fun getCoverFile(mangaThumbnailUrl: String?): File? {
        return mangaThumbnailUrl?.let {
            File(cacheDir, DiskUtil.hashKeyForDisk(it))
        }
    }

    /**
     * Returns the custom cover from cache.
     *
     * @param mangaId the manga id.
     * @return cover image.
     */
    fun getCustomCoverFile(mangaId: Long?): File {
        val file = customCoverFile(mangaId)
        // Keep covers available to the image loader while the background migration is running.
        if (!customCoversIndexed && !file.exists()) {
            synchronized(customCoverDiskLock) {
                legacyCustomCoverDir()?.let { migrateCustomCover(File(it, file.name), file) }
            }
        }
        return file
    }

    fun hasCustomCover(mangaId: Long?): Boolean {
        if (!customCoversIndexed) {
            val file = customCoverFile(mangaId)
            return legacyCustomCoverDir()?.let { File(it, file.name).isFile } == true || file.isFile
        }
        if (!hasAnyCustomCovers) return false
        if (mangaId != null) {
            customCoverLookupCache[mangaId]?.let { return it }
        }
        val fileName = DiskUtil.hashKeyForDisk(mangaId.toString())
        val present = synchronized(customCoverNames) {
            hasAnyCustomCovers && fileName in customCoverNames
        }
        if (mangaId != null) {
            if (customCoverLookupCache.size >= LOOKUP_CACHE_MAX_SIZE) {
                customCoverLookupCache.clear()
            }
            customCoverLookupCache[mangaId] = present
        }
        return present
    }

    /**
     * Saves the given stream as the manga's custom cover to cache.
     *
     * @param manga the manga.
     * @param inputStream the stream to copy.
     * @throws IOException if there's any error.
     */
    @Throws(IOException::class)
    fun setCustomCoverToCache(manga: Manga, inputStream: InputStream) {
        synchronized(customCoverDiskLock) {
            val file = customCoverFile(manga.id)
            writeCustomCover(file) { temp ->
                temp.outputStream().use { inputStream.copyTo(it) }
            }
            legacyCustomCoverDir()?.let { removeLegacyCopy(File(it, file.name)) }
            synchronized(customCoverNames) {
                customCoverNames.add(file.name)
                deletedWhileIndexing.remove(file.name)
                hasAnyCustomCovers = true
                customCoverLookupCache[manga.id] = true
            }
        }
    }

    /**
     * Delete the cover files of the manga from the cache.
     *
     * @param manga the manga.
     * @param deleteCustomCover whether the custom cover should be deleted.
     * @return number of files that were deleted.
     */
    fun deleteFromCache(manga: Manga, deleteCustomCover: Boolean = false): Int {
        var deleted = 0

        getCoverFile(manga.thumbnailUrl)?.let {
            if (it.exists() && it.delete()) ++deleted
        }

        if (deleteCustomCover) {
            if (deleteCustomCover(manga.id)) ++deleted
        }

        return deleted
    }

    /**
     * Delete custom cover of the manga from the cache
     *
     * @param mangaId the manga id.
     * @return whether the cover was deleted.
     */
    fun deleteCustomCover(mangaId: Long?): Boolean = synchronized(customCoverDiskLock) {
        val file = customCoverFile(mangaId)
        val legacy = legacyCustomCoverDir()?.let { File(it, file.name) }
        val deleted = try {
            // Delete the legacy copy first so it cannot replace a cover the user removed.
            val deletedLegacy = legacy != null && Files.deleteIfExists(legacy.toPath())
            Files.deleteIfExists(file.toPath()) || deletedLegacy
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Failed to delete custom cover" }
            return@synchronized false
        }
        synchronized(customCoverNames) {
            customCoverNames.remove(file.name)
            if (!customCoversIndexed) deletedWhileIndexing.add(file.name)
            hasAnyCustomCovers = customCoverNames.isNotEmpty()
            if (mangaId != null) {
                customCoverLookupCache[mangaId] = false
            } else {
                customCoverLookupCache.clear()
            }
        }
        deleted
    }

    private fun customCoverFile(mangaId: Long?): File =
        File(customCoverCacheDir, DiskUtil.hashKeyForDisk(mangaId.toString()))

    // Called under customCoverDiskLock to serialize migration with cover edits and deletion.
    private fun migrateCustomCover(legacy: File, file: File) {
        val source = legacy.toPath()
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return
        try {
            if (!file.isFile) {
                writeCustomCover(file) { temp ->
                    Files.copy(source, temp.toPath(), StandardCopyOption.REPLACE_EXISTING, LinkOption.NOFOLLOW_LINKS)
                    if (!Files.isRegularFile(temp.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                        throw IOException("Legacy custom cover is not a regular file")
                    }
                }
            }
            removeLegacyCopy(legacy)
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Failed to migrate custom cover" }
        }
    }

    private fun removeLegacyCopy(legacy: File) {
        try {
            Files.deleteIfExists(legacy.toPath())
        } catch (e: IOException) {
            logcat(LogPriority.WARN, e) { "Failed to remove legacy custom cover" }
        }
    }

    private fun writeCustomCover(file: File, write: (File) -> Unit) {
        // The index ignores staging files, including any left by an interrupted write.
        val temp = File.createTempFile(".custom-cover-", ".tmp", customCoverCacheDir)
        try {
            write(temp)
            if (!temp.renameTo(file)) throw IOException("Failed to publish custom cover")
        } finally {
            temp.delete()
        }
    }

    private fun getCacheDir(dir: String): File {
        return context.getExternalFilesDir(dir)
            ?: File(context.filesDir, dir).also { it.mkdirs() }
    }
}
