package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.repository.CategoryRepository

@Inject
class SetCategoryPinned(
    private val categoryRepository: CategoryRepository,
) {

    suspend fun await(category: Category, pinned: Boolean) {
        if (category.isSystemCategory || category.isPinned == pinned) return
        categoryRepository.updateFlags(
            categoryId = category.id,
            flags = category.withPinned(pinned).flags,
        )
    }
}
