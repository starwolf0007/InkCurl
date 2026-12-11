package tachiyomi.domain.diagnostics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagnosticsReportBuilderTest {

    private val environment = DiagnosticsEnvironmentFacts(
        appVersion = "1.8.31 (48)",
        deviceSummary = "Fixture Phone (Android 16, API 36)",
        performanceTier = "HIGH (tile=256, preload=4/2, cache=64)",
        postureSummary = "unavailable",
    )

    private fun build(
        readerSession: ReaderSessionFacts? = null,
        rendererEvents: RendererEventFacts = RendererEventFacts(totalCount = 0, errorCount = 0),
        sourceOutcomes: List<SourceProbeOutcome> = emptyList(),
        extensionLoading: ExtensionLoadingFacts = ExtensionLoadingFacts(loadedCount = 0),
        repositories: List<RepositoryFact> = emptyList(),
    ): DiagnosticsReport = DiagnosticsReportBuilder.build(
        environment = environment,
        readerSession = readerSession,
        rendererEvents = rendererEvents,
        sourceOutcomes = sourceOutcomes,
        extensionLoading = extensionLoading,
        repositories = repositories,
    )

    private fun outcome(
        name: String,
        success: Boolean,
        category: SourceHealthCategory,
        countAsFailure: Boolean,
    ) = SourceProbeOutcome(
        sourceId = name.hashCode().toLong(),
        sourceName = name,
        isSuccess = success,
        category = category,
        sanitizedTarget = "https://example.org",
        sanitizedSummary = "fixture",
        countAsFailure = countAsFailure,
    )

    @Test
    fun `environment is always OK and carries the facts`() {
        val check = build().check(DiagnosticCheckId.ENVIRONMENT)
        assertEquals(DiagnosticCheckStatus.OK, check.status)
        assertTrue(check.details.any { it.contains("1.8.31") })
    }

    @Test
    fun `reader session is NOT_CHECKED without a snapshot and WARNING after crashes`() {
        assertEquals(
            DiagnosticCheckStatus.NOT_CHECKED,
            build().check(DiagnosticCheckId.READER_SESSION).status,
        )
        val clean = ReaderSessionFacts(
            viewerMode = "PAGER",
            pageIndex = 3,
            postureBucket = "FLAT",
            cleanExit = true,
            consecutiveWebGpuCrashes = 0,
            lastCrashInWebGpu = false,
        )
        assertEquals(
            DiagnosticCheckStatus.OK,
            build(readerSession = clean).check(DiagnosticCheckId.READER_SESSION).status,
        )
        val crashed = clean.copy(cleanExit = false, consecutiveWebGpuCrashes = 2, lastCrashInWebGpu = true)
        assertEquals(
            DiagnosticCheckStatus.WARNING,
            build(readerSession = crashed).check(DiagnosticCheckId.READER_SESSION).status,
        )
    }

    @Test
    fun `renderer events map empty to NOT_CHECKED, errors to WARNING, clean to OK`() {
        assertEquals(
            DiagnosticCheckStatus.NOT_CHECKED,
            build().check(DiagnosticCheckId.RENDERER_EVENTS).status,
        )
        assertEquals(
            DiagnosticCheckStatus.WARNING,
            build(rendererEvents = RendererEventFacts(totalCount = 5, errorCount = 1))
                .check(DiagnosticCheckId.RENDERER_EVENTS).status,
        )
        assertEquals(
            DiagnosticCheckStatus.OK,
            build(rendererEvents = RendererEventFacts(totalCount = 5, errorCount = 0))
                .check(DiagnosticCheckId.RENDERER_EVENTS).status,
        )
    }

    @Test
    fun `source health maps empty to NOT_CHECKED, failing to FAILED, slow to WARNING, healthy to OK`() {
        assertEquals(
            DiagnosticCheckStatus.NOT_CHECKED,
            build().check(DiagnosticCheckId.SOURCE_HEALTH).status,
        )
        val failing = listOf(
            outcome("Dead", success = false, category = SourceHealthCategory.HTTP_ERROR, countAsFailure = true),
        )
        assertEquals(
            DiagnosticCheckStatus.FAILED,
            build(sourceOutcomes = failing).check(DiagnosticCheckId.SOURCE_HEALTH).status,
        )
        val slow = listOf(
            outcome("Slow", success = true, category = SourceHealthCategory.SLOW, countAsFailure = false),
            outcome("Blocked", success = false, category = SourceHealthCategory.CLOUDFLARE_BLOCKED, countAsFailure = false),
        )
        assertEquals(
            DiagnosticCheckStatus.WARNING,
            build(sourceOutcomes = slow).check(DiagnosticCheckId.SOURCE_HEALTH).status,
        )
        val healthy = listOf(
            outcome("Fine", success = true, category = SourceHealthCategory.HEALTHY, countAsFailure = false),
        )
        assertEquals(
            DiagnosticCheckStatus.OK,
            build(sourceOutcomes = healthy).check(DiagnosticCheckId.SOURCE_HEALTH).status,
        )
        // SLOW counts as classifier success, but a healthy+slow scan is a
        // warning, not an all-healthy OK.
        val healthyAndSlow = listOf(
            outcome("Fine", success = true, category = SourceHealthCategory.HEALTHY, countAsFailure = false),
            outcome("Slow", success = true, category = SourceHealthCategory.SLOW, countAsFailure = false),
        )
        assertEquals(
            DiagnosticCheckStatus.WARNING,
            build(sourceOutcomes = healthyAndSlow).check(DiagnosticCheckId.SOURCE_HEALTH).status,
        )
    }

    @Test
    fun `extension loading maps untrusted to WARNING and load failures to FAILED`() {
        assertEquals(
            DiagnosticCheckStatus.OK,
            build(extensionLoading = ExtensionLoadingFacts(loadedCount = 3))
                .check(DiagnosticCheckId.EXTENSION_LOADING).status,
        )
        val untrusted = ExtensionLoadingFacts(
            loadedCount = 2,
            notLoaded = listOf(
                NotLoadedExtensionFact("Pending Ext", NotLoadedExtensionReason.UNTRUSTED),
            ),
        )
        val untrustedCheck = build(extensionLoading = untrusted).check(DiagnosticCheckId.EXTENSION_LOADING)
        assertEquals(DiagnosticCheckStatus.WARNING, untrustedCheck.status)
        assertTrue(untrustedCheck.summary.contains("review and trust"))
        assertTrue(untrustedCheck.details.single().contains("Browse → Extensions"))

        val failed = ExtensionLoadingFacts(
            loadedCount = 2,
            notLoaded = listOf(
                NotLoadedExtensionFact("Broken Ext", NotLoadedExtensionReason.FAILED, detail = "boom"),
            ),
        )
        assertEquals(
            DiagnosticCheckStatus.FAILED,
            build(extensionLoading = failed).check(DiagnosticCheckId.EXTENSION_LOADING).status,
        )
    }

    @Test
    fun `repositories map unconfigured and unchecked to NOT_CHECKED, unreachable to WARNING`() {
        assertEquals(
            DiagnosticCheckStatus.NOT_CHECKED,
            build().check(DiagnosticCheckId.REPOSITORIES).status,
        )
        val unchecked = listOf(RepositoryFact("Repo", "https://example.org/index", reachable = null))
        assertEquals(
            DiagnosticCheckStatus.NOT_CHECKED,
            build(repositories = unchecked).check(DiagnosticCheckId.REPOSITORIES).status,
        )
        val mixed = listOf(
            RepositoryFact("Repo", "https://example.org/index", reachable = true),
            RepositoryFact("Gone", "https://gone.example.org/index", reachable = false),
        )
        assertEquals(
            DiagnosticCheckStatus.WARNING,
            build(repositories = mixed).check(DiagnosticCheckId.REPOSITORIES).status,
        )
        val allUp = listOf(RepositoryFact("Repo", "https://example.org/index", reachable = true))
        assertEquals(
            DiagnosticCheckStatus.OK,
            build(repositories = allUp).check(DiagnosticCheckId.REPOSITORIES).status,
        )
    }

    @Test
    fun `counts header tallies every check exactly once`() {
        val report = build(
            readerSession = ReaderSessionFacts(
                viewerMode = "PAGER",
                pageIndex = 0,
                postureBucket = "FLAT",
                cleanExit = false,
                consecutiveWebGpuCrashes = 1,
                lastCrashInWebGpu = true,
            ),
            sourceOutcomes = listOf(
                outcome("Dead", success = false, category = SourceHealthCategory.HTTP_ERROR, countAsFailure = true),
            ),
            extensionLoading = ExtensionLoadingFacts(
                loadedCount = 1,
                notLoaded = listOf(NotLoadedExtensionFact("Pending", NotLoadedExtensionReason.UNTRUSTED)),
            ),
        )
        assertEquals(6, report.checks.size)
        assertEquals(1, report.okCount) // environment
        assertEquals(2, report.warningCount) // reader session + extension loading
        assertEquals(1, report.failedCount) // source health
        assertEquals(2, report.notCheckedCount) // renderer events + repositories
        assertEquals(
            report.checks.size,
            report.okCount + report.warningCount + report.failedCount + report.notCheckedCount,
        )
    }
}
