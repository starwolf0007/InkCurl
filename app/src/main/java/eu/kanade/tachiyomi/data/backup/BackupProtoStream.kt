package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionStore
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import okio.gzip
import java.io.EOFException
import java.io.IOException

/**
 * Streaming protobuf wire-format reader for backups.
 *
 * Avoids allocating a full-file decompressed [ByteArray] or materializing the entire
 * [eu.kanade.tachiyomi.data.backup.models.Backup] object graph at once, keeping peak heap
 * usage bounded even for multi-hundred-megabyte backups on low-memory devices.
 *
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), fix #40
 * ("stream protobuf inspection and restoration to prevent OOM"),
 * licensed under the Apache License, Version 2.0.
 */
internal object BackupProtoStream {

    private const val MAGIC_GZIP = 0x1f8b
    private const val MAGIC_JSON_SIGNATURE1 = 0x7b7d // `{}`
    private const val MAGIC_JSON_SIGNATURE2 = 0x7b22 // `{"`
    private const val MAGIC_JSON_SIGNATURE3 = 0x7b0a // `{\n`

    // Backup field numbers from Backup.kt
    private const val FIELD_BACKUP_MANGA = 1
    private const val FIELD_BACKUP_CATEGORIES = 2
    private const val FIELD_BACKUP_SOURCES = 101
    private const val FIELD_BACKUP_PREFERENCES = 104
    private const val FIELD_BACKUP_SOURCE_PREFERENCES = 105
    private const val FIELD_BACKUP_EXTENSION_STORES = 106
    private const val FIELD_BACKUP_LAYOUT = 107

    // BackupManga field numbers from BackupManga.kt
    private const val FIELD_MANGA_CHAPTERS = 16
    private const val FIELD_MANGA_TRACKING = 18
    private const val FIELD_MANGA_HISTORY = 104

    // BackupTracking field numbers from BackupTracking.kt
    private const val FIELD_TRACKING_SYNC_ID = 1

    private const val WIRE_VARINT = 0
    private const val WIRE_64BIT = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_32BIT = 5

    // Large libraries can span many records. Keep limits on both total work and live data.
    private const val MAX_PAYLOAD_BYTES = 512L * 1024 * 1024
    private const val MAX_SINGLE_MESSAGE_BYTES = 4L * 1024 * 1024
    private const val MAX_METADATA_BYTES = 4L * 1024 * 1024
    private const val MAX_TRACKER_IDS = 4_096

    private class MetadataBudget {
        private var remaining = MAX_METADATA_BYTES

        fun charge(length: Long) {
            // Account for collection entries and decoded objects even for tiny records.
            remaining -= length + 256
            if (remaining < 0) throw BackupSizeException()
        }
    }

    internal class BackupSizeException : IOException("Backup exceeds the restore size limit")

    data class InspectionResult(
        val sources: List<BackupSource>,
        val trackerIds: Set<Int>,
        val summary: BackupContentsSummary,
    )

    data class MetadataResult(
        val mangaCount: Int,
        val backupCategories: List<BackupCategory>,
        val backupSources: List<BackupSource>,
        val backupPreferences: List<BackupPreference>,
        val backupSourcePreferences: List<BackupSourcePreferences>,
        val backupExtensionStores: List<BackupExtensionStore>,
        val layoutPreferences: String? = null,
    )

