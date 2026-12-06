package tachiyomi.domain.category.smart

import eu.kanade.tachiyomi.source.model.SManga
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga

enum class SmartCategoryRuleKind {
    READING,
    COMPLETED,
    ON_HIATUS,
    PLAN_TO_READ,
    DROPPED,
    RECENTLY_UPDATED,
    GENRE_MATCH,
    SOURCE_MATCH,
}

data class SmartCategoryRule(
    val id: String,
    val kind: SmartCategoryRuleKind,
    val targetCategoryName: String,
    val enabled: Boolean = true,
    val matchGenres: Set<String> = emptySet(),
    val matchSourceIds: Set<Long> = emptySet(),
    val matchSourceNameContains: String? = null,
    val lookbackWindowMs: Long = DEFAULT_LOOKBACK_MS,
) {
    companion object {
        const val DAY_MS: Long = 24L * 60L * 60L * 1000L
        const val DEFAULT_LOOKBACK_MS: Long = 7L * DAY_MS
        const val RECENT_READ_WINDOW_MS: Long = 30L * DAY_MS
    }
}

data class SmartCategoryChange(
    val mangaId: Long,
    val mangaTitle: String,
    val previousCategoryIds: List<Long>,
    val targetCategoryNames: List<String>,
    val matchedRuleIds: List<String>,
)

data class SmartCategorizePlan(
    val categoriesToCreate: List<String>,
    val changes: List<SmartCategoryChange>,
    val skippedPinnedCategories: List<String>,
    val rejectedReservedTargets: List<String>,
) {
    val hasChanges: Boolean
        get() = changes.isNotEmpty()
}

/**
 * Pure, deterministic local Smart Categorizer over existing library metadata.
 *
 * Hard invariants:
 * - Zero AI, zero network, zero telemetry.
 * - Never materializes an "All" category (reserved name is always rejected).
 * - [SManga.ON_HIATUS] NEVER lands in Dropped (or any category named "Dropped").
 * - Pinned custom-order lock: categories with [Category.isPinned] are never re-sorted,
 *   refilled, added to, or stripped by rules.
 * - Existing non-pinned custom categories on a title are preserved (additive assignments).
 */
object SmartCategorizer {

    private const val RESERVED_ALL_NAME = "all"
    private const val DROPPED_NAME = "dropped"

    fun defaultRules(): List<SmartCategoryRule> = listOf(
        SmartCategoryRule(
            id = "reading",
            kind = SmartCategoryRuleKind.READING,
            targetCategoryName = "Reading",
            enabled = true,
            lookbackWindowMs = SmartCategoryRule.RECENT_READ_WINDOW_MS,
        ),
        SmartCategoryRule(
            id = "completed",
            kind = SmartCategoryRuleKind.COMPLETED,
            targetCategoryName = "Completed",
            enabled = true,
        ),
        SmartCategoryRule(
            id = "on_hiatus",
            kind = SmartCategoryRuleKind.ON_HIATUS,
            targetCategoryName = "On Hiatus",
            enabled = true,
        ),
        SmartCategoryRule(
            id = "plan_to_read",
            kind = SmartCategoryRuleKind.PLAN_TO_READ,
            targetCategoryName = "Plan to Read",
            enabled = true,
        ),
        SmartCategoryRule(
            id = "dropped",
            kind = SmartCategoryRuleKind.DROPPED,
            targetCategoryName = "Dropped",
            enabled = false,
        ),
        SmartCategoryRule(
            id = "recently_updated",
            kind = SmartCategoryRuleKind.RECENTLY_UPDATED,
            targetCategoryName = "Recently Updated",
            enabled = false,
            lookbackWindowMs = SmartCategoryRule.DEFAULT_LOOKBACK_MS,
        ),
    )

