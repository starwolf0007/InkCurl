package tachiyomi.domain.family

/**
 * How a source is classified for Family Mode, normalized from the extension
 * manifest signals (`tachiyomix.contentWarning` first, legacy
 * `tachiyomi.extension.nsfw` second — an explicit adult value from either
 * wins). [UNKNOWN] covers sources with no loaded extension behind them
 * (uninstalled, not yet loaded, or unrecognized); it is never approvable and
 * never clears a title on its own.
 */
enum class SourceClassification {
    SAFE,
    MIXED,
    ADULT,
    UNKNOWN,
}

/** Why a title was hidden, retained for parent review behind the parent gate. */
enum class FamilyBlockReason {
    /** The title's source is not in the parent's approved set. */
    SOURCE_NOT_APPROVED,

    /** The source itself is classified adult; no title from it can be approved. */
    SOURCE_ADULT,

    /** Local/CBZ titles are hidden until the parent approves them individually. */
    LOCAL_TITLE_NOT_APPROVED,

    /** A parent keyword block matched the title, author, or artist. Always wins. */
    PARENT_BLOCKED,

    /** A denylisted genre/tag token matched (adult, erotica, hentai, …). */
    ADULT_METADATA,

    /** A linked tracker flags the title as adult. A missing tracker record gives no clearance. */
    TRACKER_ADULT,

    /** No usable rating signal: no genres and no description. Fail-closed. */
    UNKNOWN_METADATA,
}

sealed interface FamilyVerdict {
    data object Visible : FamilyVerdict

    data class Hidden(
        val reason: FamilyBlockReason,
        val detail: String? = null,
    ) : FamilyVerdict
}

/** Immutable snapshot of the parent's Family Mode configuration. */
data class FamilyFilterConfig(
    val enabled: Boolean,
    val approvedSourceIds: Set<Long>,
    val approvedLocalTitleIds: Set<Long>,
    val blockedKeywords: Set<String>,
    /**
     * Parent-approved title IDs across network (and optionally local) titles.
     * Supplements [approvedSourceIds]: an approved title is visible even if
     * its source is not in the source allowlist, while still respecting
     * [blockedKeywords] and hard adult signals above it.
     */
    val approvedTitleIds: Set<Long> = emptySet(),
) {
    companion object {
        val DISABLED = FamilyFilterConfig(
            enabled = false,
            approvedSourceIds = emptySet(),
            approvedLocalTitleIds = emptySet(),
            blockedKeywords = emptySet(),
            approvedTitleIds = emptySet(),
        )
    }
}

/** The metadata the filter decides on; deliberately free of Android/framework types. */
data class FamilyTitleInput(
    val mangaId: Long,
    val sourceId: Long,
    val isLocal: Boolean,
    val title: String,
    val author: String?,
    val artist: String?,
    val genres: List<String>?,
    val description: String?,
    /** True only on a positive tracker adult flag; null means no tracker record (no clearance). */
    val trackerAdult: Boolean?,
    /**
     * Whether this title is expected to carry metadata yet. Library, history,
     * and local titles are; network listing-stage results (search / browse /
     * storefront, before any details fetch) are not — for those, the source
     * classification is the clearance and only explicit adult signals hide.
     */
    val metadataExpected: Boolean = true,
)

/**
 * The Family Mode eligibility check (Lemmy consolidated package #dg378v +
 * Gemini hybrid spec #v758g5, Dec 2026). Pure and deterministic: Layers 1–3
 * run synchronously in memory on already-fetched metadata, and the same
 * verdict is used before rendering or opening a title on every surface.
 *
 * Fail-closed throughout: unknown rating = hidden, unknown source = hidden,
 * adult content is removed completely — never blurred, never placeholdered.
 */
object FamilyContentFilter {

    /**
     * Genre/tag tokens that mark a title adult on sight (case-insensitive,
     * word-level). From the decided Layer 2 rules.
     */
    val adultGenreTokens: Set<String> = setOf(
        "adult",
        "erotica",
        "hentai",
        "smut",
        "ecchi",
        "mature",
        "nsfw",
        "doujinshi",
        "pornographic",
        "bara",
        "shotacon",
        "lolicon",
        "18+",
        "r18",
        "r-18",
    )

