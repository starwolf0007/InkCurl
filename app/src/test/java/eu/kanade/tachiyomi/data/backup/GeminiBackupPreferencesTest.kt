package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.ai.AiPreferences

class GeminiBackupPreferencesTest {

    @Test
    fun `app backup omits the Gemini key before and after migration regardless of private settings`() {
        val privateKey = Preference.privateKey("other_setting")
        val store = InMemoryPreferenceStore(
            mapOf(LEGACY_KEY to "test-key", "pref_ai_enabled" to true, privateKey to "private-setting"),
        )
        val creator = PreferenceBackupCreator(mockk(), store)

        fun assertBackupKeys() {
            assertEquals(setOf("pref_ai_enabled"), creator.createApp(false).map { it.key }.toSet())
            assertEquals(setOf("pref_ai_enabled", privateKey), creator.createApp(true).map { it.key }.toSet())
        }

        assertBackupKeys()
        val preferences = AiPreferences(store)
        assertEquals("test-key", preferences.geminiApiKey.get())
        assertFalse(store.getAll().containsKey(LEGACY_KEY))
        assertBackupKeys()
    }

    @Test
    fun `migration keeps the current Gemini key and removes any stale legacy copy`() {
        val store = InMemoryPreferenceStore()
        AiPreferences(store).geminiApiKey.set("current-key")
        store.getString(LEGACY_KEY).set("stale-key")

        assertEquals("current-key", AiPreferences(store).geminiApiKey.get())
        assertFalse(store.getAll().containsKey(LEGACY_KEY))
    }

    private companion object {
        const val LEGACY_KEY = "pref_gemini_api_key"
    }
}
