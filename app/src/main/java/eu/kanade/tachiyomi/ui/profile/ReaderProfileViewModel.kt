package eu.kanade.tachiyomi.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.tachiyomi.data.profile.ReaderBadge
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStats
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.data.profile.readerProfileStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.manga.interactor.GetLibraryManga

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
internal class ReaderProfileViewModel(
    private val store: ReaderProfileStore,
    private val getLibraryManga: GetLibraryManga,
    private val getTotalReadDuration: GetTotalReadDuration,
    private val familyModeGate: FamilyModeGate,
) : ViewModel() {
    data class State(
        val profile: ReaderProfile? = null,
        val stats: ReaderProfileStats? = null,
        val badges: List<ReaderBadge> = emptyList(),
        val loadFailed: Boolean = false,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val profile = readLocal { store.read() }
            mutableState.update { it.copy(profile = profile, loadFailed = profile == null) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            // Family Mode: profile counts only eligible titles.
            val library = readLocal { getLibraryManga.await() }
                ?.filter { familyModeGate.isVisible(it.manga) }
            val duration = readLocal { getTotalReadDuration.await() }
            mutableState.update { it.copy(stats = readerProfileStats(library, duration)) }
        }
    }

    fun save(profile: ReaderProfile, onSaved: () -> Unit) {
        if (mutableState.value.saving || mutableState.value.profile == null) return
        mutableState.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launch {
            val saved = readLocal { store.save(profile) }
            mutableState.update {
                it.copy(profile = saved ?: it.profile, saving = false, saveFailed = saved == null)
            }
            if (saved != null) onSaved()
        }
    }

    fun clearSaveError() {
        mutableState.update { it.copy(saveFailed = false) }
    }

    private suspend fun <T> readLocal(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logcat(LogPriority.WARN, e)
        null
    }
}
