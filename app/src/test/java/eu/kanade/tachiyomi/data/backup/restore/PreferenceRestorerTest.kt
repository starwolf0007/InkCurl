package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.test.runTest
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Test

class PreferenceRestorerTest {

    @Test
    fun `app settings restore preserves the device content warnings and restores ordinary settings`() = runTest {
        val store = InMemoryPreferenceStore()
        val sourcePreferences = SourcePreferences(store)
        sourcePreferences.enabledContentWarnings.set(setOf(ContentWarning.SAFE))
        sourcePreferences.applyContentWarningsToInstalled.set(true)
        val context = mockk<Context>()
        val restorer = PreferenceRestorer(context, mockk(), store)

        mockkObject(LibraryUpdateJob.Companion, BackupCreateJob.Companion) {
            justRun { LibraryUpdateJob.setupTask(context, null) }
            justRun { BackupCreateJob.setupTask(context, null) }
            restorer.restoreApp(
                listOf(
                    BackupPreference(
                        "enabled_content_warnings",
                        StringSetPreferenceValue(setOf("SAFE", "MIXED", "NSFW")),
                    ),
                    BackupPreference("apply_content_warnings_to_installed", BooleanPreferenceValue(false)),
                    BackupPreference("browse_hide_in_library_items", BooleanPreferenceValue(true)),
                ),
                backupCategories = null,
            )
        }

        sourcePreferences.enabledContentWarnings.get() shouldBe setOf(ContentWarning.SAFE)
        sourcePreferences.applyContentWarningsToInstalled.get() shouldBe true
        sourcePreferences.hideInLibraryItems.get() shouldBe true
    }
}
