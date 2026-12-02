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
}
