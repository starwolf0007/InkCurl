package eu.kanade.tachiyomi.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.tachiyomi.data.profile.CompanionEvolution
import eu.kanade.tachiyomi.data.profile.ReaderBadge
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStats
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.data.profile.XpProgress
import eu.kanade.tachiyomi.data.profile.readerProfileExtendedStats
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
        val profiles: List<ReaderProfile> = emptyList(),
        val stats: ReaderProfileStats? = null,
        val xp: XpProgress = CompanionEvolution.xpProgress(0L),
        val badges: List<ReaderBadge> = emptyList(),
        val loadFailed: Boolean = false,
        val saving: Boolean = false,
        val saveFailed: Boolean = false,
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val snapshot = readLocal { store.readAll() }
            val active = snapshot?.activeProfile
            mutableState.update {
                it.copy(
                    profile = active,
                    profiles = snapshot?.profiles.orEmpty(),
                    badges = active?.earnedBadges.orEmpty(),
                    loadFailed = active == null,
                )
            }
            refreshStats(active)
        }
    }

    private fun refreshStats(active: ReaderProfile?) {
        viewModelScope.launch(Dispatchers.IO) {
            // Family Mode: profile counts only eligible titles.
            val library = readLocal { getLibraryManga.await() }
                ?.filter { familyModeGate.isVisible(it.manga) }
            val duration = readLocal { getTotalReadDuration.await() }
            val bestStreak = active?.personalBestStreakDays ?: 0
            val stats = readerProfileExtendedStats(library, duration, bestStreak)
            val totalXp = CompanionEvolution.computeTotalXp(
                chaptersRead = stats.libraryChaptersRead ?: 0L,
                titlesCount = stats.titlesCount ?: 0,
                personalBestStreakDays = bestStreak,
            )
            mutableState.update {
                it.copy(
                    stats = stats,
                    xp = CompanionEvolution.xpProgress(totalXp),
                )
            }
        }
    }

    fun switchProfile(profileId: String) {
        viewModelScope.launch {
            val snapshot = readLocal { store.switchProfile(profileId) } ?: return@launch
            val active = snapshot.activeProfile
            mutableState.update {
                it.copy(
                    profile = active,
                    profiles = snapshot.profiles,
                    badges = active.earnedBadges,
                    saveFailed = false,
                )
            }
            refreshStats(active)
        }
    }

    fun createProfile(displayName: String, persona: ReaderPersona, onCreated: (ReaderProfile) -> Unit) {
        if (mutableState.value.saving) return
        viewModelScope.launch {
            val created = readLocal { store.createProfile(displayName, persona) } ?: return@launch
            val snapshot = readLocal { store.readAll() }
            mutableState.update {
                it.copy(
                    profile = created,
                    profiles = snapshot?.profiles ?: (it.profiles + created),
                    badges = created.earnedBadges,
                )
            }
            refreshStats(created)
            onCreated(created)
        }
    }

    fun saveCustomAvatar(profileId: String, bytes: ByteArray, onSaved: (String) -> Unit) {
        viewModelScope.launch {
            val path = readLocal { store.saveCustomAvatar(profileId, bytes) }
            if (path != null) onSaved(path)
        }
    }

    fun save(profile: ReaderProfile, onSaved: () -> Unit) {
        if (mutableState.value.saving || mutableState.value.profile == null) return
        mutableState.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launch {
            val saved = readLocal { store.save(profile) }
            val snapshot = if (saved != null) readLocal { store.readAll() } else null
            mutableState.update {
                it.copy(
                    profile = saved ?: it.profile,
                    profiles = snapshot?.profiles ?: it.profiles,
                    saving = false,
                    saveFailed = saved == null,
                )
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