    fun openPayloadSource(
        rawSource: BufferedSource,
        jsonErrorMessage: String,
        unknownErrorMessage: String,
        maxPayloadBytes: Long = MAX_PAYLOAD_BYTES,
    ): BufferedSource {
        val peeked = rawSource.peek()
        try {
            peeked.require(2)
        } catch (e: EOFException) {
            throw IOException(unknownErrorMessage, e)
        }
        val payload = when (peeked.readShort().toInt() and 0xFFFF) {
            MAGIC_GZIP -> rawSource.gzip()
            MAGIC_JSON_SIGNATURE1, MAGIC_JSON_SIGNATURE2, MAGIC_JSON_SIGNATURE3 -> {
                throw IOException(jsonErrorMessage)
            }
            else -> rawSource
        }

        // Count bytes before handing them to the parser, including data it skips.
        return object : ForwardingSource(payload) {
            private var remaining = maxPayloadBytes

            override fun read(sink: Buffer, byteCount: Long): Long {
                if (byteCount == 0L) return 0L
                if (remaining == 0L) {
                    // Distinguish a file exactly at the limit from one with more data.
                    if (super.read(Buffer(), 1L) == -1L) return -1L
                    throw BackupSizeException()
                }
                val read = super.read(sink, minOf(byteCount, remaining))
                if (read > 0L) remaining -= read
                return read
            }
        }.buffer()
    }

    fun inspect(
        source: BufferedSource,
        parser: ProtoBuf,
        unknownErrorMessage: String,
    ): InspectionResult {
        val sources = mutableListOf<BackupSource>()
        val trackerIds = linkedSetOf<Int>()
        var titles = 0
        var chapters = 0L
        var categories = 0
        var historyEntries = 0L
        var settings = 0
        val metadataBudget = MetadataBudget()

        readTopLevelFields(source, unknownErrorMessage) { fieldNumber, wireType ->
            when {
                fieldNumber == FIELD_BACKUP_MANGA && wireType == WIRE_LENGTH_DELIMITED -> {
                    titles++
                    val mangaLen = readBoundedLength(source, unknownErrorMessage)
                    val counts = scanMangaEntry(source, mangaLen, trackerIds)
                    chapters += counts.first
                    historyEntries += counts.second
                }
                isMetadataField(fieldNumber) && wireType == WIRE_LENGTH_DELIMITED -> {
                    val length = readBoundedLength(source, unknownErrorMessage)
                    metadataBudget.charge(length)
                    when (fieldNumber) {
                        FIELD_BACKUP_CATEGORIES -> categories++
                        FIELD_BACKUP_PREFERENCES -> settings++
                    }
                    if (fieldNumber == FIELD_BACKUP_SOURCES) {
                        val bytes = source.readByteArray(length)
                        sources.add(decodeMessage(parser, BackupSource.serializer(), bytes, unknownErrorMessage))
                    } else {
                        source.skip(length)
                    }
                }
                else -> source.skipProtobufField(wireType)
            }
        }

        return InspectionResult(
            sources = sources,
            trackerIds = trackerIds,
            summary = BackupContentsSummary(
                titles = titles,
                chapters = chapters,
                categories = categories,
                historyEntries = historyEntries,
                settings = settings,
            ),
        )
    }

