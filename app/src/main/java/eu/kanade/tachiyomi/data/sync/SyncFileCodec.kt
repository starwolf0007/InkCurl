package eu.kanade.tachiyomi.data.sync

import kotlinx.serialization.json.Json

/**
 * Encodes and decodes the `inkcurl-sync.json` file body.
 *
 * Decoding never throws: a blank file is [ParseResult.Empty] (a fresh sync
 * file, safe to overwrite with the merged state), and anything unparseable is
 * [ParseResult.Corrupt] (the caller must leave local data untouched and must
 * not overwrite the file — its contents, however broken, are the only copy
 * of whatever the other device last wrote).
 */
object SyncFileCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun encode(data: SyncFileData): String {
        return json.encodeToString(SyncFileData.serializer(), data)
    }

    fun decode(raw: String?): ParseResult {
        if (raw.isNullOrBlank()) return ParseResult.Empty
        return try {
            val data = json.decodeFromString(SyncFileData.serializer(), raw)
            // Older files upgrade on read: the in-memory shape is always the
            // current version (a v1 file simply has no library lists yet).
            // The file on disk keeps its version until the next write, which
            // always writes the current one.
            ParseResult.Ok(data.copy(version = SyncFileData.CURRENT_VERSION))
        } catch (e: Exception) {
            ParseResult.Corrupt
        }
    }

    sealed interface ParseResult {
        data class Ok(val data: SyncFileData) : ParseResult
        data object Empty : ParseResult
        data object Corrupt : ParseResult
    }
}
