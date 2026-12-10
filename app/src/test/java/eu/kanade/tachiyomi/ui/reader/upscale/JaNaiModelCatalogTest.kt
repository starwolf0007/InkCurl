package eu.kanade.tachiyomi.ui.reader.upscale

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test

class JaNaiModelCatalogTest {

    @Test
    fun `all JaNaiModelVariant entries are covered 1-to-1 by catalog specs and packs`() {
        JaNaiModelCatalog.specs.size shouldBe JaNaiModelVariant.entries.size
        JaNaiModelCatalog.allVariants shouldBe JaNaiModelVariant.entries

        for (variant in JaNaiModelVariant.entries) {
            val spec = JaNaiModelCatalog.specFor(variant)
            spec.variant shouldBe variant
            spec.fileName shouldBe variant.fileName
            JaNaiModelCatalog.packFor(variant).variants.contains(variant) shouldBe true
        }

        val packVariants = JaNaiModelCatalog.packs.flatMap { it.variants }
        packVariants.size shouldBe JaNaiModelVariant.entries.size
        packVariants shouldContainExactlyInAnyOrder JaNaiModelVariant.entries
    }

    @Test
    fun `every model spec and pack uses valid 64-char lowercase hex SHA-256 digests and unique safe filenames`() {
        val sha256Pattern = Regex("^[0-9a-f]{64}$")

        for (pack in JaNaiModelCatalog.packs) {
            sha256Pattern.matches(pack.archiveSha256) shouldBe true
            pack.archiveSizeBytes shouldBe JaNaiModelCatalog.packSpecFor(pack).archiveSizeBytes
            pack.downloadUrl shouldStartWith "https://"
        }

        for (spec in JaNaiModelCatalog.specs) {
            sha256Pattern.matches(spec.sha256) shouldBe true
            spec.fileName.endsWith(".onnx") shouldBe true
            spec.fileName.contains("/") shouldBe false
            spec.fileName.contains("\\") shouldBe false
            spec.fileName.contains("..") shouldBe false
            spec.scaleFactor shouldBe JaNaiUpscalePolicy.SCALE_FACTOR
        }

        JaNaiModelCatalog.specs.map { it.fileName }.distinct().size shouldBe JaNaiModelCatalog.specs.size
        JaNaiModelCatalog.packs.map { it.packId }.distinct().size shouldBe JaNaiModelCatalog.packs.size
        JaNaiModelCatalog.packs.map { it.archiveFileName }.distinct().size shouldBe JaNaiModelCatalog.packs.size
    }