    fun preview(
        library: List<LibraryManga>,
        categories: List<Category>,
        rules: List<SmartCategoryRule>,
        nowMillis: Long,
        sourceNamesById: Map<Long, String> = emptyMap(),
    ): SmartCategorizePlan {
        val userCategories = categories.filterNot(Category::isSystemCategory)
        val categoriesByNormalizedName = userCategories.associateBy { it.name.trim().lowercase() }
        val categoriesById = userCategories.associateBy { it.id }

        val skippedPinned = linkedSetOf<String>()
        val rejectedReserved = linkedSetOf<String>()
        val activeRules = mutableListOf<SmartCategoryRule>()

        for (rule in rules) {
            if (!rule.enabled) continue
            val normalizedTarget = rule.targetCategoryName.trim().lowercase()
            if (normalizedTarget.isEmpty() || normalizedTarget == RESERVED_ALL_NAME) {
                rejectedReserved += rule.targetCategoryName.trim().ifEmpty { "All" }
                continue
            }
            val existing = categoriesByNormalizedName[normalizedTarget]
            if (existing != null && existing.isPinned) {
                skippedPinned += existing.name
                continue
            }
            activeRules += rule
        }

        val categoriesToCreate = linkedSetOf<String>()
        val changes = mutableListOf<SmartCategoryChange>()

        for (item in library) {
            val matchedRuleIds = mutableListOf<String>()
            val matchedTargetNames = linkedSetOf<String>()

            for (rule in activeRules) {
                if (!matchesRule(item, rule, nowMillis, sourceNamesById)) continue
                // Hard fence: ON_HIATUS never lands in Dropped regardless of target naming.
                if (
                    item.manga.status.toInt() == SManga.ON_HIATUS &&
                    (rule.kind == SmartCategoryRuleKind.DROPPED ||
                        rule.targetCategoryName.trim().lowercase() == DROPPED_NAME)
                ) {
                    continue
                }
                val canonicalName = categoriesByNormalizedName[rule.targetCategoryName.trim().lowercase()]?.name
                    ?: rule.targetCategoryName.trim()
                matchedRuleIds += rule.id
                matchedTargetNames += canonicalName
            }

            if (matchedTargetNames.isEmpty()) continue

            val existingUserCategoryIds = item.categories
                .filter { it != Category.UNCATEGORIZED_ID && it in categoriesById }
            val existingNormalizedNames = existingUserCategoryIds
                .mapNotNull { categoriesById[it]?.name?.trim()?.lowercase() }
                .toSet()

            val newlyAddedNames = matchedTargetNames.filter { name ->
                name.trim().lowercase() !in existingNormalizedNames
            }

            if (newlyAddedNames.isEmpty()) continue

            for (name in newlyAddedNames) {
                if (name.trim().lowercase() !in categoriesByNormalizedName) {
                    categoriesToCreate += name
                }
            }

            changes += SmartCategoryChange(
                mangaId = item.id,
                mangaTitle = item.manga.title,
                previousCategoryIds = existingUserCategoryIds,
                targetCategoryNames = newlyAddedNames,
                matchedRuleIds = matchedRuleIds,
            )
        }

        return SmartCategorizePlan(
            categoriesToCreate = categoriesToCreate.toList(),
            changes = changes,
            skippedPinnedCategories = skippedPinned.toList(),
            rejectedReservedTargets = rejectedReserved.toList(),
        )
    }

    internal fun matchesRule(
        item: LibraryManga,
        rule: SmartCategoryRule,
        nowMillis: Long,
        sourceNamesById: Map<Long, String>,
    ): Boolean {
        val status = item.manga.status.toInt()
        return when (rule.kind) {
            SmartCategoryRuleKind.READING -> {
                val recentlyRead = item.lastRead > 0L &&
                    item.lastRead <= nowMillis &&
                    (nowMillis - item.lastRead) <= rule.lookbackWindowMs
                val activeMidSeries = item.readCount > 0L &&
                    item.unreadCount > 0L &&
                    status != SManga.COMPLETED &&
                    status != SManga.PUBLISHING_FINISHED &&
                    status != SManga.CANCELLED &&
                    status != SManga.ON_HIATUS
                activeMidSeries || (recentlyRead && item.unreadCount > 0L && status != SManga.CANCELLED)
            }

            SmartCategoryRuleKind.COMPLETED -> {
                status == SManga.COMPLETED || status == SManga.PUBLISHING_FINISHED
            }

            SmartCategoryRuleKind.ON_HIATUS -> {
                status == SManga.ON_HIATUS
            }

            SmartCategoryRuleKind.PLAN_TO_READ -> {
                item.readCount == 0L &&
                    item.totalChapters > 0L &&
                    status != SManga.COMPLETED &&
                    status != SManga.PUBLISHING_FINISHED &&
                    status != SManga.CANCELLED &&
                    status != SManga.ON_HIATUS
            }

            SmartCategoryRuleKind.DROPPED -> {
                // ON_HIATUS is explicitly excluded and never lands in Dropped.
                status == SManga.CANCELLED
            }

            SmartCategoryRuleKind.RECENTLY_UPDATED -> {
                val freshestUpdate = maxOf(item.latestUpload, item.manga.lastUpdate)
                freshestUpdate > 0L &&
                    freshestUpdate <= nowMillis &&
                    (nowMillis - freshestUpdate) <= rule.lookbackWindowMs
            }

            SmartCategoryRuleKind.GENRE_MATCH -> {
                if (rule.matchGenres.isEmpty()) return false
                val wanted = rule.matchGenres.mapTo(hashSetOf()) { it.trim().lowercase() }
                item.manga.genre.orEmpty().any { it.trim().lowercase() in wanted }
            }

            SmartCategoryRuleKind.SOURCE_MATCH -> {
                val idMatch = rule.matchSourceIds.isNotEmpty() && item.manga.source in rule.matchSourceIds
                val nameFilter = rule.matchSourceNameContains?.trim().orEmpty()
                val nameMatch = nameFilter.isNotEmpty() &&
                    sourceNamesById[item.manga.source]?.contains(nameFilter, ignoreCase = true) == true
                idMatch || nameMatch
            }
        }
    }
}
