package eu.kanade.domain.family

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import mihon.domain.extension.model.ContentWarning
import tachiyomi.domain.family.CoverSplashContent
import tachiyomi.domain.family.CoverSplashPolicy
import tachiyomi.domain.family.FamilyContentFilter
import tachiyomi.domain.family.FamilyFilterConfig
import tachiyomi.domain.family.FamilyModePreferences
import tachiyomi.domain.family.FamilyTitleInput
import tachiyomi.domain.family.FamilyVerdict
import tachiyomi.domain.family.SourceClassification
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.updates.model.UpdatesWithRelations
import tachiyomi.source.local.isLocal

/**
 * The single Family Mode eligibility gate every surface consults (Lemmy
 * package #dg378v: "use the same eligibility check before rendering Library,
 * Continue Reading, Shelf, Storefront, Search, Updates, History, and profile
 * counts, and before opening notifications or deep links").
 *
 * Holds a live [Snapshot] of the parent's configuration, the active reader
 * profile, and the source classifications derived from loaded extensions.
 * Profile-scoped: when [FamilyModePreferences.gatedProfileIds] is non-empty,
 * the gate is active only while the current profile is in that set; ungated
 * profiles (e.g. a parent's profile) pass through without restriction.
 *
 * The snapshot starts fail-closed: until extensions have loaded, every
 * classification is [SourceClassification.UNKNOWN], so while the active
 * profile is gated nothing renders before the gate is ready.
 */
