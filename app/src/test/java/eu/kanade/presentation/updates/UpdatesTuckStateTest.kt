package eu.kanade.presentation.updates

import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.updates.UpdatesItem
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.datetime.LocalDate
import org.junit.jupiter.api.Test
import tachiyomi.domain.updates.model.UpdatesWithRelations

class UpdatesTuckStateTest {

    private val tuckPx = 144
    private val untuckPx = 48

    @Test
    fun `tucks past threshold and untucks below hysteresis threshold`() {
        computeUpdatesScrolledCompact(0, 0, tuckPx, untuckPx, previouslyCompact = false, selectionMode = false) shouldBe false
        computeUpdatesScrolledCompact(0, tuckPx, tuckPx, untuckPx, previouslyCompact = false, selectionMode = false) shouldBe true
        computeUpdatesScrolledCompact(1, 0, tuckPx, untuckPx, previouslyCompact = false, selectionMode = false) shouldBe true
        computeUpdatesScrolledCompact(0, untuckPx, tuckPx, untuckPx, previouslyCompact = true, selectionMode = false) shouldBe true
        computeUpdatesScrolledCompact(0, untuckPx - 1, tuckPx, untuckPx, previouslyCompact = true, selectionMode = false) shouldBe false
    }

    @Test
    fun `selection mode forces untucked state`() {
        computeUpdatesScrolledCompact(3, 300, tuckPx, untuckPx, previouslyCompact = true, selectionMode = true) shouldBe false
    }

    @Test
    fun `filterTuckedUpdatesUiModels hides chapters of tucked groups and restores tapped group in place`() {
        val g1Item = dummyUpdatesItem(mangaId = 1L, chapterId = 11L, title = "Witch Hat Atelier")
        val g2Item = dummyUpdatesItem(mangaId = 2L, chapterId = 21L, title = "Dandadan")

        val models = listOf(
            UpdatesUiModel.Header(LocalDate(2026, 12, 8)),
            UpdatesUiModel.TitleHeader(g1Item, listOf(g1Item), groupKey = "2026-12-08#1", expanded = false),
            UpdatesUiModel.Item(g1Item),
            UpdatesUiModel.GroupToggle(groupKey = "2026-12-08#1", expanded = false, chapterCount = 5),
            UpdatesUiModel.TitleHeader(g2Item, listOf(g2Item), groupKey = "2026-12-08#2", expanded = false),
            UpdatesUiModel.Item(g2Item),
        )

        filterTuckedUpdatesUiModels(models, isScrolledCompact = false, emptySet()) shouldHaveSize 6

        val allTucked = filterTuckedUpdatesUiModels(models, isScrolledCompact = true, emptySet())
        allTucked.map { it::class } shouldBe listOf(
            UpdatesUiModel.Header::class,
            UpdatesUiModel.TitleHeader::class,
            UpdatesUiModel.TitleHeader::class,
        )

        val g1Expanded = filterTuckedUpdatesUiModels(
            uiModels = models,
            isScrolledCompact = true,
            manuallyExpandedGroups = setOf("2026-12-08#1"),
        )
        g1Expanded.map { it::class } shouldBe listOf(
            UpdatesUiModel.Header::class,
            UpdatesUiModel.TitleHeader::class,
            UpdatesUiModel.Item::class,
            UpdatesUiModel.GroupToggle::class,
            UpdatesUiModel.TitleHeader::class,
        )
    }

    private fun dummyUpdatesItem(mangaId: Long, chapterId: Long, title: String): UpdatesItem {
        val relation = UpdatesWithRelations(
            mangaId = mangaId,
            mangaTitle = title,
            chapterId = chapterId,
            chapterName = "Ch. 1",
            scanlator = null,
            chapterUrl = "",
            read = false,
            bookmark = false,
            lastPageRead = 0L,
            sourceId = 1L,
            dateFetch = 0L,
            coverData = tachiyomi.domain.manga.model.MangaCover(
                mangaId = mangaId,
                sourceId = 1L,
                isMangaFavorite = true,
                url = null,
                lastModified = 0L,
            ),
        )
        return UpdatesItem(
            update = relation,
            downloadStateProvider = { Download.State.NOT_DOWNLOADED },
            downloadProgressProvider = { 0 },
            selected = false,
        )
    }
}
