package eu.kanade.tachiyomi.source

import android.content.Context
import mihon.app.di.appGraph
import tachiyomi.domain.source.model.StubSource
import tachiyomi.source.local.isLocal
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

fun Source.getNameForMangaInfo(): String {
    // A stub for a source that is no longer installed (and was never recorded)
    // has no name at all; its toString() falls back to the raw numeric id, which
    // must never be what the manga screen shows as the source name.
    if (name.isBlank()) return "Unknown source"
    val preferences = Injekt.get<Context>().appGraph.sourcePreferences
    val enabledLanguages = preferences.enabledLanguages.get()
        .filterNot { it in listOf("all", "other") }
    val hasOneActiveLanguages = enabledLanguages.size == 1
    val isInEnabledLanguages = lang in enabledLanguages
    return when {
        // For edge cases where user disables a source they got manga of in their library.
        hasOneActiveLanguages && !isInEnabledLanguages -> toString()
        // Hide the language tag when only one language is used.
        hasOneActiveLanguages && isInEnabledLanguages -> name
        else -> toString()
    }
}

fun Source.isLocalOrStub(): Boolean = isLocal() || this is StubSource