@Inject
@SingleIn(AppScope::class)
class FamilyModeGate(
    val preferences: FamilyModePreferences,
    extensionManager: ExtensionManager,
    private val getManga: GetManga,
    private val profileStore: ReaderProfileStore,
) {

    data class Snapshot(
        val config: FamilyFilterConfig,
        val classifications: Map<Long, SourceClassification>,
        val activeProfileId: String = ReaderProfile.DEFAULT_PROFILE_ID,
        val gatedProfileIds: Set<String> = emptySet(),
    )

    private data class RawPolicy(
        val enabled: Boolean,
        val approvedSourceIds: Set<Long>,
        val approvedLocalTitleIds: Set<Long>,
        val approvedTitleIds: Set<Long>,
        val blockedKeywords: Set<String>,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val rawPolicyFlow = combine(
        preferences.enabled.changes(),
        preferences.approvedSourceIds.changes(),
        preferences.approvedLocalTitleIds.changes(),
        preferences.approvedTitleIds.changes(),
        preferences.blockedKeywords.changes(),
    ) { enabled, approvedSources, approvedLocal, approvedTitles, blockedKeywords ->
        RawPolicy(
            enabled = enabled,
            approvedSourceIds = approvedSources,
            approvedLocalTitleIds = approvedLocal,
            approvedTitleIds = approvedTitles,
            blockedKeywords = blockedKeywords,
        )
    }

    val snapshot: StateFlow<Snapshot> = combine(
        rawPolicyFlow,
        preferences.gatedProfileIds.changes(),
        profileStore.activeProfileIdFlow,
        extensionManager.loadedExtensionsFlow,
    ) { policy, gatedProfiles, activeProfileId, extensions ->
        val effectivelyEnabled = isEffectiveForProfile(
            enabled = policy.enabled,
            gatedProfileIds = gatedProfiles,
            activeProfileId = activeProfileId,
        )
        Snapshot(
            config = FamilyFilterConfig(
                enabled = effectivelyEnabled,
                approvedSourceIds = policy.approvedSourceIds,
                approvedLocalTitleIds = policy.approvedLocalTitleIds,
                blockedKeywords = policy.blockedKeywords,
                approvedTitleIds = policy.approvedTitleIds,
            ),
            classifications = classificationsOf(extensions),
            activeProfileId = activeProfileId,
            gatedProfileIds = gatedProfiles,
        )
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        run {
            val initialProfileId = profileStore.activeProfileIdFlow.value
            val initialGated = preferences.gatedProfileIds.get()
            Snapshot(
                config = FamilyFilterConfig(
                    enabled = isEffectiveForProfile(
                        enabled = preferences.enabled.get(),
                        gatedProfileIds = initialGated,
                        activeProfileId = initialProfileId,
                    ),
                    approvedSourceIds = preferences.approvedSourceIds.get(),
                    approvedLocalTitleIds = preferences.approvedLocalTitleIds.get(),
                    blockedKeywords = preferences.blockedKeywords.get(),
                    approvedTitleIds = preferences.approvedTitleIds.get(),
                ),
                classifications = emptyMap(),
                activeProfileId = initialProfileId,
                gatedProfileIds = initialGated,
            )
        },
    )

    fun current(): Snapshot {
        val cached = snapshot.value
        val profileId = profileStore.activeProfileIdFlow.value
        // The combined flow can lag a profile switch. Synchronous callers
        // must not briefly inherit an ungated profile's config.
        if (cached.activeProfileId != profileId || cached.config.enabled != preferences.isEffectiveForProfile(profileId)) {
            return snapshotForProfile(profileId)
        }
        return cached
    }

    /** Explicit policy for an isolated sync pass; never consult a later active profile. */
    fun snapshotForProfile(profileId: String): Snapshot = Snapshot(
        config = FamilyFilterConfig(
            enabled = preferences.isEffectiveForProfile(profileId),
            approvedSourceIds = preferences.approvedSourceIds.get(),
            approvedLocalTitleIds = preferences.approvedLocalTitleIds.get(),
            blockedKeywords = preferences.blockedKeywords.get(),
            approvedTitleIds = preferences.approvedTitleIds.get(),
        ),
        classifications = snapshot.value.classifications,
        activeProfileId = profileId,
        gatedProfileIds = preferences.gatedProfileIds.get(),
    )

    fun isVisibleForSnapshot(manga: Manga, policy: Snapshot): Boolean =
        FamilyContentFilter.isVisible(
            policy.config,
            policy.classifications[manga.source] ?: SourceClassification.UNKNOWN,
            manga.toFamilyInput(),
        )

    fun isEnabled(): Boolean = current().config.enabled

    fun classificationOf(sourceId: Long): SourceClassification {
        return snapshot.value.classifications[sourceId] ?: SourceClassification.UNKNOWN
    }

    fun verdict(manga: Manga): FamilyVerdict = verdict(manga, metadataExpected = true)

    /**
     * @param metadataExpected false for network listing-stage results
     *   (search / browse / storefront), whose titles carry no genres or
     *   description until a details fetch — the source classification is
     *   their clearance at that stage.
     */
    fun verdict(manga: Manga, metadataExpected: Boolean): FamilyVerdict {
        val snap = current()
        return FamilyContentFilter.evaluate(
            snap.config,
            snap.classifications[manga.source] ?: SourceClassification.UNKNOWN,
            manga.toFamilyInput(metadataExpected),
        )
    }

    /**
     * What the cover splash may show for this title. The gate runs before
     * the cover model is composed: a title that is not [FamilyVerdict.Visible]
     * yields [CoverSplashContent.NEUTRAL], so its cover never appears —
     * including in the splash or the first frame.
     */
    fun splashContent(manga: Manga): CoverSplashContent {
        val snap = current()
        return CoverSplashPolicy.contentFor(
            snap.config,
            snap.classifications[manga.source] ?: SourceClassification.UNKNOWN,
            manga.toFamilyInput(),
        )
    }

    fun isVisible(manga: Manga): Boolean = verdict(manga) == FamilyVerdict.Visible

    fun isVisible(manga: Manga, metadataExpected: Boolean): Boolean {
        return verdict(manga, metadataExpected) == FamilyVerdict.Visible
    }

    fun filterVisible(mangas: List<Manga>): List<Manga> {
        if (!isEnabled()) return mangas
        return mangas.filter(::isVisible)
    }

    /** [filterVisible] for network listing-stage results; see [verdict]. */
    fun filterNetworkVisible(mangas: List<Manga>): List<Manga> {
        if (!isEnabled()) return mangas
        return mangas.filter { isVisible(it, metadataExpected = false) }
    }

    /** Whether a source may be entered at all while Family Mode is on. */
    fun isSourceApproved(sourceId: Long): Boolean {
        val snap = current()
        if (!snap.config.enabled) return true
        return sourceId in snap.config.approvedSourceIds &&
            FamilyContentFilter.isApprovable(snap.classifications[sourceId] ?: SourceClassification.UNKNOWN)
    }

    fun filterSourceIds(sourceIds: List<Long>): List<Long> {
        if (!isEnabled()) return sourceIds
        return sourceIds.filter(::isSourceApproved)
    }

    /**
     * History rows carry no metadata of their own, so resolve each title and
     * keep only visible ones. A title that cannot be resolved is dropped —
     * fail-closed, never rendered on a guess.
     */
    suspend fun filterHistory(entries: List<HistoryWithRelations>): List<HistoryWithRelations> {
        if (!isEnabled() || entries.isEmpty()) return entries
        // One batch resolution for every distinct title instead of a lookup
        // per title; a title missing from the result is unresolvable and
        // drops, exactly as a failed per-title lookup did.
        val mangaById = getManga.await(entries.map { it.mangaId }.distinct())
        return entries.filter { entry -> mangaById[entry.mangaId]?.let(::isVisible) == true }
    }

    /** Same treatment as [filterHistory] for the Updates surface. */
    suspend fun filterUpdates(entries: List<UpdatesWithRelations>): List<UpdatesWithRelations> {
        if (!isEnabled() || entries.isEmpty()) return entries
        val mangaById = getManga.await(entries.map { it.mangaId }.distinct())
        return entries.filter { entry -> mangaById[entry.mangaId]?.let(::isVisible) == true }
    }

    companion object {
        fun isEffectiveForProfile(
            enabled: Boolean,
            gatedProfileIds: Set<String>,
            activeProfileId: String,
        ): Boolean {
            return FamilyModePreferences.isEffectiveForProfile(enabled, gatedProfileIds, activeProfileId)
        }

        /**
         * Maps loaded extensions to per-source classifications. When two
         * extensions expose the same source ID, the most restrictive
         * classification wins.
         */
        fun classificationsOf(extensions: List<Extension.Loaded>): Map<Long, SourceClassification> {
            val result = mutableMapOf<Long, SourceClassification>()
            for (extension in extensions) {
                val classification = when (extension.contentWarning) {
                    ContentWarning.SAFE -> SourceClassification.SAFE
                    ContentWarning.MIXED -> SourceClassification.MIXED
                    ContentWarning.NSFW -> SourceClassification.ADULT
                }
                for (source in extension.sources) {
                    val existing = result[source.id]
                    result[source.id] = if (existing == null) {
                        classification
                    } else {
                        maxOf(existing, classification, compareBy { it.restrictiveness })
                    }
                }
            }
            return result
        }

        private val SourceClassification.restrictiveness: Int
            get() = when (this) {
                SourceClassification.SAFE -> 0
                SourceClassification.MIXED -> 1
                SourceClassification.UNKNOWN -> 2
                SourceClassification.ADULT -> 3
            }
    }
}

fun Manga.toFamilyInput(metadataExpected: Boolean = true): FamilyTitleInput {
    return FamilyTitleInput(
        mangaId = id,
        sourceId = source,
        isLocal = isLocal(),
        title = title,
        author = author,
        artist = artist,
        genres = genre,
        description = description,
        // No tracker adult flag is stored on local track records in this
        // build, so the signal is absent (which gives no clearance, and the
        // genre/source gates still apply in full).
        trackerAdult = null,
        metadataExpected = metadataExpected,
    )
}
