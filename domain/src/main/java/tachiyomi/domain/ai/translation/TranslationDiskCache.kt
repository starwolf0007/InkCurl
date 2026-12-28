package tachiyomi.domain.ai.translation

import kotlinx.serialization.json.Json
import tachiyomi.domain.ai.AiCapability
import tachiyomi.domain.ai.AiPolicyDecision
import tachiyomi.domain.ai.AiPrivacyGuard
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Atomic JSON disk cache for translated pages keyed by SHA-256 of
 * `(pageHash, targetLanguage, engineId)`. Bounded to [maxEntries] files with
 * oldest-modified eviction. Always checks [AiPrivacyGuard] before serving any
 * cached result so disabled AI or Family Mode suppresses stale translations.
 */
class TranslationDiskCache(
    private val cacheDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun get(
        key: TranslationCacheKey,
        privacyGuard: AiPrivacyGuard,
    ): PageTranslationResult? = synchronized(lock) {
        if (privacyGuard.evaluate(AiCapability.PAGE_TRANSLATION_TEXT) is AiPolicyDecision.Blocked) {
            return null
        }
        val file = fileFor(key)
        if (!file.isFile) return null
        return try {
            val decoded = json.decodeFromString(PageTranslationResult.serializer(), file.readText(Charsets.UTF_8))
            file.setLastModified(System.currentTimeMillis())
            decoded.copy(fromCache = true)
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    fun put(
        key: TranslationCacheKey,
        result: PageTranslationResult,
    ) = synchronized(lock) {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val target = fileFor(key)
        val tmp = File(cacheDir, "${target.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(
                json.encodeToString(PageTranslationResult.serializer(), result.copy(fromCache = false)),
                Charsets.UTF_8,
            )
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            evictIfNeededLocked()
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    fun clear() = synchronized(lock) {
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".json") || file.name.endsWith(".tmp"))) {
                file.delete()
            }
        }
    }

    fun entryCount(): Int = synchronized(lock) {
        cacheDir.listFiles()?.count { it.isFile && it.name.endsWith(".json") } ?: 0
    }

    private fun evictIfNeededLocked() {
        val files = cacheDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedBy { it.lastModified() }
            ?: return
        val excess = files.size - maxEntries.coerceAtLeast(1)
        if (excess > 0) {
            files.take(excess).forEach { it.delete() }
        }
    }

    private fun fileFor(key: TranslationCacheKey): File {
        val raw = "${key.pageHash}|${key.targetLanguage.trim().lowercase()}|${key.engineId.trim().lowercase()}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$digest.json")
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 200
    }
}
