package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.net.Uri
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import java.io.File
import java.io.IOException

@Inject
class BackupDecoder(
    private val context: Context,
    private val parser: ProtoBuf,
) {
    /**
     * Stream-inspect backup contents for validation without buffering the full payload in memory.
     *
     * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), fix #40,
     * licensed under the Apache License, Version 2.0.
     */
    internal fun inspect(uri: Uri): BackupProtoStream.InspectionResult {
        return usePayloadSource(uri) { payloadSource ->
            BackupProtoStream.inspect(
                source = payloadSource,
                parser = parser,
                unknownErrorMessage = context.stringResource(MR.strings.invalid_backup_file_unknown),
            )
        }
    }

    /**
     * Stage and check a private copy before restore writes anything. Subsequent passes never
     * reopen a caller-controlled URI or see different bytes from the preflight pass.
     */
    internal suspend fun withRestorePayload(uri: Uri, block: suspend (RestorePayload) -> Unit) {
        val coroutineContext = currentCoroutineContext()
        val file = File.createTempFile("restore-", ".backup", context.cacheDir)
        try {
            usePayloadSource(uri) { source ->
                file.sink().buffer().use { sink ->
                    val buffer = Buffer()
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = source.read(buffer, 8192)
                        if (count == -1L) break
                        sink.write(buffer, count)
                    }
                }
            }
            val unknownErrorMessage = context.stringResource(MR.strings.invalid_backup_file_unknown)
            val metadata = file.source().buffer().use { source ->
                BackupProtoStream.decodeMetadata(source, parser, unknownErrorMessage) {
                    coroutineContext.ensureActive()
                }
            }
            block(RestorePayload(metadata, file, parser, unknownErrorMessage))
        } finally {
            file.delete()
        }
    }

    internal class RestorePayload(
        val metadata: BackupProtoStream.MetadataResult,
        private val file: File,
        private val parser: ProtoBuf,
        private val unknownErrorMessage: String,
    ) {
        suspend fun forEachManga(onManga: suspend (BackupManga, Long) -> Unit) {
            val coroutineContext = currentCoroutineContext()
            file.source().buffer().use { source ->
                BackupProtoStream.forEachManga(source, parser, unknownErrorMessage) { manga, length ->
                    coroutineContext.ensureActive()
                    onManga(manga, length)
                }
            }
        }
    }

    private fun <T> usePayloadSource(
        uri: Uri,
        block: (BufferedSource) -> T,
    ): T {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException(context.stringResource(MR.strings.invalid_backup_file_unknown))
        return stream.use { inputStream ->
            val rawSource = inputStream.source().buffer()
            BackupProtoStream.openPayloadSource(
                rawSource = rawSource,
                jsonErrorMessage = context.stringResource(MR.strings.invalid_backup_file_json),
                unknownErrorMessage = context.stringResource(MR.strings.invalid_backup_file_unknown),
            ).use(block)
        }
    }
}
