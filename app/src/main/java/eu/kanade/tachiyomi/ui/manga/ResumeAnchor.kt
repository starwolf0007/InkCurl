package eu.kanade.tachiyomi.ui.manga

/**
 * Resume anchor for the series page (QoL B): when a series is reopened, the
 * chapter list is positioned on the last-read chapter so the reader lands
 * where they left off instead of back at the top of the list.
 *
 * The last-read chapter itself comes from history via
 * [MangaViewModel.State.Success.lastReadChapter]; this only resolves where
 * that chapter sits in the displayed list.
 */
object ResumeAnchor {

    /**
     * Index into the series page's LazyColumn for [lastReadChapterId], or null
     * when there is nothing to anchor on (no reading history yet, or the
     * last-read chapter is not in the displayed — possibly filtered — list).
     *
     * [chapterItems] is the displayed chapter list (including any
     * missing-count separators); [leadingItemCount] is how many non-chapter
     * items the layout renders before the chapter items (info box, action
     * row, description, chapter header, and the broken-downloads notice when
     * present).
     */
    fun listIndex(
        chapterItems: List<ChapterList>,
        lastReadChapterId: Long?,
        leadingItemCount: Int,
    ): Int? {
        if (lastReadChapterId == null) return null
        val position = chapterItems.indexOfFirst {
            it is ChapterList.Item && it.chapter.id == lastReadChapterId
        }
        if (position < 0) return null
        return leadingItemCount + position
    }
}
