package eu.kanade.tachiyomi.data.backup.restore

import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

class PreferenceRestorerTest {

    @Test
    fun `app restore preserves local lock policy and timing while restoring ordinary settings`() {
        mockkObject(LibraryUpdateJob.Companion, BackupCreateJob.Companion) {
            every { LibraryUpdateJob.setupTask(any(), any()) } returns Unit
            every { BackupCreateJob.setupTask(any(), any()) } returns Unit
            val store = mockk<PreferenceStore>(relaxed = true)
            val notificationPreference = mockk<Preference<Boolean>>(relaxed = true)
            every { store.getAll() } returns mapOf(
                "use_biometric_lock" to false,
                "lock_app_after" to 5,
                "__APP_STATE_last_app_closed" to 100L,
                "hide_notification_content" to false,
            )
            every { store.getBoolean("hide_notification_content", any()) } returns notificationPreference

            runTest {
                PreferenceRestorer(mockk(), mockk(), store).restoreApp(
                    listOf(
                        BackupPreference("use_biometric_lock", BooleanPreferenceValue(true)),
                        BackupPreference("lock_app_after", IntPreferenceValue(2)),
                        BackupPreference("__APP_STATE_last_app_closed", LongPreferenceValue(200L)),
                        BackupPreference("hide_notification_content", BooleanPreferenceValue(true)),
                    ),
                    backupCategories = null,
                )
            }

            verify(exactly = 0) { store.getBoolean("use_biometric_lock", any()) }
            verify(exactly = 0) { store.getInt("lock_app_after", any()) }
            verify(exactly = 0) { store.getLong("__APP_STATE_last_app_closed", any()) }
            verify(exactly = 1) { notificationPreference.set(true) }
        }
    }
}
