package eu.kanade.tachiyomi.ui.profile

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.tachiyomi.data.profile.CompanionEvolution
import eu.kanade.tachiyomi.data.profile.ProfileChangeAuthorization
import eu.kanade.tachiyomi.data.profile.ReaderBadge
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStats
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.data.profile.XpProgress
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.profile.readerProfileExtendedStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.manga.interactor.GetLibraryManga
import java.io.ByteArrayOutputStream

private const val MAX_AVATAR_BYTES = 5 * 1024 * 1024 // 5 MiB cap
private const val MILLIS_PER_DAY = 86_400_000L

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
internal class ReaderProfileViewModel(
    private val store: ReaderProfileStore,
    private val getLibraryManga: GetLibraryManga,
    private val getTotalReadDuration: GetTotalReadDuration,
    private val getHistory: GetHistory,
    private val familyModeGate: FamilyModeGate,
    private val syncManager: SyncManager,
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
        val profileChangeFailed: Boolean = false,
        val changingProfile: Boolean = false,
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
                ?.distinctBy { it.id }
            val duration = readLocal { getTotalReadDuration.await() }
            val readEpochDays = library.orEmpty()
                .flatMap { manga -> readLocal { getHistory.await(manga.id) }.orEmpty() }
                .mapNotNull { it.readAt?.time?.takeIf { at -> at > 0L }?.div(MILLIS_PER_DAY) }
            val bestStreak = CompanionEvolution.computePersonalBestStreakDays(
                readEpochDays = readEpochDays,
                previousBest = active?.personalBestStreakDays ?: 0,
            )
            val stats = readerProfileExtendedStats(library, duration, bestStreak)
            val earnedIds = active?.earnedBadges?.mapTo(mutableSetOf()) { it.id }.orEmpty()
            val badgeBonusXp = CompanionEvolution.badgeBonusXp(earnedIds)
            val totalXp = CompanionEvolution.computeTotalXp(
                chaptersRead = stats.libraryChaptersRead ?: 0L,
                titlesCount = stats.titlesCount ?: 0,
                personalBestStreakDays = bestStreak,
                badgeBonusXp = badgeBonusXp,
            )
            mutableState.update {
                it.copy(
                    stats = stats,
                    xp = CompanionEvolution.xpProgress(totalXp),
                )
            }
        }
    }

    val familyPreferences get() = familyModeGate.preferences

    fun requiresParentAuthorization(): Boolean =
        familyPreferences.isEffectiveForProfile(store.activeProfileIdFlow.value)

    fun rejectProfileChange() {
        mutableState.update { it.copy(profileChangeFailed = true, changingProfile = false) }
    }

    fun switchProfile(profileId: String, authorization: ProfileChangeAuthorization? = null) {
        if (mutableState.value.changingProfile || mutableState.value.saving) return
        mutableState.update { it.copy(changingProfile = true, profileChangeFailed = false) }
        viewModelScope.launch {
            val snapshot = readLocal { store.switchProfile(profileId, authorization) }
            if (snapshot == null) {
                rejectProfileChange()
                return@launch
            }
            syncManager.onProfileChanged()
            val active = snapshot.activeProfile
            mutableState.update {
                it.copy(
                    profile = active,
                    profiles = snapshot.profiles,
                    badges = active.earnedBadges,
                    saveFailed = false,
                    changingProfile = false,
                )
            }
            refreshStats(active)
        }
    }

    fun createProfile(
        displayName: String,
        persona: ReaderPersona,
        authorization: ProfileChangeAuthorization? = null,
        onCreated: (ReaderProfile) -> Unit,
    ) {
        if (mutableState.value.saving || mutableState.value.changingProfile) return
        mutableState.update { it.copy(changingProfile = true, profileChangeFailed = false) }
        viewModelScope.launch {
            val created = readLocal { store.createProfile(displayName, persona, authorization) }
            if (created == null) {
                rejectProfileChange()
                return@launch
            }
            syncManager.onProfileChanged()
            val snapshot = readLocal { store.readAll() }
            mutableState.update {
                it.copy(
                    profile = created,
                    profiles = snapshot?.profiles ?: (it.profiles + created),
                    badges = created.earnedBadges,
                    changingProfile = false,
                )
            }
            refreshStats(created)
            onCreated(created)
        }
    }

    fun importCustomAvatar(
        contentResolver: ContentResolver,
        uri: Uri,
        profileId: String,
        onSaved: (String) -> Unit,
        onRejected: () -> Unit,
    ) {
        viewModelScope.launch {
            val path = readLocal {
                withContext(Dispatchers.IO) {
                    val bytes = contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_AVATAR_BYTES) return@use null
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray().takeIf { it.isNotEmpty() }
                    } ?: return@withContext null
                    store.saveCustomAvatar(profileId, bytes)
                }
            }
            if (path != null) {
                onSaved(path)
            } else {
                onRejected()
            }
        }
    }

    fun discardDraftAvatar(path: String?) {
        if (path.isNullOrBlank()) return
        viewModelScope.launch {
            readLocal { store.deleteAvatarIfUnused(path) }
        }
    }

    fun save(profile: ReaderProfile, onSaved: () -> Unit) {
        if (mutableState.value.saving || mutableState.value.changingProfile || mutableState.value.profile == null) return
        val previousAvatarPath = mutableState.value.profile?.customAvatarPath
        mutableState.update { it.copy(saving = true, saveFailed = false) }
        viewModelScope.launch {
            val saved = readLocal { store.save(profile) }
            val snapshot = if (saved != null) readLocal { store.readAll() } else null
            if (saved != null && previousAvatarPath != null && previousAvatarPath != saved.customAvatarPath) {
                readLocal { store.deleteAvatarIfUnused(previousAvatarPath) }
            }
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
