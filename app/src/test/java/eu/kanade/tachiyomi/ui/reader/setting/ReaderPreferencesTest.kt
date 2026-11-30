package eu.kanade.tachiyomi.ui.reader.setting

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Regression test for the Trim migration: [ReaderPreferences]' init block runs before
 * its `cropBorders` property is initialised, so a migration that wrote through that
 * property NPE'd during construction - a crash on launch for exactly the upgrading
 * users carrying a stored Boolean `crop_borders`. Construction over a store pre-seeded
 * with a Boolean must not crash, and the value must land as the migrated enum.
 */
class ReaderPreferencesTest {

    @Test
    fun storedTrueCropBordersMigratesToSafe() {
        val store = InMemoryPreferenceStore(mapOf("crop_borders" to true))

        val preferences = ReaderPreferences(store)

        assertEquals(ReaderPreferences.TrimMode.SAFE, preferences.cropBorders.get())
        assertEquals("SAFE", store.values["crop_borders"])
    }

    @Test
    fun storedFalseCropBordersMigratesToOff() {
        val store = InMemoryPreferenceStore(mapOf("crop_borders" to false))

        val preferences = ReaderPreferences(store)

        assertEquals(ReaderPreferences.TrimMode.OFF, preferences.cropBorders.get())
        assertEquals("OFF", store.values["crop_borders"])
    }

    @Test
    fun absentCropBordersDefaultsToSafe() {
        val preferences = ReaderPreferences(InMemoryPreferenceStore())

        assertEquals(ReaderPreferences.TrimMode.SAFE, preferences.cropBorders.get())
    }

    /**
     * A [PreferenceStore] over a plain map, mimicking the Android store's shapes:
     * enums are held as their name String, and reading one against a stored Boolean
     * throws, as the real store's String read would.
     */
    private class InMemoryPreferenceStore(
        initial: Map<String, Any?> = emptyMap(),
    ) : PreferenceStore {
        val values: MutableMap<String, Any?> = initial.toMutableMap()

        private inner class Mem<T>(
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
            Mem(key, defaultValue, { it as? String ?: defaultValue }, { it })

        override fun getLong(key: String, defaultValue: Long): Preference<Long> =
            Mem(key, defaultValue, { it as? Long ?: defaultValue }, { it })

        override fun getInt(key: String, defaultValue: Int): Preference<Int> =
            Mem(key, defaultValue, { it as? Int ?: defaultValue }, { it })

        override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
            Mem(key, defaultValue, { it as? Float ?: defaultValue }, { it })

        override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
            Mem(key, defaultValue, { it as? Boolean ?: defaultValue }, { it })

        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
            Mem(key, defaultValue, { raw -> (raw as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue }, { it })

        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> = Mem(
            key,
            defaultValue,
            { raw ->
                when (raw) {
                    null -> defaultValue
                    is String -> deserializer(raw)
                    else -> throw ClassCastException("stored ${raw::class} is not a String")
                }
            },
            { serializer(it) },
        )

        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> = Mem(
            key,
            defaultValue,
            { raw -> (raw as? Int)?.let(deserializer) ?: defaultValue },
            { serializer(it) },
        )

        override fun <T> getObjectSetFromStringSet(
            key: String,
            defaultValue: Set<T>,
            serializer: (T) -> String,
            deserializer: (String) -> T?,
        ): Preference<Set<T>> = Mem(
            key,
            defaultValue,
            { raw ->
                (raw as? Set<*>)?.filterIsInstance<String>()?.mapNotNull(deserializer)?.toSet()
                    ?: defaultValue
            },
            { value -> value.map(serializer).toSet() },
        )

        override fun getAll(): Map<String, *> = values.toMap()
    }
}
