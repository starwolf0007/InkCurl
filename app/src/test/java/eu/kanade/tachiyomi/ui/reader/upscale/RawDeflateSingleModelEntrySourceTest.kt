package eu.kanade.tachiyomi.ui.reader.upscale

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.Deflater
import kotlin.random.Random

class RawDeflateSingleModelEntrySourceTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `raw deflate slice inflates to the single pack model with exact bytes`() {
        val payload = Random(42).nextBytes(200_000) + ByteArray(100_000) { (it % 7).toByte() }
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(payload)
        deflater.finish()
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        val slice = File(tempDir, "model.deflate").apply { writeBytes(out.toByteArray()) }

        val spec = JaNaiModelCatalog.specFor(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S)
        var seenName: String? = null
        var inflated: ByteArray? = null
        RawDeflateSingleModelEntrySource(spec).forEachEntry(slice, onCheckCancelled = {}) { entry, open ->
            seenName = entry.pathname
            entry.isRegularFile shouldBe true
            entry.sizeBytes shouldBe spec.sizeBytes
            inflated = open().use { it.readBytes() }
        }
        seenName shouldBe spec.fileName
        inflated!!.contentEquals(payload) shouldBe true
    }

    @Test
    fun `catalog color packs are SPAN_S only and ranged`() {
        val colorPacks = JaNaiModelCatalog.packs.filter { pack -> pack.variants.all { it.isColorModel } }
        colorPacks.map { it.variants.single() }.toSet() shouldBe setOf(
            JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
            JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S,
        )
        colorPacks.all { it.rangeStartBytes != null } shouldBe true
    }
}
