package mihon.core.archive

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.Closeable
import java.io.IOException

class EpubReaderTest {
    @Test
    fun `preserves spine order and repeated images while opening each document once`() {
        val fixture = EpubFixture("<itemref idref='first'/><itemref idref='second'/><itemref idref='alias'/>")
        fixture.reader.use { reader ->
            assertEquals(
                listOf("OEBPS/one.png", "OEBPS/two.png", "OEBPS/three.png", "OEBPS/one.png", "OEBPS/two.png"),
                reader.getImagesFromPages(),
            )
            assertEquals(listOf("OEBPS/first.xhtml", "OEBPS/second.xhtml"), fixture.openedPages)
        }
    }

    @Test
    fun `first image lookup skips empty documents and stops before later documents`() {
        val fixture = EpubFixture("<itemref idref='empty'/><itemref idref='first'/><itemref idref='second'/>")
        fixture.reader.use { reader ->
            assertEquals("OEBPS/one.png", reader.getFirstImagePath())
            assertEquals(listOf("OEBPS/empty.xhtml", "OEBPS/first.xhtml"), fixture.openedPages)
        }
    }

    @Test
    fun `spine budget is checked before opening another document`() {
        val fixture = EpubFixture("<itemref idref='unlisted'/>".repeat(10_000) + "<itemref idref='first'/>")
        fixture.reader.use { reader ->
            assertThrows(IOException::class.java) { reader.getImagesFromPages() }
            assertEquals(emptyList<String>(), fixture.openedPages)
        }
    }

    @Test
    fun `page budget accepts the limit and rejects the next page`() {
        val images = "<img src='/page.png'>".repeat(10_000)
        EpubFixture("<itemref idref='first'/>", images).reader.use { reader ->
            assertEquals(10_000, reader.getImagesFromPages().size)
        }
        EpubFixture("<itemref idref='first'/><itemref idref='second'/>", images).reader.use { reader ->
            assertThrows(IOException::class.java) { reader.getImagesFromPages() }
        }
    }

    private class EpubFixture(
        spine: String,
        firstPage: String = "<img src='images/../one.png'><svg><image xlink:href='images/../two.png'/></svg>",
    ) {
        val openedPages = mutableListOf<String>()
        private val entries = mapOf(
            "OEBPS/content.opf" to """
                <package>
                    <manifest>
                        <item id="first" href="first.xhtml" media-type="application/xhtml+xml"/>
                        <item id="alias" href="./first.xhtml" media-type="application/xhtml+xml"/>
                        <item id="second" href="second.xhtml" media-type="application/xhtml+xml"/>
                        <item id="empty" href="empty.xhtml" media-type="application/xhtml+xml"/>
                    </manifest>
                    <spine>$spine</spine>
                </package>
            """.trimIndent(),
            "OEBPS/first.xhtml" to firstPage,
            "OEBPS/second.xhtml" to "<img src='three.png'>",
            "OEBPS/empty.xhtml" to "<p>No images</p>",
        )

        val reader = EpubReader(
            { path ->
                if (path.endsWith(".xhtml")) openedPages.add(path)
                entries[path]?.byteInputStream()
            },
            Closeable {},
        )
    }
}