    @Test
    fun `catalog pins exact authoritative byte sizes checksums URLs and CC BY-NC 4_0 attribution`() {
        val mangaPack = JaNaiModelPack.MANGA_BW
        mangaPack.archiveFileName shouldBe "MangaJaNai_V1_ONNX_fp16.7z"
        mangaPack.downloadUrl shouldBe
            "https://github.com/the-database/MangaJaNai/releases/download/1.0.0/MangaJaNai_V1_ONNX_fp16.7z"
        mangaPack.archiveSizeBytes shouldBe 421_712_283L
        mangaPack.archiveSha256 shouldBe "2c3809d712e3e96d107e2a59802186c284fac49d91a211435c8c896432ba27ab"
        mangaPack.releaseTag shouldBe "1.0.0"

        val colorPack = JaNaiModelPack.COLOR_ILLUSTRATION
        colorPack.archiveFileName shouldBe "IllustrationJaNai_V3_ONNX_fp16.7z"
        colorPack.downloadUrl shouldBe
            "https://github.com/the-database/MangaJaNai/releases/download/3.0.0/IllustrationJaNai_V3_ONNX_fp16.7z"
        colorPack.archiveSizeBytes shouldBe 112_554_037L
        colorPack.archiveSha256 shouldBe "bd7db0632b37b95b06410e99f95347980010b2ccc54730e2d68501f25bae898c"
        colorPack.releaseTag shouldBe "3.0.0"

        val manga1200 = JaNaiModelCatalog.specFor(JaNaiModelVariant.MANGA_1200P)
        manga1200.fileName shouldBe "2x_MangaJaNai_1200p_V1_ESRGAN_70k_fp16.onnx"
        manga1200.sizeBytes shouldBe 33_838_648L
        manga1200.sha256 shouldBe "4dd1d4a17a7c91414b3c9ac3b1dc724c5d7fbaf413b457ca6fcdf3aa18a3241e"

        val manga1600 = JaNaiModelCatalog.specFor(JaNaiModelVariant.MANGA_1600P)
        manga1600.fileName shouldBe "2x_MangaJaNai_1600p_V1_ESRGAN_90k_fp16.onnx"
        manga1600.sizeBytes shouldBe 33_838_648L
        manga1600.sha256 shouldBe "f06bb093a7c69517baf0b60c90a5fa7fbf2c93183e56d3829716e82534ccd78b"

        val manga1920 = JaNaiModelCatalog.specFor(JaNaiModelVariant.MANGA_1920P)
        manga1920.fileName shouldBe "2x_MangaJaNai_1920p_V1_ESRGAN_70k_fp16.onnx"
        manga1920.sizeBytes shouldBe 33_838_648L
        manga1920.sha256 shouldBe "3f9ef3c21c9bf0c44e6521a1f911d8b7ff7b47a72af0ab1012ef3ccc3042bcff"

        val colorDenoise = JaNaiModelCatalog.specFor(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE)
        colorDenoise.fileName shouldBe "2x_IllustrationJaNai_V3denoise_SPAN_S_30k_fp16.onnx"
        colorDenoise.sizeBytes shouldBe 852_236L
        colorDenoise.sha256 shouldBe "732cad426902ba3542e24c2fced545b0deca7dc663ccc2b19f35155a074bcd73"

        val colorDetail = JaNaiModelCatalog.specFor(JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DETAIL)
        colorDetail.fileName shouldBe "2x_IllustrationJaNai_V3detail_SPAN_S_40k_fp16.onnx"
        colorDetail.sizeBytes shouldBe 852_236L
        colorDetail.sha256 shouldBe "5a6a6ce471d2c5a1e6aa0eb62dcec26f32a70250d093b886d2bb0af368f0cfbe"

        JaNaiModelCatalog.installedSizeBytesForPack(mangaPack) shouldBe 101_515_944L
        JaNaiModelCatalog.installedSizeBytesForPack(colorPack) shouldBe 1_704_472L
        JaNaiModelCatalog.totalInstalledSizeBytes shouldBe 103_220_416L
        JaNaiModelCatalog.totalArchiveSizeBytes shouldBe 534_266_320L
        JaNaiModelCatalog.requiredDownloadAndExtractBytesForPack(mangaPack) shouldBe 523_228_227L
        JaNaiModelCatalog.requiredDownloadAndExtractBytesForPack(colorPack) shouldBe 114_258_509L

        JaNaiModelCatalog.LICENSE_NAME shouldBe "CC BY-NC 4.0"
        JaNaiModelCatalog.UPSTREAM_REPO shouldBe "the-database/MangaJaNai"
        JaNaiModelCatalog.MODELS_SUBDIR shouldBe "models/janai"
        for (pack in JaNaiModelCatalog.packs) {
            pack.licenseName shouldBe "CC BY-NC 4.0"
            pack.licenseUrl shouldStartWith "https://"
            pack.upstreamRepo shouldBe "the-database/MangaJaNai"
            pack.upstreamLicenseUrl shouldStartWith "https://"
        }
        for (spec in JaNaiModelCatalog.specs) {
            spec.licenseName shouldBe "CC BY-NC 4.0"
            spec.licenseUrl shouldStartWith "https://"
        }
    }

    @Test
    fun `filename lookups resolve exact matches and reject unknown or path-prefixed names`() {
        for (spec in JaNaiModelCatalog.specs) {
            JaNaiModelCatalog.findByFileName(spec.fileName) shouldBe spec
            JaNaiModelCatalog.findByFileNameInPack(spec.pack, spec.fileName) shouldBe spec
        }

        JaNaiModelCatalog.findByFileName("") shouldBe null
        JaNaiModelCatalog.findByFileName("4x_MangaJaNai_1200p_V1_ESRGAN_70k_fp16.onnx") shouldBe null
        JaNaiModelCatalog.findByFileName("2x_IllustrationJaNai-DeJPEG_FDAT_M_100k_fp16.onnx") shouldBe null
        JaNaiModelCatalog.findByFileName("../2x_MangaJaNai_1200p_V1_ESRGAN_70k_fp16.onnx") shouldBe null
        JaNaiModelCatalog.findByFileName("sub/2x_MangaJaNai_1200p_V1_ESRGAN_70k_fp16.onnx") shouldBe null

        JaNaiModelCatalog.findByFileNameInPack(
            JaNaiModelPack.MANGA_BW,
            JaNaiModelVariant.ILLUSTRATION_V3_SPAN_S_DENOISE.fileName,
        ) shouldBe null
        JaNaiModelCatalog.findByFileNameInPack(
            JaNaiModelPack.COLOR_ILLUSTRATION,
            JaNaiModelVariant.MANGA_1200P.fileName,
        ) shouldBe null
    }
}
