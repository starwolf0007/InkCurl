package eu.kanade.tachiyomi.data.profile

import tachiyomi.domain.library.model.LibraryManga

internal data class ReaderProfile(
    val displayName: String = "",
    val avatar: ReaderAvatar = ReaderAvatar.Book,
    val id: String = DEFAULT_PROFILE_ID,
    val persona: ReaderPersona = ReaderPersona.Fox,
    val customAvatarPath: String? = null,
    val personalBestStreakDays: Int = 0,
    val totalXp: Long = 0L,
    val earnedBadges: List<ReaderBadge> = emptyList(),
) {
    companion object {
        const val DEFAULT_PROFILE_ID = "default"
        const val MAX_NAME_LENGTH = 48

        fun normalizeName(name: String): String = name.replace('\n', ' ').replace('\r', ' ').trim()

        fun isNameValid(name: String): Boolean = normalizeName(name).let {
            it.codePointCount(0, it.length) <= MAX_NAME_LENGTH
        }
    }
}

internal enum class ReaderAvatar(val key: String) {
    Book("book"),
    Moon("moon"),
    Lantern("lantern"),
    Mountain("mountain"),
}

internal enum class ReaderPersona(
    val key: String,
    val displayName: String,
) {
    Ninja("ninja", "Ninja"),
    Wizard("wizard", "Wizard"),
    Fox("fox", "Nine-Tailed Fox"),
    Lantern("lantern", "Lantern"),
    ;

    companion object {
        fun fromKey(key: String?): ReaderPersona =
            entries.firstOrNull { it.key == key } ?: Fox
    }
}

/**
 * Editable, fold/unfold-safe draft for [ReaderProfileScreen].
 * Commits only on explicit [save]; [Cancel] discards cleanly.
 */
internal data class ReaderProfileDraft(
    val profileId: String,
    val displayName: String,
    val persona: ReaderPersona,
    val avatar: ReaderAvatar = ReaderAvatar.Book,
    val customAvatarPath: String? = null,
) {
    val isNameValid: Boolean get() = ReaderProfile.isNameValid(displayName)

    fun hasChangesFrom(profile: ReaderProfile): Boolean =
        ReaderProfile.normalizeName(displayName) != ReaderProfile.normalizeName(profile.displayName) ||
            persona != profile.persona ||
            avatar != profile.avatar ||
            customAvatarPath != profile.customAvatarPath

    fun applyTo(profile: ReaderProfile): ReaderProfile = profile.copy(
        displayName = ReaderProfile.normalizeName(displayName),
        persona = persona,
        avatar = avatar,
        customAvatarPath = customAvatarPath,
    )

    companion object {
        fun fromProfile(profile: ReaderProfile): ReaderProfileDraft = ReaderProfileDraft(
            profileId = profile.id,
            displayName = profile.displayName,
            persona = profile.persona,
            avatar = profile.avatar,
            customAvatarPath = profile.customAvatarPath,
        )
    }
}

internal data class ReaderProfilesSnapshot(
    val activeProfileId: String = ReaderProfile.DEFAULT_PROFILE_ID,
    val profiles: List<ReaderProfile> = listOf(ReaderProfile()),
) {
    val activeProfile: ReaderProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()
}

/** Stable identity and award date for story badges and milestones. */
internal data class ReaderBadge(val id: String, val earnedAtMillis: Long)

internal data class ReaderProfileStats(
    val libraryChaptersRead: Long? = null,
    val recordedReadMillis: Long? = null,
    val favoriteGenres: List<String> = emptyList(),
    val favoriteAuthors: List<String> = emptyList(),
    val titlesCount: Int? = null,
    val favoriteArtists: List<String> = emptyList(),
    val personalBestStreakDays: Int = 0,
)

internal fun readerProfileStats(library: List<LibraryManga>?, durationMillis: Long?): ReaderProfileStats {
    val titles = library?.distinctBy { it.id }
    return ReaderProfileStats(
        libraryChaptersRead = titles?.sumOf { it.readCount },
        recordedReadMillis = durationMillis?.takeIf { it > 0 },
        favoriteGenres = titles?.favorites { it.manga.genre.orEmpty() }.orEmpty(),
        favoriteAuthors = titles?.favorites { listOfNotNull(it.manga.author) }.orEmpty(),
    )
}

internal fun readerProfileExtendedStats(
    library: List<LibraryManga>?,
    durationMillis: Long?,
    personalBestStreakDays: Int = 0,
): ReaderProfileStats {
    val titles = library?.distinctBy { it.id }
    return ReaderProfileStats(
        libraryChaptersRead = titles?.sumOf { it.readCount },
        recordedReadMillis = durationMillis?.takeIf { it > 0 },
        favoriteGenres = titles?.favorites { it.manga.genre.orEmpty() }.orEmpty(),
        favoriteAuthors = titles?.favorites { listOfNotNull(it.manga.author) }.orEmpty(),
        titlesCount = titles?.size,
        favoriteArtists = titles?.favorites { listOfNotNull(it.manga.artist) }.orEmpty(),
        personalBestStreakDays = personalBestStreakDays.coerceAtLeast(0),
    )
}

private fun List<LibraryManga>.favorites(tags: (LibraryManga) -> List<String>): List<String> {
    val counts = mutableMapOf<String, Long>()
    val labels = mutableMapOf<String, String>()
    for (title in this) {
        if (title.readCount <= 0) continue
        val names = tags(title).map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
        for (name in names) {
            val key = name.lowercase()
            counts[key] = counts.getOrDefault(key, 0L) + title.readCount
            val previous = labels[key]
            if (previous == null || name < previous) labels[key] = name
        }
    }
    return counts.keys.sortedWith(compareByDescending<String> { counts[it] }.thenBy { it })
        .take(3)
        .map(labels::getValue)
}