    fun decodeMetadata(
        source: BufferedSource,
        parser: ProtoBuf,
        unknownErrorMessage: String,
        checkActive: () -> Unit = {},
    ): MetadataResult {
        var mangaCount = 0
        val categories = mutableListOf<BackupCategory>()
        val sources = mutableListOf<BackupSource>()
        val preferences = mutableListOf<BackupPreference>()
        val sourcePreferences = mutableListOf<BackupSourcePreferences>()
        val extensionStores = mutableListOf<BackupExtensionStore>()
        var layoutPreferences: String? = null
        val metadataBudget = MetadataBudget()

        readTopLevelFields(source, unknownErrorMessage) { fieldNumber, wireType ->
            checkActive()
            when {
                fieldNumber == FIELD_BACKUP_MANGA && wireType == WIRE_LENGTH_DELIMITED -> {
                    mangaCount++
                    val length = readBoundedLength(source, unknownErrorMessage)
                    // Verify every record before restore starts mutating data.
                    val bytes = source.readByteArray(length)
                    decodeMessage(parser, BackupManga.serializer(), bytes, unknownErrorMessage)
                }
                isMetadataField(fieldNumber) && wireType == WIRE_LENGTH_DELIMITED -> {
                    val length = readBoundedLength(source, unknownErrorMessage)
                    metadataBudget.charge(length)
                    if (fieldNumber == FIELD_BACKUP_LAYOUT) {
                        layoutPreferences = source.readUtf8(length)
                    } else {
                        val bytes = source.readByteArray(length)
                        when (fieldNumber) {
                            FIELD_BACKUP_CATEGORIES -> categories.add(
                                decodeMessage(parser, BackupCategory.serializer(), bytes, unknownErrorMessage),
                            )
                            FIELD_BACKUP_SOURCES -> sources.add(
                                decodeMessage(parser, BackupSource.serializer(), bytes, unknownErrorMessage),
                            )
                            FIELD_BACKUP_PREFERENCES -> preferences.add(
                                decodeMessage(parser, BackupPreference.serializer(), bytes, unknownErrorMessage),
                            )
                            FIELD_BACKUP_SOURCE_PREFERENCES ->
                                sourcePreferences.add(
                                    decodeMessage(
                                        parser,
                                        BackupSourcePreferences.serializer(),
                                        bytes,
                                        unknownErrorMessage,
                                    ),
                                )
                            FIELD_BACKUP_EXTENSION_STORES ->
                                extensionStores.add(
                                    decodeMessage(
                                        parser,
                                        BackupExtensionStore.serializer(),
                                        bytes,
                                        unknownErrorMessage,
                                    ),
                                )
                        }
                    }
                }
                else -> source.skipProtobufField(wireType)
            }
        }

        return MetadataResult(
            mangaCount = mangaCount,
            backupCategories = categories,
            backupSources = sources,
            backupPreferences = preferences,
            backupSourcePreferences = sourcePreferences,
            backupExtensionStores = extensionStores,
            layoutPreferences = layoutPreferences,
        )
    }

    suspend fun forEachManga(
        source: BufferedSource,
        parser: ProtoBuf,
        unknownErrorMessage: String,
        onManga: suspend (BackupManga, Long) -> Unit,
    ) {
        readTopLevelFields(source, unknownErrorMessage) { fieldNumber, wireType ->
            if (fieldNumber == FIELD_BACKUP_MANGA && wireType == WIRE_LENGTH_DELIMITED) {
                val length = readBoundedLength(source, unknownErrorMessage)
                val bytes = source.readByteArray(length)
                onManga(decodeMessage(parser, BackupManga.serializer(), bytes, unknownErrorMessage), length)
            } else {
                source.skipProtobufField(wireType)
            }
        }
    }

    private fun isMetadataField(fieldNumber: Int): Boolean = when (fieldNumber) {
        FIELD_BACKUP_CATEGORIES, FIELD_BACKUP_SOURCES, FIELD_BACKUP_PREFERENCES,
        FIELD_BACKUP_SOURCE_PREFERENCES, FIELD_BACKUP_EXTENSION_STORES, FIELD_BACKUP_LAYOUT,
        -> true
        else -> false
    }

