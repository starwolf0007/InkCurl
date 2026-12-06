package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.category.smart.SmartCategorizePlan
import tachiyomi.domain.category.smart.SmartCategorizer
import tachiyomi.domain.category.smart.SmartCategoryRule
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.repository.MangaRepository

data class SmartCategorizeUndoSnapshot(
    val previousAssignments: Map<Long, List<Long>>,
    val createdCategoryIds: List<Long>,
    val appliedAtMillis: Long,
) {
    val affectedCount: Int
        get() = previousAssignments.size
}

/**
 * Coordinates dry-run preview, confirmed apply, and one-step undo for [SmartCategorizer].
 *
 * - Runs all library scans off the UI thread ([Dispatchers.Default] / IO).
 * - Never reorders existing categories (newly created rule categories append at the end).
 * - Never modifies pinned categories or creates a materialized "All" category.
 * - Keeps an in-memory [SmartCategorizeUndoSnapshot] of the most recent applied run.
 */
@Inject
@SingleIn(AppScope::class)
class ApplySmartCategories(
    private val mangaRepository: MangaRepository,
    private val categoryRepository: CategoryRepository,
    private val libraryPreferences: LibraryPreferences,
) {
    private val mutex = Mutex()

    private val _lastSnapshot = MutableStateFlow<SmartCategorizeUndoSnapshot?>(null)
    val lastSnapshot: StateFlow<SmartCategorizeUndoSnapshot?> = _lastSnapshot.asStateFlow()

    suspend fun preview(
        rules: List<SmartCategoryRule>,
        nowMillis: Long = System.currentTimeMillis(),
        sourceNamesById: Map<Long, String> = emptyMap(),
    ): SmartCategorizePlan = withContext(Dispatchers.Default) {
        val library = mangaRepository.getLibraryManga()
        val categories = categoryRepository.getAll()
        SmartCategorizer.preview(
            library = library,
            categories = categories,
            rules = rules,
            nowMillis = nowMillis,
            sourceNamesById = sourceNamesById,
        )
    }

    suspend fun apply(
        plan: SmartCategorizePlan,
        nowMillis: Long = System.currentTimeMillis(),
    ): ApplyResult = mutex.withLock {
        if (!plan.hasChanges) return@withLock ApplyResult.NothingToApply

        withContext(Dispatchers.IO) {
            try {
                val beforeCategories = categoryRepository.getAll()
                    .filterNot(Category::isSystemCategory)
                val existingIdsBefore = beforeCategories.mapTo(hashSetOf()) { it.id }
                val existingByNormName = beforeCategories.associateBy { it.name.trim().lowercase() }

                val sort = libraryPreferences.sortingMode.get()
                val initialFlags = sort.type.flag or sort.direction.flag

                // Create only missing, non-pinned, non-"All" categories (appended; never reorders).
                val toCreate = plan.categoriesToCreate
                    .map { it.trim() }
                    .filter { name ->
                        val norm = name.lowercase()
                        norm.isNotEmpty() &&
                            norm != "all" &&
                            norm !in existingByNormName
                    }
                    .distinctBy { it.lowercase() }

                if (toCreate.isNotEmpty()) {
                    categoryRepository.insertAll(
                        toCreate.map { name -> NewCategory(name = name, flags = initialFlags) },
                    )
                }

                val afterCategories = categoryRepository.getAll()
                    .filterNot(Category::isSystemCategory)
                val byNormName = afterCategories.associateBy { it.name.trim().lowercase() }
                val pinnedIds = afterCategories.filter { it.isPinned }.mapTo(hashSetOf()) { it.id }
                val createdCategoryIds = afterCategories
                    .filter { it.id !in existingIdsBefore }
                    .map { it.id }

                val previousAssignments = linkedMapOf<Long, List<Long>>()

                for (change in plan.changes) {
                    val targetIds = change.targetCategoryNames
                        .mapNotNull { name -> byNormName[name.trim().lowercase()]?.id }
                        .filter { it !in pinnedIds }
                    if (targetIds.isEmpty()) continue

                    val currentIds = change.previousCategoryIds
                    val mergedIds = (currentIds + targetIds).distinct()
                    if (mergedIds == currentIds) continue

                    previousAssignments[change.mangaId] = currentIds
                    mangaRepository.setMangaCategories(change.mangaId, mergedIds)
                }

                if (previousAssignments.isEmpty()) {
                    return@withContext ApplyResult.NothingToApply
                }

                val snapshot = SmartCategorizeUndoSnapshot(
                    previousAssignments = previousAssignments,
                    createdCategoryIds = createdCategoryIds,
                    appliedAtMillis = nowMillis,
                )
                _lastSnapshot.value = snapshot

                ApplyResult.Applied(
                    updatedTitles = previousAssignments.size,
                    createdCategories = createdCategoryIds.size,
                )
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Smart Categorizer apply failed" }
                ApplyResult.Error(e)
            }
        }
    }

    suspend fun undo(): UndoResult = mutex.withLock {
        val snapshot = _lastSnapshot.value ?: return@withLock UndoResult.NothingToUndo

        withContext(Dispatchers.IO) {
            try {
                for ((mangaId, previousIds) in snapshot.previousAssignments) {
                    mangaRepository.setMangaCategories(mangaId, previousIds)
                }

                // Clean up newly created categories from this run only if they are now empty and unpinned.
                if (snapshot.createdCategoryIds.isNotEmpty()) {
                    val library = mangaRepository.getLibraryManga()
                    val stillUsed = library.flatMapTo(hashSetOf()) { it.categories }
                    val allCategories = categoryRepository.getAll().associateBy { it.id }
                    for (createdId in snapshot.createdCategoryIds) {
                        val cat = allCategories[createdId] ?: continue
                        if (!cat.isPinned && createdId !in stillUsed) {
                            categoryRepository.delete(createdId)
                        }
                    }
                }

                _lastSnapshot.value = null
                UndoResult.Undone(restoredTitles = snapshot.affectedCount)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Smart Categorizer undo failed" }
                UndoResult.Error(e)
            }
        }
    }

    sealed interface ApplyResult {
        data object NothingToApply : ApplyResult
        data class Applied(val updatedTitles: Int, val createdCategories: Int) : ApplyResult
        data class Error(val error: Throwable) : ApplyResult
    }

    sealed interface UndoResult {
        data object NothingToUndo : UndoResult
        data class Undone(val restoredTitles: Int) : UndoResult
        data class Error(val error: Throwable) : UndoResult
    }
}
