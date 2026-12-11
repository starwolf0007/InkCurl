package eu.kanade.tachiyomi.data.diagnostics

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.domain.diagnostics.SourceProbeOutcome

/**
 * Latest source health scan results, shared app-wide so the App
 * Diagnostics hub can include the most recent scan in its report
 * instead of re-running probes or claiming no scan has run.
 * Written by SourceHealthViewModel as a scan progresses and when it
 * completes. In-memory only — no persistence, no telemetry.
 */
@Inject
@SingleIn(AppScope::class)
class SourceHealthResultsStore {

    @Volatile
    var latestOutcomes: List<SourceProbeOutcome> = emptyList()
        private set

    fun update(outcomes: List<SourceProbeOutcome>) {
        latestOutcomes = outcomes
    }

    fun clear() {
        latestOutcomes = emptyList()
    }
}