    fun evaluate(
        config: FamilyFilterConfig,
        classification: SourceClassification,
        input: FamilyTitleInput,
    ): FamilyVerdict {
        if (!config.enabled) return FamilyVerdict.Visible

        // Parent blocks always win, even over title or source approvals.
        matchParentBlock(config, input)?.let { return it }

        // Hard adult findings take precedence over any approval.
        matchAdultGenre(input.genres)?.let { token ->
            return FamilyVerdict.Hidden(FamilyBlockReason.ADULT_METADATA, token)
        }
        if (input.trackerAdult == true) {
            return FamilyVerdict.Hidden(FamilyBlockReason.TRACKER_ADULT)
        }

        // Local/CBZ: hidden by default, individually parent-approved. An
        // approved local title skips the source and unknown-metadata gates —
        // the parent reviewed the title itself.
        if (input.isLocal) {
            return if (input.mangaId in config.approvedLocalTitleIds || input.mangaId in config.approvedTitleIds) {
                FamilyVerdict.Visible
            } else {
                FamilyVerdict.Hidden(FamilyBlockReason.LOCAL_TITLE_NOT_APPROVED)
            }
        }

        // Adult-classified sources are hard-blocked regardless of title or source approval.
        if (classification == SourceClassification.ADULT) {
            return FamilyVerdict.Hidden(FamilyBlockReason.SOURCE_ADULT)
        }

        // A title approval never overrides an unresolved source classification,
        // including the cold-start interval before extension loading completes.
        if (classification == SourceClassification.UNKNOWN) {
            return FamilyVerdict.Hidden(FamilyBlockReason.SOURCE_NOT_APPROVED)
        }

        // Title-level approval supplements the source allowlist: a parent-approved
        // network title is visible even if its source is not allowlisted (and skips
        // the unknown-metadata gate because the parent reviewed the title itself).
        if (input.mangaId in config.approvedTitleIds) {
            return FamilyVerdict.Visible
        }

        // Layer 1: source allowlist. An unknown classification never clears.
        if (input.sourceId !in config.approvedSourceIds) {
            return FamilyVerdict.Hidden(FamilyBlockReason.SOURCE_NOT_APPROVED)
        }

        // Layer 2/3: unresolved rating stays out of visible results — but
        // only where metadata is expected. A listing-stage network result
        // carries no genres/description yet; its approved source above is
        // the clearance at that stage.
        if (input.metadataExpected && input.genres.isNullOrEmpty() && input.description.isNullOrBlank()) {
            return FamilyVerdict.Hidden(FamilyBlockReason.UNKNOWN_METADATA)
        }

        return FamilyVerdict.Visible
    }

    fun isVisible(
        config: FamilyFilterConfig,
        classification: SourceClassification,
        input: FamilyTitleInput,
    ): Boolean = evaluate(config, classification, input) == FamilyVerdict.Visible

    /** Whether a source with this classification may be parent-approved at all. */
    fun isApprovable(classification: SourceClassification): Boolean {
        return classification == SourceClassification.SAFE || classification == SourceClassification.MIXED
    }

    private fun matchParentBlock(config: FamilyFilterConfig, input: FamilyTitleInput): FamilyVerdict.Hidden? {
        val keywords = config.blockedKeywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (keywords.isEmpty()) return null
        val fields = listOfNotNull(input.title, input.author, input.artist)
            .map { it.lowercase() }
        val hit = keywords.firstOrNull { keyword -> fields.any { it.contains(keyword) } }
        return hit?.let { FamilyVerdict.Hidden(FamilyBlockReason.PARENT_BLOCKED, it) }
    }

    private fun matchAdultGenre(genres: List<String>?): String? {
        if (genres.isNullOrEmpty()) return null
        for (genre in genres) {
            val normalized = genre.trim().lowercase()
            if (normalized in adultGenreTokens) return normalized
            // Word-level match so e.g. "Adult Romance" still trips on "adult".
            val words = normalized.split(Regex("[^a-z0-9+]+")).filter { it.isNotEmpty() }
            val hit = words.firstOrNull { it in adultGenreTokens }
            if (hit != null) return hit
        }
        return null
    }
}
