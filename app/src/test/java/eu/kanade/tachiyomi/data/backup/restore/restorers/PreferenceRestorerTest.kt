package eu.kanade.tachiyomi.data.backup.restore.restorers

import android.content.Context
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.family.FamilyModePreferences

/**
 * CWE-863: a crafted backup must not replace destination-owned app-state
 * preferences. Extension trust is stored as `__APP_STATE_trusted_extensions`
 * and TrustExtension treats membership as authorization to load an
 * extension, so restore has to leave that set destination-wins.
 */
class PreferenceRestorerTest {

    private val trustedKey = Preference.appStateKey("trusted_extensions")
    private val familyEnabledKey = FamilyModePreferences.KEY_PREFIX + "enabled"
    private val storageDirKey = Preference.appStateKey("storage_dir")
    private val ordinaryStringKey = "pref_theme_mode"
    private val ordinarySetKey = "extension_repos"

    @BeforeEach
    fun stubRestoreJobs() {
        mockkObject(LibraryUpdateJob.Companion)
        mockkObject(BackupCreateJob.Companion)
        every { LibraryUpdateJob.setupTask(any()) } just Runs
        every { BackupCreateJob.setupTask(any()) } just Runs
    }

    @AfterEach
    fun clearRestoreJobs() {
        unmockkObject(LibraryUpdateJob.Companion)
        unmockkObject(BackupCreateJob.Companion)
    }

    @Test
    fun `restore does not import trusted extension approvals from a backup`() = runTest {
        val destinationApprovals = setOf("eu.kanade.tachiyomi.extension.en.example:1:abc")
        val store = MapPreferenceStore(
            mapOf(trustedKey to destinationApprovals),
        )

        restorer(store).restoreApp(
            listOf(
                BackupPreference(
                    trustedKey,
                    StringSetPreferenceValue(
                        setOf("org.attacker.extension:9:deadbeef"),
                    ),
                ),
            ),
            backupCategories = null,
        )

        assertEquals(destinationApprovals, store.values[trustedKey])
    }

    @Test
    fun `restore leaves other destination app-state keys unchanged`() = runTest {
        val store = MapPreferenceStore(
            mapOf(
                familyEnabledKey to true,
                storageDirKey to "/storage/emulated/0/InkCurl",
            ),
        )

        restorer(store).restoreApp(
            listOf(
                BackupPreference(familyEnabledKey, BooleanPreferenceValue(false)),
                BackupPreference(storageDirKey, StringPreferenceValue("/sdcard/redirected")),
            ),
            backupCategories = null,
        )

        assertEquals(true, store.values[familyEnabledKey])
        assertEquals("/storage/emulated/0/InkCurl", store.values[storageDirKey])
    }

    @Test
    fun `restore still writes ordinary user preferences`() = runTest {
        val store = MapPreferenceStore(
            mapOf(
                ordinaryStringKey to "light",
                ordinarySetKey to setOf("https://example.invalid/index.json"),
            ),
        )

        restorer(store).restoreApp(
            listOf(
                BackupPreference(ordinaryStringKey, StringPreferenceValue("dark")),
                BackupPreference(
                    ordinarySetKey,
                    StringSetPreferenceValue(setOf("https://example.invalid/updated.json")),
                ),
            ),
            backupCategories = null,
        )

        assertEquals("dark", store.values[ordinaryStringKey])
        assertEquals(setOf("https://example.invalid/updated.json"), store.values[ordinarySetKey])
    }

    private fun restorer(store: PreferenceStore) = PreferenceRestorer(
        context = mockk<Context>(relaxed = true),
        getCategories = mockk<GetCategories>(relaxed = true),
        preferenceStore = store,
    )

    private class MapPreferenceStore(
        initial: Map<String, Any?> = emptyMap(),
    ) : PreferenceStore {
        val values: MutableMap<String, Any?> = initial.toMutableMap()

        private inner class Entry<T>(
            private val key: String,
            private val default: T,
            private val read: (Any?) -> T,
            private val write: (T) -> Any?,
        ) : Preference<T> {
            override fun key(): String = key
            override fun get(): T = read(values[key])
            override fun set(value: T) {
                values[key] = write(value)
            }
            override fun isSet(): Boolean = values.containsKey(key)
            override fun delete() {
                values.remove(key)
            }
            override fun defaultValue(): T = default
            override fun changes(): Flow<T> = flowOf(get())
            override fun stateIn(scope: CoroutineScope): StateFlow<T> = MutableStateFlow(get())
        }

        override fun getString(key: String, defaultValue: String): Preference<String> =
            Entry(key, defaultValue, { it as? String ?: defaultValue }, { it })
        override fun getLong(key: String, defaultValue: Long): Preference<Long> =
            Entry(key, defaultValue, { it as? Long ?: defaultValue }, { it })
        override fun getInt(key: String, defaultValue: Int): Preference<Int> =
            Entry(key, defaultValue, { it as? Int ?: defaultValue }, { it })
        override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
            Entry(key, defaultValue, { it as? Float ?: defaultValue }, { it })
        override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
            Entry(key, defaultValue, { it as? Boolean ?: defaultValue }, { it })
        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
            Entry(
                key,
                defaultValue,
                { (it as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue },
                { it },
            )
        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> = Entry(
            key,
            defaultValue,
            { (it as? String)?.let(deserializer) ?: defaultValue },
            { serializer(it) },
        )
        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> = Entry(
            key,
            defaultValue,
            { (it as? Int)?.let(deserializer) ?: defaultValue },
            { serializer(it) },
        )
        override fun <T> getObjectSetFromStringSet(
            key: String,
            defaultValue: Set<T>,
            serializer: (T) -> String,
            deserializer: (String) -> T?,
        ): Preference<Set<T>> = Entry(
            key,
            defaultValue,
            { (it as? Set<*>)?.filterIsInstance<String>()?.mapNotNull(deserializer)?.toSet() ?: defaultValue },
            { value -> value.map(serializer).toSet() },
        )
        override fun getAll(): Map<String, *> = values.toMap()
    }
}
