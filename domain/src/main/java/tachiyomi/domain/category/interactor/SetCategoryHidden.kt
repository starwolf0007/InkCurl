package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.repository.CategoryRepository

@Inject
class SetCategoryHidden(
    private val categoryRepository: CategoryRepository,
) {

    suspend fun await(category: Category, hidden: Boolean) {
        if (category.isSystemCategory || category.isHidden == hidden) return
        categoryRepository.updateFlags(
            categoryId = category.id,
            flags = category.withHidden(hidden).flags,
        )
    }
}
