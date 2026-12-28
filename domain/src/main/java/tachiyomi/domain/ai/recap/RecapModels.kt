package tachiyomi.domain.ai.recap

import tachiyomi.domain.ai.AiExecutionMode
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

enum class RecapMode(val promptLabel: String) {
    SERIES_OVERVIEW("Series overview"),
    CHAPTER_RECAP("Current chapter recap"),
    PREVIOUSLY_ON("Previously on…"),
    CHARACTER_REFRESHER("Character refresher"),
    STORY_ARC_RECAP("Story arc recap"),
    INACTIVITY_RETURN_RECAP("Return catch-up"),
}

enum class RecapLength(val maxSentences: Int) {
    SHORT(3),
    STANDARD(6),
    DETAILED(10),
}

data class RecapRequest(
    val manga: Manga,
    val chapters: List<Chapter>,
    val mode: RecapMode,
    val length: RecapLength = RecapLength.STANDARD,
    val currentChapter: Chapter? = null,
    val currentPage: Int? = null,
    val isIncognito: Boolean = false,
    val forceRegenerate: Boolean = false,
)

data class RecapResult(
    val mangaId: Long,
    val mode: RecapMode,
    val safeThroughChapter: Double,
    val filtered: SpoilerFilteredText,
    val executionMode: AiExecutionMode,
    val providerLabel: String,
    val fromCache: Boolean,
    val fallbackReason: String? = null,
    val unredactedText: String? = null,
)
