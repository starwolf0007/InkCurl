package eu.kanade.tachiyomi.data.backup.restore

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class PreferenceRestorerTest {
    @Test
    fun `source restore opens only canonical source stores`() = runTest {
        val context = mockk<Context>()
        val store = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { context.getSharedPreferences("source_-42", Context.MODE_PRIVATE) } returns store
        every { store.all } returns emptyMap<String, Any>()
        every { store.edit() } returns editor
        val restorer = PreferenceRestorer(context, mockk(), mockk())

        restorer.restoreSource(
            listOf(
                BackupSourcePreferences("tracking_queue", emptyList()),
                BackupSourcePreferences("app_preferences", emptyList()),
                BackupSourcePreferences("source_042", emptyList()),
                BackupSourcePreferences(
                    "source_-42",
                    listOf(BackupPreference("language", StringPreferenceValue("en"))),
                ),
            ),
        )

        verify(exactly = 1) { context.getSharedPreferences("source_-42", Context.MODE_PRIVATE) }
        confirmVerified(context)
        verify(exactly = 1) {
            editor.putString("language", "en")
            editor.apply()
        }
    }
}
