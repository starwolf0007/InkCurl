package mihon.core.archive

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Wrapper over ArchiveReader to load files in epub format.
 */
class EpubReader internal constructor(
    private val openEntry: (String) -> InputStream?,
    archive: Closeable,
) : Closeable by archive {

    constructor(reader: ArchiveReader) : this(reader::getInputStream, reader)

    /**
     * Path separator used by this epub.
     */
    private val pathSeparator = getPathSeparator()

    /**
     * Returns an input stream for reading the contents of the specified zip file entry.
     */
    fun getInputStream(entryName: String): InputStream? {
        return openEntry(entryName)
    }

    /**
     * Returns image paths in spine order, or throws if the EPUB exceeds the reader limits.
     */
    fun getImagesFromPages(): List<String> = imagePaths().toList()

    /**
     * Returns the first referenced image path without processing later spine documents.
     */
    fun getFirstImagePath(): String? = imagePaths().firstOrNull()

    /**
     * Returns the path to the package document.
     */
    fun getPackageHref(): String {
        val meta = getInputStream(resolveZipPath("META-INF", "container.xml"))
        if (meta != null) {
            val metaDoc = meta.use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
            val path = metaDoc.getElementsByTag("rootfile").first()?.attr("full-path")
            if (path != null) {
                return path
            }
        }
        return resolveZipPath("OEBPS", "content.opf")
    }

    /**
     * Returns the package document where all the files are listed.
     */
    fun getPackageDocument(ref: String): Document {
        return getInputStream(ref)!!.use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
    }

    private fun imagePaths(): Sequence<String> = sequence {
        val packageHref = getPackageHref()
        val document = getPackageDocument(packageHref)
        val pages = document.select("manifest > item")
            .filter { it.attr("media-type") == "application/xhtml+xml" }
            .associateBy { it.attr("id") }

        val basePath = getParentDirectory(packageHref)
        val imagesByEntry = mutableMapOf<String, List<String>>()
        var imageCount = 0
        for ((index, itemRef) in document.select("spine > itemref").withIndex()) {
            if (index >= MAX_SPINE_ITEMS) throw IOException("EPUB exceeds the spine item limit")
            val page = pages[itemRef.attr("idref")] ?: continue
            val entryPath = resolveZipPath(basePath, page.attr("href"))
            val cached = imagesByEntry[entryPath]
            if (cached != null) {
                // Count each occurrence because the reader allocates a page for each one.
                if (cached.size > MAX_IMAGE_PAGES - imageCount) {
                    throw IOException("EPUB exceeds the image page limit")
                }
                imageCount += cached.size
                yieldAll(cached)
                continue
            }

            val pageDocument = getInputStream(entryPath)!!.use { Jsoup.parse(it, null, "") }
            val imageBasePath = getParentDirectory(entryPath)
            val images = mutableListOf<String>()
            for (element in pageDocument.allElements) {
                val attribute = when (element.tagName()) {
                    "img" -> "src"
                    "image" -> "xlink:href"
                    else -> continue
                }
                if (imageCount >= MAX_IMAGE_PAGES) throw IOException("EPUB exceeds the image page limit")
                val path = resolveZipPath(imageBasePath, element.attr(attribute))
                images.add(path)
                imageCount++
                yield(path)
            }
            imagesByEntry[entryPath] = images
        }
    }

    /**
     * Returns the path separator used by the epub file.
     */
    private fun getPathSeparator(): String {
        val meta = getInputStream("META-INF\\container.xml")
        return if (meta != null) {
            meta.close()
            "\\"
        } else {
            "/"
        }
    }

    /**
     * Resolves a zip path from base and relative components and a path separator.
     */
    private fun resolveZipPath(basePath: String, relativePath: String): String {
        if (relativePath.startsWith(pathSeparator)) {
            // Path is absolute, so return as-is.
            return relativePath
        }

        var fixedBasePath = basePath.replace(pathSeparator, File.separator)
        if (!fixedBasePath.startsWith(File.separator)) {
            fixedBasePath = "${File.separator}$fixedBasePath"
        }

        val fixedRelativePath = relativePath.replace(pathSeparator, File.separator)
        val resolvedPath = File(fixedBasePath, fixedRelativePath).canonicalPath
        return resolvedPath.replace(File.separator, pathSeparator).substring(1)
    }

    /**
     * Gets the parent directory of a path.
     */
    private fun getParentDirectory(path: String): String {
        val separatorIndex = path.lastIndexOf(pathSeparator)
        return if (separatorIndex >= 0) {
            path.substring(0, separatorIndex)
        } else {
            ""
        }
    }

    private companion object {
        const val MAX_SPINE_ITEMS = 10_000
        const val MAX_IMAGE_PAGES = 10_000
    }
}
