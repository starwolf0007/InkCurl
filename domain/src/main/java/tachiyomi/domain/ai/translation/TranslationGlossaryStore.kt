package tachiyomi.domain.ai.translation

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.ai.sanitizeAiText

/**
 * Per-series translation glossary stored under `Preference.appStateKey(...)`
 * so entries stay device-local and excluded from backups and Drive sync.
 */
@Inject
@SingleIn(AppScope::class)
class TranslationGlossaryStore(
    private val preferenceStore: PreferenceStore,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    fun getGlossary(mangaId: Long): Map<String, String> {
        val raw = pref(mangaId).get()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString(mapSerializer, raw)
                .filterKeys { it.isNotBlank() }
                .filterValues { it.isNotBlank() }
        }.getOrDefault(emptyMap())
    }

    fun upsertEntry(mangaId: Long, sourceTerm: String, targetTerm: String) {
        val src = sanitizeAiText(sourceTerm).trim().take(MAX_TERM_LEN)
        val tgt = sanitizeAiText(targetTerm).trim().take(MAX_TERM_LEN)
        if (src.isEmpty() || tgt.isEmpty()) return

        val updated = LinkedHashMap(getGlossary(mangaId))
        updated.remove(src)
        updated[src] = tgt
        while (updated.size > MAX_ENTRIES_PER_SERIES) {
            val firstKey = updated.keys.firstOrNull() ?: break
            updated.remove(firstKey)
        }
        pref(mangaId).set(json.encodeToString(mapSerializer, updated))
    }

    fun removeEntry(mangaId: Long, sourceTerm: String) {
        val key = sourceTerm.trim()
        val updated = LinkedHashMap(getGlossary(mangaId))
        if (updated.remove(key) != null) {
            pref(mangaId).set(
                if (updated.isEmpty()) "" else json.encodeToString(mapSerializer, updated),
            )
        }
    }

    fun clearGlossary(mangaId: Long) {
        pref(mangaId).set("")
    }

    fun formatForPrompt(mangaId: Long): String {
        val entries = getGlossary(mangaId)
        if (entries.isEmpty()) return ""
        return entries.entries.joinToString("\n") { (src, tgt) -> "- $src => $tgt" }
    }

    private fun pref(mangaId: Long): Preference<String> = preferenceStore.getString(
        Preference.appStateKey("ai_translation_glossary_$mangaId"),
        "",
    )

    companion object {
        const val MAX_ENTRIES_PER_SERIES = 100
        private const val MAX_TERM_LEN = 80
    }
}
