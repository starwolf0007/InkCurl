package eu.kanade.tachiyomi.data.backup.restore.restorers

import android.content.Context
import android.content.SharedPreferences
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class PreferenceRestorerTest {
    @Test
    fun `source restore skips noncanonical stores and still writes valid source settings`() = runTest {
        val context = mockk<Context>()
        val sharedPreferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        val validStore = "source_${Long.MIN_VALUE}"
        every { context.getSharedPreferences(validStore, Context.MODE_PRIVATE) } returns sharedPreferences
        every { sharedPreferences.all } returns emptyMap<String, Any>()
        every { sharedPreferences.edit() } returns editor

        val otherStores = listOf(
            "app.foldchiyomi_preferences",
            "active_downloads",
            "tracking_queue",
            "source_",
            "source_01",
            "source_9223372036854775808",
            "source_1/other",
            "1",
        )
        val restorer = PreferenceRestorer(context, mockk(), mockk())
        restorer.restoreSource(
            otherStores.map { BackupSourcePreferences(it, emptyList()) } +
                BackupSourcePreferences(
                    validStore,
                    listOf(BackupPreference("source_setting", BooleanPreferenceValue(true))),
                ),
        )

        verify(exactly = 1) { context.getSharedPreferences(validStore, Context.MODE_PRIVATE) }
        verify(exactly = 1) { context.getSharedPreferences(any(), any()) }
        verify(exactly = 1) { editor.putBoolean("source_setting", true) }
        verify(exactly = 1) { editor.apply() }
    }
}
