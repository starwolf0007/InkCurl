package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.core.common.storage.FolderProvider
import tachiyomi.domain.storage.service.StoragePreferences

class PreferenceRestorerTest {
    @Test
    fun `restoring app settings preserves the selected storage directory`() {
        val context = mockk<Context>()
        val store = InMemoryPreferenceStore()
        val folderProvider = mockk<FolderProvider>()
        every { folderProvider.path() } returns "default-directory"
        val storageDirectory = StoragePreferences(folderProvider, store).baseStorageDirectory
        storageDirectory.set("selected-directory")
        val ordinarySetting = store.getString("test_setting")

        mockkObject(LibraryUpdateJob.Companion, BackupCreateJob.Companion) {
            every { LibraryUpdateJob.setupTask(context) } returns Unit
            every { BackupCreateJob.setupTask(context) } returns Unit
            runTest {
                PreferenceRestorer(context, mockk(), store).restoreApp(
                    listOf(
                        BackupPreference(storageDirectory.key(), StringPreferenceValue("imported-directory")),
                        BackupPreference(ordinarySetting.key(), StringPreferenceValue("imported-setting")),
                    ),
                    backupCategories = null,
                )
            }
        }

        storageDirectory.get() shouldBe "selected-directory"
        ordinarySetting.get() shouldBe "imported-setting"
    }
}