    private inline fun readTopLevelFields(
        source: BufferedSource,
        unknownErrorMessage: String,
        onField: (fieldNumber: Int, wireType: Int) -> Unit,
    ) {
        try {
            while (!source.exhausted()) {
                val tag = source.readVarint64()
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x07L).toInt()
                onField(fieldNumber, wireType)
            }
        } catch (e: EOFException) {
            throw IOException(unknownErrorMessage, e)
        } catch (e: SerializationException) {
            throw IOException(unknownErrorMessage, e)
        }
    }

    private fun scanMangaEntry(
        source: BufferedSource,
        mangaLen: Long,
        trackerIds: MutableSet<Int>,
    ): Pair<Long, Long> {
        var chapters = 0L
        var historyEntries = 0L
        var remaining = mangaLen
        while (remaining > 0L) {
            val (tag, tagBytes) = source.readVarintWithLength()
            remaining -= tagBytes
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when {
                fieldNumber == FIELD_MANGA_CHAPTERS && wireType == WIRE_LENGTH_DELIMITED -> {
                    chapters++
                    val (len, lenBytes) = source.readVarintWithLength()
                    if (len < 0L || len > remaining - lenBytes) {
                        throw IOException("Malformed chapter length in backup")
                    }
                    source.skip(len)
                    remaining -= lenBytes + len
                }
                fieldNumber == FIELD_MANGA_HISTORY && wireType == WIRE_LENGTH_DELIMITED -> {
                    historyEntries++
                    val (len, lenBytes) = source.readVarintWithLength()
                    if (len < 0L || len > remaining - lenBytes) {
                        throw IOException("Malformed history length in backup")
                    }
                    source.skip(len)
                    remaining -= lenBytes + len
                }
                fieldNumber == FIELD_MANGA_TRACKING && wireType == WIRE_LENGTH_DELIMITED -> {
                    val (len, lenBytes) = source.readVarintWithLength()
                    if (len < 0L || len > remaining - lenBytes) {
                        throw IOException("Malformed tracking length in backup")
                    }
                    scanTrackingSyncId(source, len)?.let { trackerIds.add(it) }
                    if (trackerIds.size > MAX_TRACKER_IDS) throw BackupSizeException()
                    remaining -= lenBytes + len
                }
                else -> {
                    val skipped = source.skipProtobufFieldWithLength(wireType)
                    remaining -= skipped
                }
            }
        }
        if (remaining != 0L) {
            throw IOException("Truncated BackupManga message in backup")
        }
        return chapters to historyEntries
    }

    private fun scanTrackingSyncId(source: BufferedSource, trackingLen: Long): Int? {
        var remaining = trackingLen
        var syncId: Int? = null
        while (remaining > 0L) {
            val (tag, tagBytes) = source.readVarintWithLength()
            remaining -= tagBytes
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            if (fieldNumber == FIELD_TRACKING_SYNC_ID && wireType == WIRE_VARINT) {
                val (value, valBytes) = source.readVarintWithLength()
                syncId = value.toInt()
                remaining -= valBytes
            } else {
                remaining -= source.skipProtobufFieldWithLength(wireType)
            }
        }
        if (remaining != 0L) {
            throw IOException("Truncated BackupTracking message in backup")
        }
        return syncId
    }

    private fun <T> decodeMessage(
        parser: ProtoBuf,
        deserializer: DeserializationStrategy<T>,
        bytes: ByteArray,
        unknownErrorMessage: String,
    ): T {
        return try {
            parser.decodeFromByteArray(deserializer, bytes)
        } catch (e: SerializationException) {
            throw IOException(unknownErrorMessage, e)
        }
    }

    private fun readBoundedLength(source: BufferedSource, unknownErrorMessage: String): Long {
        val len = source.readVarint64()
        if (len < 0L) throw IOException(unknownErrorMessage)
        if (len > MAX_SINGLE_MESSAGE_BYTES) throw BackupSizeException()
        return len
    }

    private fun BufferedSource.readVarint64(): Long = readVarintWithLength().first

    private fun BufferedSource.readVarintWithLength(): Pair<Long, Int> {
        var shift = 0
        var result = 0L
        var bytesRead = 0
        while (shift < 64) {
            val b = readByte().toInt() and 0xFF
            bytesRead++
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result to bytesRead
            shift += 7
        }
        throw IOException("Malformed protobuf varint")
    }

    private fun BufferedSource.skipProtobufField(wireType: Int) {
        skipProtobufFieldWithLength(wireType)
    }

    private fun BufferedSource.skipProtobufFieldWithLength(wireType: Int): Long {
        return when (wireType) {
            WIRE_VARINT -> readVarintWithLength().second.toLong()
            WIRE_64BIT -> {
                skip(8L)
                8L
            }
            WIRE_LENGTH_DELIMITED -> {
                val (len, lenBytes) = readVarintWithLength()
                if (len < 0L) throw IOException("Negative protobuf field length")
                skip(len)
                lenBytes + len
            }
            WIRE_32BIT -> {
                skip(4L)
                4L
            }
            else -> throw IOException("Unsupported protobuf wire type: $wireType")
        }
    }
}
