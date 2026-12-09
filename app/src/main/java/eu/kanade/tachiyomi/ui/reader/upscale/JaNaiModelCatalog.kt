package eu.kanade.tachiyomi.ui.reader.upscale

private const val JANAI_RELEASES_BASE_URL = "https://github.com/the-database/MangaJaNai/releases/download"
private const val JANAI_LICENSE_NAME = "CC BY-NC 4.0"
private const val JANAI_LICENSE_URL = "https://creativecommons.org/licenses/by-nc/4.0/"
private const val JANAI_UPSTREAM_REPO = "the-database/MangaJaNai"
private const val JANAI_UPSTREAM_LICENSE_URL = "https://github.com/the-database/MangaJaNai/blob/main/LICENSE"

enum class JaNaiModelPack(
    val packId: String,
    val displayTitle: String,
    val archiveFileName: String,
    val downloadUrl: String,
    val archiveSizeBytes: Long,
    val archiveSha256: String,
    val releaseTag: String,
    val licenseName: String,
    val licenseUrl: String,
    val upstreamRepo: String,
    val upstreamLicenseUrl: String,
    val variants: List<JaNaiModelVariant>,
    /**
     * When set, only bytes [rangeStartBytes, rangeStartBytes + archiveSizeBytes) of [downloadUrl] are
     * fetched (HTTP Range). That slice is a single raw-DEFLATE zip entry holding exactly one model,
     * so the SPAN_S color models (~0.8 MB each) are pulled without downloading their 70-140 MB zips.
     */
    val rangeStartBytes: Long? = null,
) {
    MANGA_BW(
        packId = "manga_bw_v1",
        displayTitle = "Black & White Manga (MangaJaNai V1)",
        archiveFileName = "MangaJaNai_V1_ONNX_fp16.7z",
        downloadUrl = "$JANAI_RELEASES_BASE_URL/1.0.0/MangaJaNai_V1_ONNX_fp16.7z",
        archiveSizeBytes = 421_712_283L,
        archiveSha256 = "2c3809d712e3e96d107e2a59802186c284fac49d91a211435c8c896432ba27ab",
        releaseTag = "1.0.0",
        licenseName = JANAI_LICENSE_NAME,
        licenseUrl = JANAI_LICENSE_URL,
        upstreamRepo = JANAI_UPSTREAM_REPO,
        upstreamLicenseUrl = JANAI_UPSTREAM_LICENSE_URL,
        variants = listOf(
            JaNaiModelVariant.MANGA_1200P,
            JaNaiModelVariant.MANGA_1600P,
            JaNaiModelVariant.MANGA_1920P,
        ),
    ),
    COLOR_DENOISE_SPAN_S(
        packId = "color_v3_denoise_span_s",
        displayTitle = "Color Comics - Clean (IllustrationJaNai V3 denoise)",
        archiveFileName = "IllustrationJaNai_V3denoise_SPAN_S.deflate",
        downloadUrl = "$JANAI_RELEASES_BASE_URL/3.0.0/IllustrationJaNai_V3denoise_onnx.zip",
        archiveSizeBytes = 776_000L,
        archiveSha256 = "a5da92771e51f33700e70c771fc64811f65361504afe1f761cfee81112832623",
        releaseTag = "3.0.0",
        licenseName = JANAI_LICENSE_NAME,
        licenseUrl = JANAI_LICENSE_URL,
        upstreamRepo = JANAI_UPSTREAM_REPO,
        upstreamLicenseUrl = JANAI_UPSTREAM_LICENSE_URL,
        variants = listOf(JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S),
        rangeStartBytes = 7_156_715L,
    ),
    COLOR_DETAIL_SPAN_S(
        packId = "color_v3_detail_span_s",
        displayTitle = "Color Comics - Detail (IllustrationJaNai V3 detail)",
        archiveFileName = "IllustrationJaNai_V3detail_SPAN_S.deflate",
        downloadUrl = "$JANAI_RELEASES_BASE_URL/3.0.0/IllustrationJaNai_V3detail_onnx.zip",
        archiveSizeBytes = 775_895L,
        archiveSha256 = "04d5bbd656b3deb96f22e34b2474e1151d6ad3d87b705e21a76b7102b1919522",
        releaseTag = "3.0.0",
        licenseName = JANAI_LICENSE_NAME,
        licenseUrl = JANAI_LICENSE_URL,
        upstreamRepo = JANAI_UPSTREAM_REPO,
        upstreamLicenseUrl = JANAI_UPSTREAM_LICENSE_URL,
        variants = listOf(JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S),
        rangeStartBytes = 7_157_152L,
    ),
}

data class JaNaiModelSpec(
    val variant: JaNaiModelVariant,
    val pack: JaNaiModelPack,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val scaleFactor: Int = JaNaiUpscalePolicy.SCALE_FACTOR,
    val licenseName: String = JANAI_LICENSE_NAME,
    val licenseUrl: String = JANAI_LICENSE_URL,
)

data class JaNaiPackSpec(
    val pack: JaNaiModelPack,
    val archiveFileName: String,
    val downloadUrl: String,
    val archiveSizeBytes: Long,
    val archiveSha256: String,
    val models: List<JaNaiModelSpec>,
    val rangeStartBytes: Long? = null,
) {
    val installedSizeBytes: Long
        get() = models.sumOf { it.sizeBytes }
}

internal interface JaNaiModelCatalogProvider {
    fun packs(): List<JaNaiPackSpec>
    fun packSpec(pack: JaNaiModelPack): JaNaiPackSpec
    fun modelSpec(variant: JaNaiModelVariant): JaNaiModelSpec
    fun modelsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec>
}

