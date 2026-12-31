package eu.kanade.tachiyomi.data.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Sync preferences — per-profile SAF Google Drive folder separation.
 *
 * The default profile (`"default"`) maps to the original legacy keys so
 * existing installs keep their configured folder untouched. Non-default
 * profiles (e.g. a child's profile) each receive their own isolated Drive
 * folder URI, resolved file URI, and sync status keys. Sync remains
 * database-only (comics never leave the device).
 */
@Inject
@SingleIn(AppScope::class)
class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    /** SAF tree URI of the folder holding the sync file for the default profile. Blank means sync is off. */
    val syncFolderUri: Preference<String> = preferenceStore.getString(KEY_FOLDER_URI)

    /**
     * Document URI of the sync file inside [syncFolderUri], once resolved.
     * Cleared whenever the user picks a new folder or turns sync off.
     */
    val syncFileUri: Preference<String> = preferenceStore.getString(KEY_FILE_URI)

    /** [SyncManager.Outcome] name from the most recent pass for the default profile, or blank if none yet. */
    val lastSyncOutcome: Preference<String> = preferenceStore.getString(KEY_LAST_OUTCOME)

    /** Epoch millis when [lastSyncOutcome] was recorded, or 0 if none yet. */
    val lastSyncAt: Preference<Long> = preferenceStore.getLong(KEY_LAST_SYNC_AT)

    fun syncFolderUriFor(profileId: String): Preference<String> =
        if (isDefaultProfile(profileId)) {
            syncFolderUri
        } else {
            preferenceStore.getString(profileKey(KEY_FOLDER_URI, profileId))
        }

    fun syncFileUriFor(profileId: String): Preference<String> =
        if (isDefaultProfile(profileId)) {
            syncFileUri
        } else {
            preferenceStore.getString(profileKey(KEY_FILE_URI, profileId))
        }

    fun lastSyncOutcomeFor(profileId: String): Preference<String> =
        if (isDefaultProfile(profileId)) {
            lastSyncOutcome
        } else {
            preferenceStore.getString(profileKey(KEY_LAST_OUTCOME, profileId))
        }

    fun lastSyncAtFor(profileId: String): Preference<Long> =
        if (isDefaultProfile(profileId)) {
            lastSyncAt
        } else {
            preferenceStore.getLong(profileKey(KEY_LAST_SYNC_AT, profileId))
        }

    companion object {
        private const val KEY_FOLDER_URI = "sync_folder_uri"
        private const val KEY_FILE_URI = "sync_file_uri"
        private const val KEY_LAST_OUTCOME = "sync_last_outcome"
        private const val KEY_LAST_SYNC_AT = "sync_last_sync_at"

        internal fun isDefaultProfile(profileId: String): Boolean =
            profileId.isBlank() || profileId == ReaderProfile.DEFAULT_PROFILE_ID

        internal fun sanitizeProfileId(profileId: String): String =
            profileId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_")

        private fun profileKey(base: String, profileId: String): String =
            "${base}_${sanitizeProfileId(profileId)}"
    }
}
