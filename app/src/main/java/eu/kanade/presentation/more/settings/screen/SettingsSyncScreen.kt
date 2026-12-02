package eu.kanade.presentation.more.settings.screen

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.hippo.unifile.UniFile
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.tachiyomi.data.sync.SyncPreferences
import eu.kanade.tachiyomi.util.system.toast
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

object SettingsSyncScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = MR.strings.pref_category_sync

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val syncPreferences = remember { context.appGraph.syncPreferences }
        return listOf(getSyncGroup(syncPreferences))
    }

    @Composable
    private fun getSyncGroup(syncPreferences: SyncPreferences): Preference.PreferenceGroup {
        val context = LocalContext.current

        // Same folder-picker pattern as the storage location in SettingsDataScreen:
        // OpenDocumentTree + a persistable read/write grant on the picked folder.
        val pickSyncFolder = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                try {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                } catch (e: SecurityException) {
                    logcat(LogPriority.ERROR, e)
                    context.toast(MR.strings.file_picker_uri_permission_unsupported)
                }

                UniFile.fromUri(context, uri)?.let {
                    syncPreferences.syncFolderUri.set(it.uri.toString())
                }
            }
        }

        val folderUri by syncPreferences.syncFolderUri.collectAsState()
        val folderSubtitle = if (folderUri.isBlank()) {
            stringResource(MR.strings.no_location_set)
        } else {
            remember(folderUri) {
                UniFile.fromUri(context, folderUri.toUri())?.displayablePath
            } ?: stringResource(MR.strings.invalid_location, folderUri)
        }

        return Preference.PreferenceGroup(
            title = stringResource(MR.strings.pref_category_sync),
            preferenceItems = listOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(MR.strings.pref_sync_choose_folder),
                    subtitle = folderSubtitle,
                    onClick = {
                        try {
                            pickSyncFolder.launch(null)
                        } catch (e: ActivityNotFoundException) {
                            context.toast(MR.strings.file_picker_error)
                        }
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    stringResource(MR.strings.pref_sync_info),
                ),
            ),
        )
    }
}
