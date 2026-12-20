package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.source.Source
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

class DownloadProviderMutationTest {
    private val root = mockk<UniFile>()
    private val mangaDir = mockk<UniFile>()
    private val source = mockk<Source>()
    private val manga = Manga.create().copy(id = 1, title = "Manga", remoteTitle = "Manga")
    private val provider = DownloadProvider(
        context = mockk(),
        storageManager = mockk { every { getDownloadsDirectory() } returns root },
        libraryPreferences = mockk { every { disallowNonAsciiFilenames.get() } returns false },
    )

    init {
        val sourceDirName = provider.getSourceDirName(source)
        every { root.findFile(sourceDirName) } returns mockk {
            every { findFile("Manga") } returns mangaDir
        }
    }

    @Test
    fun `Shared legacy downloads are retained when only one claimant was selected`(): Unit = runBlocking {
        val selected = chapter(1, "Chapter One")
        val other = chapter(2, "chapter one")
        val shared = file("Chapter One")
        every { mangaDir.listFiles() } returns arrayOf(shared)

        resolve(listOf(selected), listOf(selected, other)) shouldBe emptyList()
    }

    @Test
    fun `Unambiguous current alternate and legacy names remain usable`(): Unit = runBlocking {
        val current = chapter(1, "Chapter One")
        val alternate = chapter(2, "Chapitre Deux é")
        val legacy = chapter(3, "Chapter Three")
        val currentFile = file(provider.getChapterDirName(current.name, current.scanlator, current.url))
        val alternateFile = file(provider.getChapterDirName(alternate.name, null, alternate.url, true) + ".cbz")
        val legacyFile = file("Chapter Three.cbz")
        every { mangaDir.listFiles() } returns arrayOf(currentFile, alternateFile, legacyFile)

        val chapters = listOf(current, alternate, legacy)
        resolve(chapters, chapters) shouldBe listOf(currentFile, alternateFile, legacyFile)
    }

    @Test
    fun `Missing chapter records and reserved hash-shaped legacy names are skipped`(): Unit = runBlocking {
        val current = chapter(1, "Chapter One_123abc")
        val removed = chapter(2, "Chapter Two")
        every { mangaDir.listFiles() } returns arrayOf(file("Chapter One_123abc.cbz"), file("Chapter Two"))

        resolve(listOf(current, removed), listOf(current)) shouldBe emptyList()
    }

    @Test
    fun `A stale request cannot mutate a replacement chapter with the same database ID`(): Unit = runBlocking {
        val replacement = chapter(1, "Replacement")
        val previous = replacement.copy(url = "/previous")
        every { mangaDir.listFiles() } returns arrayOf(file("Replacement"))

        resolve(listOf(previous), listOf(replacement)) shouldBe emptyList()
    }

    private fun chapter(id: Long, name: String) = Chapter.create().copy(id = id, name = name, url = "/chapter/$id")

    private fun file(displayName: String) = mockk<UniFile> { every { name } returns displayName }

    private suspend fun resolve(requested: List<Chapter>, allChapters: List<Chapter>) =
        provider.findChapterDirs(requested, manga, source, allChapters).second
}
