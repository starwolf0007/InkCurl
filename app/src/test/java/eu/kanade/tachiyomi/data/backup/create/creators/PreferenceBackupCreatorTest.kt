package eu.kanade.tachiyomi.data.backup.create.creators

import android.content.SharedPreferences
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.sourcePreferences
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.source.service.SourceManager

class PreferenceBackupCreatorTest {
    private val preferenceStore = mockk<PreferenceStore>()
    private val sourceManager = mockk<SourceManager>()
    private val creator = PreferenceBackupCreator(sourceManager, preferenceStore)

    @Test
    fun `app backup requires opt in for Gemini and prefixed credentials`() {
        val trackerToken = Preference.privateKey("track_token_1")
        every { preferenceStore.getAll() } returns mapOf(
            "pref_gemini_api_key" to "test-gemini-key",
            trackerToken to "test-token",
            "pref_gemini_model" to "auto",
            Preference.appStateKey("test") to true,
        )

        creator.createApp(false).map { it.key }.toSet() shouldBe setOf("pref_gemini_model")
        creator.createApp(true).map { it.key }.toSet() shouldBe
            setOf("pref_gemini_model", "pref_gemini_api_key", trackerToken)
    }

    @Test
    fun `source backup requires opt in for APIKEY and drops empty source entries`() = runTest {
        val kavita = mockk<ConfigurableSource> { every { id } returns 1L }
        val credentialOnly = mockk<ConfigurableSource> { every { id } returns 2L }
        val kavitaPrefs = mockk<SharedPreferences> {
            every { all } returns mapOf("APIKEY" to "test-kavita-key", "APIURL" to "https://example.test")
        }
        val credentialOnlyPrefs = mockk<SharedPreferences> {
            every { all } returns mapOf("APIKEY" to "test-kavita-key")
        }
        coEvery { sourceManager.getAll() } returns listOf(kavita, credentialOnly)

        mockkStatic(ConfigurableSource::sourcePreferences) {
            every { kavita.sourcePreferences() } returns kavitaPrefs
            every { credentialOnly.sourcePreferences() } returns credentialOnlyPrefs

            creator.createSource(false).map { it.sourceKey to it.prefs.map { pref -> pref.key } } shouldBe
                listOf("source_1" to listOf("APIURL"))
            creator.createSource(true).associate { it.sourceKey to it.prefs.map { pref -> pref.key }.toSet() } shouldBe
                mapOf("source_1" to setOf("APIURL", "APIKEY"), "source_2" to setOf("APIKEY"))
        }
    }
}
