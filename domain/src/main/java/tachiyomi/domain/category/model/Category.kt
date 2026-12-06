package tachiyomi.domain.category.model

import java.io.Serializable

data class Category(
    val id: Long,
    val name: String,
    val order: Long,
    val flags: Long,
) : Serializable {

    val isSystemCategory: Boolean = id == UNCATEGORIZED_ID

    /**
     * A hidden category's books vanish from the library (only those in no visible
     * category at all stay out — a book in both a hidden and a visible category still
     * shows). This is a tidiness tool, not a lock: the books remain in History,
     * Updates and everywhere else, and the library's eye button brings them back for
     * the session. The bit lives in [flags] beside the sort mode, in a bit the sort
     * masks never touch.
     */
    val isHidden: Boolean
        get() = flags and HIDDEN_FLAG != 0L

    fun withHidden(hidden: Boolean): Category = copy(
        flags = if (hidden) flags or HIDDEN_FLAG else flags and HIDDEN_FLAG.inv(),
    )

    /**
     * A pinned category is user-locked against Smart Categorizer automation:
     * rules never re-sort, refill, add to, or remove titles from a pinned category.
     * Lives in bit 8 of [flags], outside the sort masks (bits 2–6) and [HIDDEN_FLAG] (bit 7).
     */
    val isPinned: Boolean
        get() = flags and PINNED_FLAG != 0L

    fun withPinned(pinned: Boolean): Category = copy(
        flags = if (pinned) flags or PINNED_FLAG else flags and PINNED_FLAG.inv(),
    )

    companion object {
        const val UNCATEGORIZED_ID = 0L

        /** Bit 7 of [flags]; sort type/direction masks cover bits 2–6 only. */
        const val HIDDEN_FLAG = 0b10000000L

        /** Bit 8 of [flags]; locks custom/hand-ordered categories from Smart Categorizer rules. */
        const val PINNED_FLAG = 0b100000000L
    }
}
