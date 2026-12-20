package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.util.lang.Hash.md5
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import java.io.IOException
import java.util.TreeMap

/**
 * This class is used to provide the directories where the downloads should be saved.
 * It uses the following path scheme: /<root downloads dir>/<source name>/<manga>/<chapter>
 *
 * @param context the application context.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadProvider(
    private val context: Context,
    private val storageManager: StorageManager,
    private val libraryPreferences: LibraryPreferences,
) {

    private val downloadsDir: UniFile?
        get() = storageManager.getDownloadsDirectory()

    /**
     * Returns the download directory for a manga. For internal use only.
     *
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the manga.
     */
    internal suspend fun getMangaDir(mangaTitle: String, source: Source): Result<UniFile> =
        withContext(Dispatchers.IO) { createMangaDir(mangaTitle, source) }

    private fun createMangaDir(mangaTitle: String, source: Source): Result<UniFile> {
        val downloadsDir = downloadsDir
        if (downloadsDir == null) {
            logcat(LogPriority.ERROR) { "Failed to create download directory" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_download_directory)),
            )
        }

        val sourceDirName = getSourceDirName(source)
        val sourceDir = downloadsDir.createDirectory(sourceDirName)
        if (sourceDir == null) {
            val displayablePath = downloadsDir.displayablePath + "/$sourceDirName"
            logcat(LogPriority.ERROR) { "Failed to create source download directory: $displayablePath" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, displayablePath)),
            )
        }

        val mangaDirName = getMangaDirName(mangaTitle)
        val mangaDir = sourceDir.createDirectory(mangaDirName)
        if (mangaDir == null) {
            val displayablePath = sourceDir.displayablePath + "/$mangaDirName"
            logcat(LogPriority.ERROR) { "Failed to create manga download directory: $displayablePath" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, displayablePath)),
            )
        }

        return Result.success(mangaDir)
    }

    /**
     * Returns the download directory for a source if it exists.
     *
     * @param source the source to query.
     */
    suspend fun findSourceDir(source: Source): UniFile? = withContext(Dispatchers.IO) {
        downloadsDir?.findFile(getSourceDirName(source))
    }

    /**
     * Returns the download directory for a manga if it exists.
     *
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the manga.
     */
    suspend fun findMangaDir(mangaTitle: String, source: Source): UniFile? = withContext(Dispatchers.IO) {
        findSourceDir(source)?.findFile(getMangaDirName(mangaTitle))
    }

    /**
     * Returns the download directory for a chapter if it exists.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the chapter.
     */
    suspend fun findChapterDir(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        source: Source,
    ): UniFile? = withContext(Dispatchers.IO) {
        val mangaDir = findMangaDir(mangaTitle, source)
        getValidChapterDirNames(chapterName, chapterScanlator, chapterUrl).asSequence()
            .mapNotNull { mangaDir?.findFile(it) }
            .firstOrNull()
    }

    /**
     * Resolves downloads for mutation using all current chapters, including ones
     * excluded from deletion or hidden by scanlator filters.
     */
    internal suspend fun findChapterDirs(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
        allChapters: List<Chapter>,
    ): Pair<UniFile?, List<UniFile>> = withContext(Dispatchers.IO) {
        val mangaDir = findMangaDir(manga.remoteTitle, source) ?: return@withContext null to emptyList()
        // findFile can do a case-insensitive lookup and report the requested name.
        // Use the actual directory entries and skip duplicate display names.
        val files = mangaDir.listFiles()?.groupBy { it.name }.orEmpty()
        val chaptersById = allChapters.associateBy { it.id }
        val owners = TreeMap<String, MutableSet<Long>>(String.CASE_INSENSITIVE_ORDER)
        for (chapter in allChapters) {
            // Even names we won't use for mutation can signal ambiguous ownership.
            for (name in getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)) {
                owners.getOrPut(name) { mutableSetOf() }.add(chapter.id)
            }
        }
        mangaDir to chapters.distinctBy { it.id }.mapNotNull { requestedChapter ->
            val chapter = chaptersById[requestedChapter.id]?.takeIf { it.url == requestedChapter.url }
                ?: return@mapNotNull null
            getMutationChapterDirNames(chapter).firstNotNullOfOrNull { name ->
                files[name]?.singleOrNull()?.takeIf { owners[name]?.singleOrNull() == chapter.id }
            }
        }
    }

    private fun getMutationChapterDirNames(chapter: Chapter): List<String> {
        val legacyName = getV1ChapterDirName(chapter.name, chapter.scanlator)
        val names = getValidChapterDirNames(chapter.name, chapter.scanlator, chapter.url)
        // A hashless alias shaped like a hashed download is unsafe even when the
        // original chapter has disappeared from the source's chapter list.
        return if (HASHED_DOWNLOAD_SUFFIX.containsMatchIn(legacyName)) {
            names.filterNot { it == legacyName || it == "$legacyName.cbz" }
        } else {
            names
        }
    }

    /**
     * Returns the download directory name for a source.
     *
     * @param source the source to query.
     */
    fun getSourceDirName(source: Source): String {
        return DiskUtil.buildValidFilename(
            source.toString(),
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get(),
        )
    }

    /**
     * Returns the download directory name for a manga.
     *
     * @param mangaTitle the title of the manga to query.
     */
    fun getMangaDirName(mangaTitle: String): String {
        return DiskUtil.buildValidFilename(
            mangaTitle,
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get(),
        )
    }

    /**
     * Returns the chapter directory name for a chapter.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query.
     * @param chapterUrl url of the chapter to query.
     */
    fun getChapterDirName(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        disallowNonAsciiFilenames: Boolean = libraryPreferences.disallowNonAsciiFilenames.get(),
    ): String {
        var dirName = sanitizeChapterName(chapterName)
        if (!chapterScanlator.isNullOrBlank()) {
            dirName = chapterScanlator + "_" + dirName
        }
        // Subtract 7 bytes for hash and underscore, 4 bytes for .cbz
        dirName = DiskUtil.buildValidFilename(dirName, DiskUtil.MAX_FILE_NAME_BYTES - 11, disallowNonAsciiFilenames)
        dirName += "_" + md5(chapterUrl).take(6)
        return dirName
    }

    private fun getV1ChapterDirName(chapterName: String, chapterScanlator: String?): String {
        val sanitizedChapterName = sanitizeChapterName(chapterName)
        return DiskUtil.buildValidFilename(
            if (!chapterScanlator.isNullOrBlank()) "${chapterScanlator}_$sanitizedChapterName" else sanitizedChapterName,
        )
    }

    /**
     * Return the new name for the chapter (in case it's empty or blank)
     *
     * @param chapterName the name of the chapter
     */
    private fun sanitizeChapterName(chapterName: String): String {
        return chapterName.ifBlank {
            "Chapter"
        }
    }

    fun isChapterDirNameChanged(oldChapter: Chapter, newChapter: Chapter): Boolean {
        return getChapterDirName(oldChapter.name, oldChapter.scanlator, oldChapter.url) !=
            getChapterDirName(newChapter.name, newChapter.scanlator, newChapter.url)
    }

    /**
     * Returns valid downloaded chapter directory names.
     */
    fun getValidChapterDirNames(chapterName: String, chapterScanlator: String?, chapterUrl: String): List<String> {
        val disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get()
        val chapterDirName = getChapterDirName(chapterName, chapterScanlator, chapterUrl, disallowNonAscii)
        val legacyChapterDirNames = listOf(
            getV1ChapterDirName(chapterName, chapterScanlator),
            getChapterDirName(chapterName, chapterScanlator, chapterUrl, !disallowNonAscii),
        )

        return buildList {
            // Folder of images
            add(chapterDirName)
            // Archived chapters
            add("$chapterDirName.cbz")

            // any legacy names
            legacyChapterDirNames.forEach {
                add(it)
                add("$it.cbz")
            }
        }
    }

    private companion object {
        val HASHED_DOWNLOAD_SUFFIX = Regex("_[0-9a-f]{6}(?:[.]cbz)?$", RegexOption.IGNORE_CASE)
    }
}
