package eu.kanade.tachiyomi.data.diagnostics

import android.content.Context
import android.os.Build
import ca.mpreg.webgpuviewer.diagnostics.WebGpuDiagnosticRingBuffer
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.crash.recovery.ReaderSessionSnapshot
import eu.kanade.tachiyomi.crash.recovery.ReaderSessionSnapshotStore
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceProfile
import tachiyomi.domain.diagnostics.DiagnosticRedactor
import tachiyomi.domain.diagnostics.SourceProbeOutcome
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState

/**
 * Local-only diagnostics bundle builder (zero telemetry, zero Crashlytics, zero webhooks).
 * Combines device/posture snapshot, latest reader session snapshot, WebGPU diagnostic ring
 * buffer, and latest source health probe results, passing all output through [DiagnosticRedactor].
 */
@Inject
@SingleIn(AppScope::class)
class AppDiagnosticsCollector(
    private val context: Context,
) {

    fun collectRedactedMarkdown(
        windowState: InkCurlWindowState? = null,
        sourceOutcomes: List<SourceProbeOutcome> = emptyList(),
    ): String {
        val budget = DevicePerformanceProfile.fromContext(context)
        val sessionSnapshot = ReaderSessionSnapshotStore.fromContext(context).load()
        val ringEntries = WebGpuDiagnosticRingBuffer.shared.snapshot()

        return renderRedactedMarkdown(
            appVersion = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            deviceSummary = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})",
            performanceTier = "${budget.tier.name} (tile=${budget.artCnnTileSize}, preload=${budget.preloadAhead}/${budget.preloadBehind}, cache=${budget.decodedCacheCap})",
            postureSummary = windowState?.let {
                "${it.widthClass.name}/${it.heightClass.name}, posture=${it.posture.name}, verticalHinge=${it.hasVerticalHinge}, twoPane=${it.canShowTwoPane}"
            } ?: "unavailable",
            sessionSnapshot = sessionSnapshot,
            ringEntries = ringEntries,
            sourceOutcomes = sourceOutcomes,
        )
    }

    companion object {
        fun renderRedactedMarkdown(
            appVersion: String,
            deviceSummary: String,
            performanceTier: String,
            postureSummary: String,
            sessionSnapshot: ReaderSessionSnapshot?,
            ringEntries: List<WebGpuDiagnosticRingBuffer.Entry>,
            sourceOutcomes: List<SourceProbeOutcome>,
        ): String {
            val raw = buildString {
                appendLine("# InkCurl Local Diagnostics")
                appendLine()
                appendLine("## Environment")
                appendLine("- App version: $appVersion")
                appendLine("- Device: $deviceSummary")
                appendLine("- Performance budget: $performanceTier")
                appendLine("- Posture snapshot: $postureSummary")
                appendLine()

                appendLine("## Reader Session Snapshot")
                if (sessionSnapshot == null) {
                    appendLine("_No active reader session snapshot._")
                } else {
                    appendLine("- Viewer: ${sessionSnapshot.viewerMode.ifBlank { "unknown" }}")
                    appendLine("- Page index: ${sessionSnapshot.pageIndex}")
                    appendLine("- Posture bucket: ${sessionSnapshot.postureBucket}")
                    appendLine("- Clean exit: ${sessionSnapshot.cleanExit}")
                    appendLine("- Consecutive WebGPU crashes: ${sessionSnapshot.consecutiveWebGpuCrashes} (lastCrashInWebGpu=${sessionSnapshot.lastCrashInWebGpu})")
                }
                appendLine()

                appendLine("## WebGPU Diagnostic Ring Buffer (${ringEntries.size} entries)")
                if (ringEntries.isEmpty()) {
                    appendLine("_Ring buffer empty._")
                } else {
                    for (entry in ringEntries.takeLast(25)) {
                        appendLine("- [${entry.monotonicMs}ms] ${entry.category.name} / ${entry.label}: ${entry.message}")
                    }
                }
                appendLine()

                appendLine("## Source Health Summary (${sourceOutcomes.size} scanned)")
                if (sourceOutcomes.isEmpty()) {
                    appendLine("_No source health scan run yet._")
                } else {
                    val failing = sourceOutcomes.filter { it.isDeadOrFailing }
                    val healthy = sourceOutcomes.count { it.isSuccess }
                    appendLine("- Healthy/Slow: $healthy · Failing: ${failing.size} · Non-failure/Other: ${sourceOutcomes.size - healthy - failing.size}")
                    for (outcome in sourceOutcomes) {
                        appendLine("- ${outcome.sourceName} (${outcome.category.name}): ${outcome.sanitizedSummary} [${outcome.sanitizedTarget ?: "no-url"}]")
                    }
                }
            }
            return DiagnosticRedactor.redact(raw)
        }
    }
}
