package tachiyomi.domain.family

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.security.MessageDigest

/**
 * Family Mode state: the on/off gate, the parent's approved sources, local
 * titles, and network titles, the gated profile IDs, the parent's keyword
 * blocks, and the parent PIN hash.
 *
 * Every key carries the `__APP_STATE_` prefix (see [Preference.isAppState]),
 * which keeps the whole state OUT of backups: a backup created anywhere can
 * never carry Family Mode settings, and [isFamilyKey] lets the preference
 * restorer skip these keys destination-wins if one ever shows up in a file
 * anyway. Restoring an unrestricted backup therefore cannot loosen the gate
 * on a Family-Mode device (Lemmy's shared acceptance fixture, Dec 9, 2026).
 *
 * The parent PIN hash is device-local by construction: it is never backed
 * up, never synced, and never leaves this store.
 */
@Inject
@SingleIn(AppScope::class)
class FamilyModePreferences(
    private val preferenceStore: PreferenceStore,
) {

    /** Anyone may turn Family Mode ON; turning it off is parent-gated in the UI. */
    val enabled: Preference<Boolean> = preferenceStore.getBoolean(key("enabled"), false)

    /** Stable source IDs the parent approved for Family Mode. Empty on a fresh install. */
    val approvedSourceIds: Preference<Set<Long>> = preferenceStore.getObjectSetFromStringSet(
        key("approved_source_ids"),
        emptySet(),
        { it.toString() },
        { it.toLongOrNull() },
    )

    /** Local/CBZ title IDs the parent approved individually. Local titles are hidden until approved. */
    val approvedLocalTitleIds: Preference<Set<Long>> = preferenceStore.getObjectSetFromStringSet(
        key("approved_local_title_ids"),
        emptySet(),
        { it.toString() },
        { it.toLongOrNull() },
    )

    /**
     * Title IDs (including network titles) the parent approved individually.
     * Supplements [approvedSourceIds] — an approved title is visible even when
     * its source is not in the allowlist.
     */
    val approvedTitleIds: Preference<Set<Long>> = preferenceStore.getObjectSetFromStringSet(
        key("approved_title_ids"),
        emptySet(),
        { it.toString() },
        { it.toLongOrNull() },
    )

    /**
     * Reader profile IDs to which Family Mode applies when [enabled] is true.
     *
     * When non-empty, only profiles in this set are gated; other profiles
     * (e.g. a parent's profile) remain ungated. When empty while [enabled] is
     * true, the gate applies fail-closed to all profiles (preserving existing
     * single-profile and upgraded installs).
     */
    val gatedProfileIds: Preference<Set<String>> = preferenceStore.getStringSet(
        key("gated_profile_ids"),
        emptySet(),
    )

    /** Parent-entered keyword blocks; matched against title, author and artist. Always win. */
    val blockedKeywords: Preference<Set<String>> = preferenceStore.getStringSet(key("blocked_keywords"), emptySet())

    /** Salted SHA-256 of the parent PIN, or empty when no PIN is set. Device-local only. */
    val parentPinHash: Preference<String> = preferenceStore.getString(key("parent_pin_hash"), "")

    fun isEffectiveForProfile(profileId: String): Boolean =
        isEffectiveForProfile(enabled.get(), gatedProfileIds.get(), profileId)

    /** A configured parent PIN always wins over a previously authenticated device credential. */
    fun mayLeaveProfile(
        profileId: String,
        parentPin: String?,
        deviceAuthenticated: Boolean = false,
    ): Boolean {
        if (!isEffectiveForProfile(profileId)) return true
        return if (hasParentPin()) {
            parentPin != null && verifyParentPin(parentPin)
        } else {
            deviceAuthenticated
        }
    }

    fun hasParentPin(): Boolean = parentPinHash.get().isNotEmpty()

    fun setParentPin(pin: String) {
        parentPinHash.set(hashPin(pin))
    }

    fun clearParentPin() {
        parentPinHash.delete()
    }

    fun verifyParentPin(pin: String): Boolean {
        val stored = parentPinHash.get()
        return stored.isNotEmpty() && stored == hashPin(pin)
    }

    companion object {
        /** Sentinel for missing or unreadable profile identity, never a real profile ID. */
        const val UNRESOLVED_PROFILE_ID = "__unresolved_profile__"

        fun isEffectiveForProfile(enabled: Boolean, gatedProfileIds: Set<String>, profileId: String): Boolean =
            enabled && (profileId == UNRESOLVED_PROFILE_ID || gatedProfileIds.isEmpty() || profileId in gatedProfileIds)

        /** All Family Mode keys share this prefix; it starts with the app-state prefix on purpose. */
        const val KEY_PREFIX = "__APP_STATE_family_"

        fun isFamilyKey(key: String): Boolean = key.startsWith(KEY_PREFIX)

        fun hashPin(pin: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("inkcurl-family-mode:$pin".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun key(name: String): String = "$KEY_PREFIX$name"
    }
}
