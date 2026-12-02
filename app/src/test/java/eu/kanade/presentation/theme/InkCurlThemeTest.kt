package eu.kanade.presentation.theme

import androidx.compose.ui.graphics.Color
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.presentation.theme.colorscheme.InkCurlColorScheme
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

class InkCurlThemeTest {

    @Test
    fun `prototype warm paper INKCURL theme is the default app theme and dock side persists`() {
        val store = MapPreferenceStore()
        val uiPreferences = UiPreferences(store)

        assertEquals(AppTheme.INKCURL, uiPreferences.appTheme.get())
        assertTrue(uiPreferences.floatingNavDockEnd.get())
        assertFalse(uiPreferences.floatingNavCollapsed.get())

        uiPreferences.floatingNavDockEnd.set(false)
        uiPreferences.floatingNavCollapsed.set(true)
        assertFalse(uiPreferences.floatingNavDockEnd.get())
        assertTrue(uiPreferences.floatingNavCollapsed.get())
    }

    @Test
    fun `all existing Mihon themes remain available alongside Original INKCURL`() {
        val selectableThemes = AppTheme.entries.filter { it.titleRes != null }.toSet()
        val expected = setOf(
            AppTheme.INKCURL,
            AppTheme.DEFAULT,
            AppTheme.MONET,
            AppTheme.CATPPUCCIN,
            AppTheme.GREEN_APPLE,
            AppTheme.LAVENDER,
            AppTheme.MIDNIGHT_DUSK,
            AppTheme.NORD,
            AppTheme.STRAWBERRY_DAIQUIRI,
            AppTheme.TAKO,
            AppTheme.TEALTURQUOISE,
            AppTheme.TIDAL_WAVE,
            AppTheme.YINYANG,
            AppTheme.YOTSUBA,
            AppTheme.TOKYONIGHT,
            AppTheme.MONOCHROME,
        )
        assertEquals(expected, selectableThemes)
        expected.filter { it != AppTheme.MONET }.forEach { theme ->
            assertTrue(theme in colorSchemes, "Missing ColorScheme mapping for $theme")
        }
    }

    @Test
    fun `InkCurlColorScheme matches prototype warm paper and dark near-black palette tokens`() {
        val light = InkCurlColorScheme.getColorScheme(
            isDark = false,
            isAmoled = false,
            overrideDarkSurfaceContainers = true,
        )
        assertEquals(Color(0xFFFBF7F2), light.background)
        assertEquals(Color(0xFFFBF7F2), light.surface)
        assertEquals(Color(0xFFD93A1E), light.primary)
        assertEquals(Color(0xFFF1E5D2), light.surfaceContainer)
        assertEquals(Color(0xFFEADBC0), light.secondaryContainer)
        assertEquals(Color(0xFFE6D6BC), light.surfaceVariant)
        assertEquals(Color(0xFF5A4630), light.secondary)
        assertEquals(Color(0xFF4A3E30), light.tertiary)

        val dark = InkCurlColorScheme.getColorScheme(
            isDark = true,
            isAmoled = false,
            overrideDarkSurfaceContainers = true,
        )
        assertEquals(Color(0xFF100F12), dark.background)
        assertEquals(Color(0xFF100F12), dark.surface)
        assertEquals(Color(0xFFD93A1E), dark.primaryContainer)
        assertEquals(Color(0xFF5A4630), dark.secondaryContainer)
        assertEquals(Color(0xFF4A3E30), dark.tertiaryContainer)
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
