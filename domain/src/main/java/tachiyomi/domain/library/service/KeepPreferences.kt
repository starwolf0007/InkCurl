package tachiyomi.domain.library.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * What "Keep" means for a title (the Keep model that replaces the bare favourite heart):
 * keep it in the library only, keep + download the next chapters, or keep + download
 * everything unread.
 */
enum class KeepBehavior {
    JUST_KEEP,
    DOWNLOAD_NEXT,
    DOWNLOAD_ALL,
}

/**
 * The remembered Keep choice. There is exactly one default, chosen in the one-time Keep
 * sheet, plus optional per-title overrides. This is NOT a download switch: the actual
 * auto-download of new chapters keeps living in
 * [tachiyomi.domain.download.service.DownloadPreferences.downloadNewChapters]; the sheet
 * writes to that existing preference and this class only remembers the user's words-level
 * choice so the UI can state it and per-title overrides can be honoured.
 */
@Inject
@SingleIn(AppScope::class)
class KeepPreferences(
    private val preferenceStore: PreferenceStore,
) {

    private val defaultBehaviorPref: Preference<String> = preferenceStore.getString(
        "keep_default_behavior",
        "",
    )

    private val overridesPref: Preference<Set<String>> = preferenceStore.getStringSet(
        "keep_behavior_overrides",
        emptySet(),
    )

    /** The remembered default from the Keep sheet, or null if the user hasn't chosen yet. */
    fun defaultBehavior(): KeepBehavior? = defaultBehaviorPref.get().toKeepBehaviorOrNull()

    fun setDefaultBehavior(behavior: KeepBehavior) {
        defaultBehaviorPref.set(behavior.name)
    }

    /** A per-title override, or null if this title follows the default. */
    fun overrideFor(mangaId: Long): KeepBehavior? {
        val prefix = "$mangaId:"
        return overridesPref.get()
            .firstOrNull { it.startsWith(prefix) }
            ?.substringAfter(':')
            ?.toKeepBehaviorOrNull()
    }

    fun setOverride(mangaId: Long, behavior: KeepBehavior) {
        val prefix = "$mangaId:"
        overridesPref.set(
            overridesPref.get().filterNot { it.startsWith(prefix) }.toSet() + "$mangaId:${behavior.name}",
        )
    }

    fun clearOverride(mangaId: Long) {
        val prefix = "$mangaId:"
        overridesPref.set(overridesPref.get().filterNot { it.startsWith(prefix) }.toSet())
    }

    /** The behaviour that applies to a title: its override if any, else the default. */
    fun behaviorFor(mangaId: Long): KeepBehavior? = overrideFor(mangaId) ?: defaultBehavior()

    private fun String.toKeepBehaviorOrNull(): KeepBehavior? =
        runCatching { KeepBehavior.valueOf(this) }.getOrNull()
}