internal object DefaultJaNaiModelCatalogProvider : JaNaiModelCatalogProvider {
    override fun packs(): List<JaNaiPackSpec> = JaNaiModelCatalog.packSpecs

    override fun packSpec(pack: JaNaiModelPack): JaNaiPackSpec = JaNaiModelCatalog.packSpecFor(pack)

    override fun modelSpec(variant: JaNaiModelVariant): JaNaiModelSpec = JaNaiModelCatalog.specFor(variant)

    override fun modelsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec> = JaNaiModelCatalog.specsForPack(pack)
}

object JaNaiModelCatalog {
    const val MODELS_SUBDIR = "models/janai"
    const val LICENSE_NAME = JANAI_LICENSE_NAME
    const val LICENSE_URL = JANAI_LICENSE_URL
    const val UPSTREAM_REPO = JANAI_UPSTREAM_REPO
    const val UPSTREAM_LICENSE_URL = JANAI_UPSTREAM_LICENSE_URL

    val packs: List<JaNaiModelPack> = JaNaiModelPack.entries
    val allVariants: List<JaNaiModelVariant> = JaNaiModelVariant.entries

    val specs: List<JaNaiModelSpec> = listOf(
        JaNaiModelSpec(
            variant = JaNaiModelVariant.MANGA_1200P,
            pack = JaNaiModelPack.MANGA_BW,
            fileName = JaNaiModelVariant.MANGA_1200P.fileName,
            sizeBytes = 33_838_648L,
            sha256 = "4dd1d4a17a7c91414b3c9ac3b1dc724c5d7fbaf413b457ca6fcdf3aa18a3241e",
        ),
        JaNaiModelSpec(
            variant = JaNaiModelVariant.MANGA_1600P,
            pack = JaNaiModelPack.MANGA_BW,
            fileName = JaNaiModelVariant.MANGA_1600P.fileName,
            sizeBytes = 33_838_648L,
            sha256 = "f06bb093a7c69517baf0b60c90a5fa7fbf2c93183e56d3829716e82534ccd78b",
        ),
        JaNaiModelSpec(
            variant = JaNaiModelVariant.MANGA_1920P,
            pack = JaNaiModelPack.MANGA_BW,
            fileName = JaNaiModelVariant.MANGA_1920P.fileName,
            sizeBytes = 33_838_648L,
            sha256 = "3f9ef3c21c9bf0c44e6521a1f911d8b7ff7b47a72af0ab1012ef3ccc3042bcff",
        ),
        JaNaiModelSpec(
            variant = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S,
            pack = JaNaiModelPack.COLOR_DENOISE_SPAN_S,
            fileName = JaNaiModelVariant.ILLUSTRATION_V3_DENOISE_SPAN_S.fileName,
            sizeBytes = 851_846L,
            sha256 = "cd0344ebae36281206827954b730e0f944ce961dbbe059a41a083014f3e7c03a",
        ),
        JaNaiModelSpec(
            variant = JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S,
            pack = JaNaiModelPack.COLOR_DETAIL_SPAN_S,
            fileName = JaNaiModelVariant.ILLUSTRATION_V3_DETAIL_SPAN_S.fileName,
            sizeBytes = 851_846L,
            sha256 = "00b6a70642914371453bec96fbb7087697651c12ae8b0a3dbde5b9b4d82435b1",
        ),
    )

    private val specsByVariant: Map<JaNaiModelVariant, JaNaiModelSpec> = specs.associateBy { it.variant }
    private val specsByFileName: Map<String, JaNaiModelSpec> = specs.associateBy { it.fileName }
    private val specsByPack: Map<JaNaiModelPack, List<JaNaiModelSpec>> = specs.groupBy { it.pack }

    val packSpecs: List<JaNaiPackSpec> = packs.map { pack ->
        JaNaiPackSpec(
            pack = pack,
            archiveFileName = pack.archiveFileName,
            downloadUrl = pack.downloadUrl,
            archiveSizeBytes = pack.archiveSizeBytes,
            archiveSha256 = pack.archiveSha256,
            models = specsByPack[pack].orEmpty(),
            rangeStartBytes = pack.rangeStartBytes,
        )
    }

    private val packSpecsByPack: Map<JaNaiModelPack, JaNaiPackSpec> = packSpecs.associateBy { it.pack }

    val totalInstalledSizeBytes: Long = specs.sumOf { it.sizeBytes }
    val totalArchiveSizeBytes: Long = packs.sumOf { it.archiveSizeBytes }

    fun specFor(variant: JaNaiModelVariant): JaNaiModelSpec = specsByVariant.getValue(variant)

    fun packFor(variant: JaNaiModelVariant): JaNaiModelPack = specFor(variant).pack

    fun packSpecFor(pack: JaNaiModelPack): JaNaiPackSpec = packSpecsByPack.getValue(pack)

    fun specsForPack(pack: JaNaiModelPack): List<JaNaiModelSpec> = specsByPack[pack].orEmpty()

    fun installedSizeBytesForPack(pack: JaNaiModelPack): Long = specsForPack(pack).sumOf { it.sizeBytes }

    fun requiredDownloadAndExtractBytesForPack(pack: JaNaiModelPack): Long =
        pack.archiveSizeBytes + installedSizeBytesForPack(pack)

    /**
     * Exact filename lookup (does not strip directories or normalize traversal segments;
     * callers extracting archives must validate entry paths and pass a safe basename).
     */
    fun findByFileName(name: String): JaNaiModelSpec? = specsByFileName[name]

    fun findByFileNameInPack(pack: JaNaiModelPack, name: String): JaNaiModelSpec? =
        specsByFileName[name]?.takeIf { it.pack == pack }
}
