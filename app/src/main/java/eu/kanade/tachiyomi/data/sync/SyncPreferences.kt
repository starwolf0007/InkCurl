package eu.kanade.tachiyomi.data.sync

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

@Inject
@SingleIn(AppScope::class)
class SyncPreferences(
    preferenceStore: PreferenceStore,
) {

    /** Tree URI of the user-picked sync folder (e.g. a Drive folder via SAF). Blank = not set up. */
    val syncFolderUri: Preference<String> = preferenceStore.getString("sync_folder_uri")

    /**
     * Document URI of the sync file inside [syncFolderUri], once resolved.
     * Remembered so reads/writes don't depend on provider child listings,
     * which can lag behind a create. Cleared whenever the folder changes.
     */
    val syncFileUri: Preference<String> = preferenceStore.getString("sync_file_uri")

    /** Name of the last finished sync outcome (`SyncManager.Outcome`), for the Settings status line. */
    val lastSyncOutcome: Preference<String> = preferenceStore.getString("sync_last_outcome")

    /** Wall-clock millis of the last finished sync pass. 0 = never. */
    val lastSyncAt: Preference<Long> = preferenceStore.getLong("sync_last_sync_at")
}
