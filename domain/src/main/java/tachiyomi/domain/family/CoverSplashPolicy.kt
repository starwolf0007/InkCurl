package tachiyomi.domain.family

/** What a cover splash surface is allowed to show for a title. */
enum class CoverSplashContent {
    /** The title's own cover may be shown. */
    COVER,

    /**
     * Only the neutral surface (no cover, no title) may be shown. Used
     * whenever the title is not cleared to appear at all.
     */
    NEUTRAL,
}

/**
 * The Family Mode gate for the cover splash (gap round 2, item 4).
 *
 * The splash is a rendering surface like any other, so it consumes the
 * exact same eligibility verdict as the Library: a title the filter hides
 * gets [CoverSplashContent.NEUTRAL] — its cover never reaches composition,
 * including in the splash or the first frame. Family Mode off always
 * yields [CoverSplashContent.COVER].
 */
object CoverSplashPolicy {

    fun contentFor(
        config: FamilyFilterConfig,
        classification: SourceClassification,
        input: FamilyTitleInput,
    ): CoverSplashContent {
        return if (FamilyContentFilter.isVisible(config, classification, input)) {
            CoverSplashContent.COVER
        } else {
            CoverSplashContent.NEUTRAL
        }
    }
}
