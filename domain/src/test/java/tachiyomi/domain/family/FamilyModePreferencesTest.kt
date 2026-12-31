package tachiyomi.domain.family

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getAndSet

class FamilyModePreferencesTest {

    private val store = MapPreferenceStore()
    private val prefs = FamilyModePreferences(store)

    @Test
    fun `fresh install starts disabled with an empty approved set`() {
        assertFalse(prefs.enabled.get())
        assertTrue(prefs.approvedSourceIds.get().isEmpty())
        assertTrue(prefs.approvedLocalTitleIds.get().isEmpty())
        assertTrue(prefs.approvedTitleIds.get().isEmpty())
        assertTrue(prefs.gatedProfileIds.get().isEmpty())
        assertTrue(prefs.blockedKeywords.get().isEmpty())
        assertFalse(prefs.hasParentPin())
    }

    @Test
    fun `every family key is app-state so backups never carry the gate`() {
        // PreferenceBackupCreator drops isAppState keys from backup files;
        // the restorer additionally skips isFamilyKey keys destination-wins.
        // Together they are the data layer of "restore preserves Family Mode".
        store.getAll().keys.forEach { key ->
            assertTrue(Preference.isAppState(key), "key=$key")
            assertTrue(FamilyModePreferences.isFamilyKey(key), "key=$key")
        }
        // Touch every preference so all keys materialize in the store
        prefs.enabled.set(true)
        prefs.approvedSourceIds.set(setOf(1L))
        prefs.approvedLocalTitleIds.set(setOf(2L))
        prefs.approvedTitleIds.set(setOf(3L))
        prefs.gatedProfileIds.set(setOf("profile_patrick"))
        prefs.blockedKeywords.set(setOf("x"))
        prefs.setParentPin("1234")
        val keys = store.getAll().keys
        assertEquals(7, keys.size)
        keys.forEach { key ->
            assertTrue(Preference.isAppState(key), "key=$key")
            assertTrue(FamilyModePreferences.isFamilyKey(key), "key=$key")
        }
        assertFalse(FamilyModePreferences.isFamilyKey("pref_ai_enabled"))
        assertFalse(FamilyModePreferences.isFamilyKey("library_preferences"))
    }

    @Test
    fun `source and title id sets round trip as longs`() {
        prefs.approvedSourceIds.set(setOf(10L, -5L, 123456789L))
        prefs.approvedTitleIds.set(setOf(42L, 9001L))
        prefs.gatedProfileIds.set(setOf("profile_patrick"))
        val reloaded = FamilyModePreferences(store)
        assertEquals(setOf(10L, -5L, 123456789L), reloaded.approvedSourceIds.get())
        assertEquals(setOf(42L, 9001L), reloaded.approvedTitleIds.get())
        assertEquals(setOf("profile_patrick"), reloaded.gatedProfileIds.get())
    }

    @Test
    fun `isEffectiveForProfile gates only selected profiles when gatedProfileIds is non-empty`() {
        assertFalse(prefs.isEffectiveForProfile("default"))
        assertFalse(prefs.isEffectiveForProfile("profile_patrick"))

        // Enabled with empty gatedProfileIds: fail-closed for all profiles.
        prefs.enabled.set(true)
        assertTrue(prefs.isEffectiveForProfile("default"))
        assertTrue(prefs.isEffectiveForProfile("profile_patrick"))

        // Scoped to Patrick's profile: Bryan's default profile is ungated.
        prefs.gatedProfileIds.set(setOf("profile_patrick"))
        assertFalse(prefs.isEffectiveForProfile("default"))
        assertTrue(prefs.isEffectiveForProfile("profile_patrick"))
    }

    @Test
    fun `unresolved profile remains gated even when only a child profile is selected`() {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf("profile_child"))
        assertTrue(prefs.isEffectiveForProfile(FamilyModePreferences.UNRESOLVED_PROFILE_ID))
        assertFalse(prefs.isEffectiveForProfile("default"))
    }

    @Test
    fun `leaving gated profile requires its current correct parent PIN`() {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf("profile_child"))
        assertFalse(prefs.mayLeaveProfile("profile_child", null))
        assertFalse(prefs.mayLeaveProfile("profile_child", "1234"))
        prefs.setParentPin("1234")
        assertFalse(prefs.mayLeaveProfile("profile_child", "9999"))
        assertFalse(prefs.mayLeaveProfile("profile_child", null))
        assertTrue(prefs.mayLeaveProfile("profile_child", "1234"))
        assertTrue(prefs.mayLeaveProfile("default", null))
    }

    @Test
    fun `device authentication permits leaving only when no parent PIN exists`() {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf("profile_child"))
        assertFalse(prefs.mayLeaveProfile("profile_child", null))
        assertTrue(prefs.mayLeaveProfile("profile_child", null, deviceAuthenticated = true))
        prefs.setParentPin("1234")
        assertFalse(prefs.mayLeaveProfile("profile_child", null, deviceAuthenticated = true))
        assertFalse(prefs.mayLeaveProfile("profile_child", "9999", deviceAuthenticated = true))
        assertTrue(prefs.mayLeaveProfile("profile_child", "1234"))
    }

    @Test
    fun `sequential parent edits preserve earlier approvals and revocations`() {
        prefs.gatedProfileIds.getAndSet { it + "child-a" }
        prefs.gatedProfileIds.getAndSet { it + "child-b" }
        assertEquals(setOf("child-a", "child-b"), prefs.gatedProfileIds.get())
        prefs.approvedTitleIds.getAndSet { it + 1L }
        prefs.approvedTitleIds.getAndSet { it + 2L }
        prefs.approvedTitleIds.getAndSet { it - 1L }
        assertEquals(setOf(2L), prefs.approvedTitleIds.get())
    }

    @Test
    fun `parent pin is stored hashed and verifies`() {
        prefs.setParentPin("2468")
        assertTrue(prefs.hasParentPin())
        assertTrue(prefs.verifyParentPin("2468"))
        assertFalse(prefs.verifyParentPin("0000"))
        // The stored value is a hash, never the PIN itself
        assertFalse(store.getAll().values.any { it == "2468" })
        prefs.clearParentPin()
        assertFalse(prefs.hasParentPin())
        assertFalse(prefs.verifyParentPin("2468"))
    }

    private class MapPreferenceStore : PreferenceStore {
        private val values = mutableMapOf<String, Any?>()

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
            Entry(key, defaultValue, { (it as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue }, { it })
        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> = Entry(key, defaultValue, { (it as? String)?.let(deserializer) ?: defaultValue }, { serializer(it) })
        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> = Entry(key, defaultValue, { (it as? Int)?.let(deserializer) ?: defaultValue }, { serializer(it) })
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
