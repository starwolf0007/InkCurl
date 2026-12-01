package tachiyomi.domain.library.model

import io.kotest.matchers.shouldBe
import tachiyomi.domain.category.model.Category
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class LibraryFlagsTest {

    @Test
    fun `Check the amount of flags`() {
        LibraryDisplayMode.values.size shouldBe 4
        LibrarySort.types.size shouldBe 12
        LibrarySort.directions.size shouldBe 2
    }

    @Test
    fun `Test Flag plus operator (LibrarySort)`() {
        val current = LibrarySort(LibrarySort.Type.LastRead, LibrarySort.Direction.Ascending)
        val new = LibrarySort(LibrarySort.Type.DateAdded, LibrarySort.Direction.Ascending)
        val flag = current + new

        flag shouldBe 0b01011100
    }

    @Test
    fun `Test Flag plus operator`() {
        val sort = LibrarySort(LibrarySort.Type.DateAdded, LibrarySort.Direction.Ascending)

        sort.flag shouldBe 0b01011100
    }

    @Test
    fun `Test Flag plus operator with old flag as base`() {
        val currentSort = LibrarySort(
            LibrarySort.Type.UnreadCount,
            LibrarySort.Direction.Descending,
        )
        currentSort.flag shouldBe 0b00001100

        val sort = LibrarySort(LibrarySort.Type.DateAdded, LibrarySort.Direction.Ascending)
        val flag = currentSort.flag + sort

        flag shouldBe 0b01011100
        flag shouldNotBe currentSort.flag
    }

    @Test
    fun `Test default flags`() {
        val sort = LibrarySort.default
        val flag = sort.type + sort.direction

        flag shouldBe 0b01000000
    }
}

class CategoryHiddenFlagTest {

    @Test
    fun `Hidden bit sits outside every sort mask`() {
        val sortMask = LibrarySort.Type.Alphabetical.mask or LibrarySort.Direction.Ascending.mask
        (Category.HIDDEN_FLAG and sortMask) shouldBe 0L
    }

    @Test
    fun `Applying a sort to a hidden category keeps it hidden`() {
        val hidden = Category(id = 1, name = "Secret", order = 0, flags = Category.HIDDEN_FLAG)
        val resorted = hidden.flags + LibrarySort.Type.Author + LibrarySort.Direction.Descending
        Category(id = 1, name = "Secret", order = 0, flags = resorted).isHidden shouldBe true
        LibrarySort.valueOf(resorted).type shouldBe LibrarySort.Type.Author
    }

    @Test
    fun `WithHidden toggles only the hidden bit`() {
        val sorted = LibrarySort(LibrarySort.Type.LastRead, LibrarySort.Direction.Ascending).flag
        val category = Category(id = 1, name = "C", order = 0, flags = sorted)
        val hidden = category.withHidden(true)
        hidden.isHidden shouldBe true
        hidden.sort shouldBe category.sort
        hidden.withHidden(false).flags shouldBe sorted
    }

    @Test
    fun `Author and Artist sort types round trip through serialize`() {
        LibrarySort.deserialize(
            LibrarySort(LibrarySort.Type.Author, LibrarySort.Direction.Ascending).serialize(),
        ).type shouldBe LibrarySort.Type.Author
        LibrarySort.deserialize(
            LibrarySort(LibrarySort.Type.Artist, LibrarySort.Direction.Descending).serialize(),
        ).type shouldBe LibrarySort.Type.Artist
    }
}
