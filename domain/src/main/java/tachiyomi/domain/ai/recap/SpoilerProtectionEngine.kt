package tachiyomi.domain.ai.recap

import tachiyomi.domain.chapter.model.Chapter

data class SpoilerBoundary(
    val mangaId: Long,
    val maxUnlockedChapterNumber: Double,
    val maxUnlockedChapterIndex: Int,
    val lastReadPageIndex: Int,
    val protectedKeywords: Set<String> = emptySet(),
    val strictFailClosed: Boolean = true,
)

data class SpoilerFilteredText(
    val visibleText: String,
    val hiddenSpoilerCount: Int,
    val blockedChapters: Set<Double>,
    val isRevealedByUser: Boolean = false,
)

/**
 * Fail-closed spoiler boundary and text sanitization engine.
 * Never exposes chapter metadata or mentions beyond the user's highest read
 * chapter unless the user explicitly taps to reveal hidden sentences.
 */
object SpoilerProtectionEngine {

    private val chapterMentionRegex = Regex(
        """(?i)(?:\b(?:chapter|ch\.?|episode|ep\.?)\s*(\d+(?:\.\d+)?)\b|\bc(\d+(?:\.\d+)?)\b)""",
    )
    private val sentenceSplitRegex = Regex(
        """(?i)(?<!\bch\.)(?<!\bep\.)(?<!\bno\.)(?<!\bvol\.)(?<!\bdr\.)(?<!\bmr\.)(?<!\bms\.)(?<!\bmrs\.)(?<!\bst\.)(?<=[.!?])\s+""",
    )

    fun computeBoundary(
        mangaId: Long,
        chapters: List<Chapter>,
        currentChapterOverride: Chapter? = null,
        currentPageOverride: Int? = null,
        protectedKeywords: Set<String> = emptySet(),
    ): SpoilerBoundary {
        if (chapters.isEmpty()) {
            return SpoilerBoundary(
                mangaId = mangaId,
                maxUnlockedChapterNumber = 0.0,
                maxUnlockedChapterIndex = -1,
                lastReadPageIndex = 0,
                protectedKeywords = protectedKeywords,
            )
        }

        val ordered = chapters.sortedWith(
            compareBy<Chapter> { if (it.isRecognizedNumber) it.chapterNumber else Double.MAX_VALUE }
                .thenBy { it.sourceOrder },
        )

        var highestIndex = -1
        var highestChapterNum = 0.0
        var lastPage = 0

        ordered.forEachIndexed { idx, ch ->
            val hasProgress = ch.read || ch.lastPageRead > 0L
            if (hasProgress) {
                highestIndex = idx
                val num = if (ch.isRecognizedNumber) ch.chapterNumber else (idx + 1).toDouble()
                if (num > highestChapterNum) {
                    highestChapterNum = num
                    lastPage = ch.lastPageRead.toInt().coerceAtLeast(0)
                }
            }
        }

        if (currentChapterOverride != null) {
            val overrideIdx = ordered.indexOfFirst { it.id == currentChapterOverride.id }
            val overrideNum = when {
                currentChapterOverride.isRecognizedNumber -> currentChapterOverride.chapterNumber
                overrideIdx >= 0 -> (overrideIdx + 1).toDouble()
                else -> 0.0
            }
            if (highestIndex >= 0 && overrideNum > 0.0 && overrideNum < highestChapterNum) {
                highestChapterNum = overrideNum
                if (overrideIdx >= 0) highestIndex = overrideIdx
                lastPage =
                    currentPageOverride?.coerceAtLeast(0)
                        ?: currentChapterOverride.lastPageRead.toInt().coerceAtLeast(0)
            } else if (highestIndex < 0 && (currentPageOverride ?: 0) > 0 && overrideNum > 0.0) {
                highestChapterNum = overrideNum
                if (overrideIdx >= 0) highestIndex = overrideIdx
                lastPage = currentPageOverride!!.coerceAtLeast(0)
            }
        } else if (currentPageOverride != null && highestIndex >= 0) {
            lastPage = currentPageOverride.coerceAtLeast(0)
        }

        return SpoilerBoundary(
            mangaId = mangaId,
            maxUnlockedChapterNumber = highestChapterNum.coerceAtLeast(0.0),
            maxUnlockedChapterIndex = highestIndex,
            lastReadPageIndex = lastPage,
            protectedKeywords = protectedKeywords,
        )
    }

    fun filterAllowedChapters(
        chapters: List<Chapter>,
        boundary: SpoilerBoundary,
    ): List<Chapter> {
        if (boundary.maxUnlockedChapterIndex < 0 && boundary.maxUnlockedChapterNumber <= 0.0) {
            return emptyList()
        }
        val ordered = chapters.sortedWith(
            compareBy<Chapter> { if (it.isRecognizedNumber) it.chapterNumber else Double.MAX_VALUE }
                .thenBy { it.sourceOrder },
        )
        return ordered.filterIndexed { idx, ch ->
            if (ch.isRecognizedNumber) {
                ch.chapterNumber <= boundary.maxUnlockedChapterNumber + 1e-6
            } else {
                idx <= boundary.maxUnlockedChapterIndex
            }
        }
    }

    fun sanitize(
        rawText: String,
        boundary: SpoilerBoundary,
        explicitUserReveal: Boolean = false,
    ): SpoilerFilteredText {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return SpoilerFilteredText(
                visibleText = "",
                hiddenSpoilerCount = 0,
                blockedChapters = emptySet(),
                isRevealedByUser = explicitUserReveal,
            )
        }
        if (explicitUserReveal) {
            return SpoilerFilteredText(
                visibleText = trimmed,
                hiddenSpoilerCount = 0,
                blockedChapters = emptySet(),
                isRevealedByUser = true,
            )
        }

        val sentences = trimmed.split(sentenceSplitRegex)
        val blocked = linkedSetOf<Double>()
        var hiddenCount = 0
        val placeholder = if (boundary.maxUnlockedChapterNumber > 0.0) {
            "[Spoiler hidden past Ch. ${formatChapterNumber(boundary.maxUnlockedChapterNumber)}]"
        } else {
            "[Spoiler hidden — no chapters read yet]"
        }

        val clean = sentences.map { sentence ->
            val futureNums = chapterMentionRegex.findAll(sentence)
                .mapNotNull { match ->
                    (match.groupValues[1].ifEmpty { match.groupValues[2] }).toDoubleOrNull()
                }
                .filter { it > boundary.maxUnlockedChapterNumber + 1e-6 }
                .toList()
            val hitsKeyword = boundary.protectedKeywords.any { kw ->
                kw.isNotBlank() && sentence.contains(kw, ignoreCase = true)
            }
            if (futureNums.isNotEmpty() || hitsKeyword) {
                blocked += futureNums
                hiddenCount++
                placeholder
            } else {
                sentence
            }
        }

        return SpoilerFilteredText(
            visibleText = clean.joinToString(" "),
            hiddenSpoilerCount = hiddenCount,
            blockedChapters = blocked,
            isRevealedByUser = false,
        )
    }

    fun formatChapterNumber(number: Double): String {
        return if (number % 1.0 == 0.0) number.toInt().toString() else number.toString()
    }
}
