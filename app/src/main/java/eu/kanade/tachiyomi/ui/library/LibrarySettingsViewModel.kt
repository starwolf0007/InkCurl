package eu.kanade.tachiyomi.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.data.library.LayoutPreferenceStore
import eu.kanade.tachiyomi.data.library.LibraryFilter
import eu.kanade.tachiyomi.data.library.LibraryPosture
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mihon.core.metro.AppCoroutineScope
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.library.service.LibraryPreferences
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class LibrarySettingsViewModel(
    val preferences: BasePreferences,
    val libraryPreferences: LibraryPreferences,
    val layoutPreferences: LayoutPreferenceStore,
    val readerPreferences: ReaderPreferences,
    @AppCoroutineScope private val appScope: CoroutineScope,
    trackerManager: TrackerManager,
) : ViewModel() {

    val trackersFlow = trackerManager.loggedInTrackersFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds),
            initialValue = trackerManager.loggedInTrackers(),
        )

    fun toggleFilter(category: Category?, filter: LibraryFilter) {
        appScope.launch { layoutPreferences.toggleFilter(category, filter) }
    }

    fun toggleTracker(category: Category?, id: Long) {
        appScope.launch { layoutPreferences.toggleTracker(category, id) }
    }

    fun setDisplayMode(posture: LibraryPosture, isLandscape: Boolean, mode: LibraryDisplayMode) {
        appScope.launch { layoutPreferences.setMode(posture, isLandscape, mode) }
    }

    fun setColumns(posture: LibraryPosture, isLandscape: Boolean, columns: Int, home: Boolean) {
        appScope.launch { layoutPreferences.setColumns(posture, isLandscape, columns, home) }
    }

    fun setSort(category: Category?, mode: LibrarySort.Type, direction: LibrarySort.Direction) {
        appScope.launch { layoutPreferences.setSort(category, LibrarySort(mode, direction)) }
    }
}
