package eu.kanade.tachiyomi.ui.updates

import eu.kanade.presentation.updates.UpdatesUiModel
import eu.kanade.tachiyomi.data.download.model.Download
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.MangaCover
import tachiyomi.domain.updates.model.UpdatesWithRelations
import java.time.LocalDate
import java.time.ZoneId

class UpdatesGroupingTest {

    private fun epochFor(date: LocalDate): Long {
        return date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun updateItem(
        mangaId: Long,
        chapterId: Long,
        dateFetch: Long,
        selected: Boolean = false,
    ): UpdatesItem {
        val relation = UpdatesWithRelations(
            mangaId = mangaId,
            mangaTitle = "Series $mangaId",
            chapterId = chapterId,
            chapterName = "Chapter $chapterId",
            scanlator = null,
            chapterUrl = "/c/$chapterId",
            read = false,
            bookmark = false,
            lastPageRead = 0L,
            sourceId = 1L,
            dateFetch = dateFetch,
            coverData = MangaCover(mangaId, 1L, true, null, 0L),
        )
        return UpdatesItem(
            update = relation,
            downloadStateProvider = { Download.State.NOT_DOWNLOADED },
            downloadProgressProvider = { 0 },
            selected = selected,
        )
    }

    @Test
    fun collapsesGroupsOverThreeChaptersAndShowsGroupToggle() {
        val day = LocalDate.of(2026, 11, 20)
        val ts = epochFor(day)
        val items = (1..5).map { idx -> updateItem(mangaId = 10L, chapterId = idx.toLong(), dateFetch = ts) }

        val uiModels = UpdatesViewModel.State(
            isLoading = false,
            items = items,
        ).getUiModel()

        val chapterItems = uiModels.filterIsInstance<UpdatesUiModel.Item>()
        val toggles = uiModels.filterIsInstance<UpdatesUiModel.GroupToggle>()

        assertEquals(3, chapterItems.size)
        assertEquals(listOf(1L, 2L, 3L), chapterItems.map { it.item.update.chapterId })
        assertEquals(1, toggles.size)
        assertEquals(5, toggles.first().chapterCount)
        assertFalse(toggles.first().expanded)
    }

    @Test
    fun expandingGroupOrEnteringSelectionModeRevealsAllChapters() {
        val day = LocalDate.of(2026, 11, 20)
        val ts = epochFor(day)
        val items = (1..5).map { idx -> updateItem(mangaId = 10L, chapterId = idx.toLong(), dateFetch = ts) }

        val collapsedModels = UpdatesViewModel.State(isLoading = false, items = items).getUiModel()
        val groupKey = collapsedModels.filterIsInstance<UpdatesUiModel.GroupToggle>().first().groupKey

        val expandedModels = UpdatesViewModel.State(
            isLoading = false,
            items = items,
            expandedGroups = setOf(groupKey),
        ).getUiModel()
        assertEquals(5, expandedModels.filterIsInstance<UpdatesUiModel.Item>().size)
        assertTrue(expandedModels.filterIsInstance<UpdatesUiModel.GroupToggle>().first().expanded)

        val selectedItems = items.mapIndexed { idx, item -> item.copy(selected = idx == 0) }
        val selectionModels = UpdatesViewModel.State(
            isLoading = false,
            items = selectedItems,
            expandedGroups = emptySet(),
        ).getUiModel()
        assertEquals(5, selectionModels.filterIsInstance<UpdatesUiModel.Item>().size)
        assertTrue(selectionModels.filterIsInstance<UpdatesUiModel.GroupToggle>().first().expanded)
    }

    @Test
    fun separatesDistinctDatesAndTitlesCleanly() {
        val day1 = LocalDate.of(2026, 11, 20)
        val day2 = LocalDate.of(2026, 11, 19)
        val items = listOf(
            updateItem(mangaId = 1L, chapterId = 101L, dateFetch = epochFor(day1)),
            updateItem(mangaId = 2L, chapterId = 201L, dateFetch = epochFor(day1)),
            updateItem(mangaId = 1L, chapterId = 100L, dateFetch = epochFor(day2)),
        )

        val uiModels = UpdatesViewModel.State(isLoading = false, items = items).getUiModel()

        assertEquals(2, uiModels.filterIsInstance<UpdatesUiModel.Header>().size)
        assertEquals(3, uiModels.filterIsInstance<UpdatesUiModel.TitleHeader>().size)
        assertEquals(0, uiModels.filterIsInstance<UpdatesUiModel.GroupToggle>().size)
    }
}
