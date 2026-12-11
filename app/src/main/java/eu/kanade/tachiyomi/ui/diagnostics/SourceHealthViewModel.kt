package eu.kanade.tachiyomi.ui.diagnostics

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.diagnostics.AppDiagnosticsCollector
import eu.kanade.tachiyomi.data.diagnostics.SourceHealthProber
import eu.kanade.tachiyomi.data.diagnostics.SourceHealthResultsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.diagnostics.SourceHealthCategory
import tachiyomi.domain.diagnostics.SourceProbeOutcome
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState

@Immutable
data class SourceHealthState(
    val isScanning: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val outcomes: List<SourceProbeOutcome> = emptyList(),
    val affectedLibraryCounts: Map<Long, Int> = emptyMap(),
    val offlineDetected: Boolean = false,
) {
    val failingOutcomes: List<SourceProbeOutcome>
        get() = outcomes
            .filter { it.isDeadOrFailing }
            .sortedByDescending { affectedLibraryCounts[it.sourceId] ?: 0 }

    val nonFailingOutcomes: List<SourceProbeOutcome>
        get() = outcomes
            .filterNot { it.isDeadOrFailing }
            .sortedBy { it.sourceName.lowercase() }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SourceHealthViewModel(
    private val sourceManager: SourceManager,
    private val sourceHealthProber: SourceHealthProber,
    private val appDiagnosticsCollector: AppDiagnosticsCollector,
    private val getFavorites: GetFavorites,
    private val sourceHealthResultsStore: SourceHealthResultsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(SourceHealthState())
    val state: StateFlow<SourceHealthState> = _state.asStateFlow()

    private var scanJob: Job? = null

    fun startScan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            val sources = sourceManager.getOnlineSources()
            val favoritesBySource = getFavorites.await().groupingBy { it.source }.eachCount()

            _state.value = SourceHealthState(
                isScanning = sources.isNotEmpty(),
                completed = 0,
                total = sources.size,
                outcomes = emptyList(),
                affectedLibraryCounts = favoritesBySource,
                offlineDetected = false,
            )
            sourceHealthResultsStore.clear()

            if (sources.isEmpty()) return@launch

            try {
                val results = sourceHealthProber.probeSources(sources) { completed, total, latest ->
                    _state.update { current ->
                        val updated = (current.outcomes + latest).distinctBy { it.sourceId }
                        // Share progress so the Diagnostics hub report can
                        // include this scan without re-probing.
                        sourceHealthResultsStore.update(updated)
                        current.copy(
                            completed = completed,
                            total = total,
                            outcomes = updated,
                            offlineDetected = current.offlineDetected || latest.category == SourceHealthCategory.OFFLINE,
                        )
                    }
                }
                _state.update { current ->
                    sourceHealthResultsStore.update(results)
                    current.copy(
                        isScanning = false,
                        completed = results.size,
                        total = sources.size,
                        outcomes = results,
                        offlineDetected = results.any { it.category == SourceHealthCategory.OFFLINE },
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isScanning = false) }
                throw e
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update { it.copy(isScanning = false) }
    }

    fun buildRedactedDiagnostics(windowState: InkCurlWindowState): String {
        return appDiagnosticsCollector.collectRedactedMarkdown(
            windowState = windowState,
            sourceOutcomes = _state.value.outcomes,
        )
    }
}
