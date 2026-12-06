package eu.kanade.tachiyomi.data.profile

import android.content.Context
import android.util.AtomicFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.FileNotFoundException

@Inject
@SingleIn(AppScope::class)
internal class ReaderProfileStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "reader_profile_v1.json"))
    private val mutex = Mutex()

    suspend fun read(): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock { readDocument().profile() }
    }

    suspend fun save(profile: ReaderProfile): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            val normalized = profile.copy(displayName = ReaderProfile.normalizeName(profile.displayName))
            require(ReaderProfile.isNameValid(normalized.displayName))
            val document = JsonObject(
                readDocument() + mapOf(
                    "displayName" to JsonPrimitive(normalized.displayName),
                    "avatar" to JsonPrimitive(normalized.avatar.key),
                ),
            )
            val stream = file.startWrite()
            try {
                stream.write(document.toString().encodeToByteArray())
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
            check(readDocument() == document) { "Reader profile write did not persist" }
            normalized
        }
    }

    private fun readDocument(): JsonObject = try {
        val bytes = file.readFully()
        Json.parseToJsonElement(bytes.decodeToString()) as JsonObject
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) throw e
        JsonObject(emptyMap())
    }

    private fun JsonObject.profile(): ReaderProfile {
        val avatarKey = (get("avatar") as? JsonPrimitive)?.contentOrNull
        return ReaderProfile(
            displayName = (get("displayName") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            avatar = ReaderAvatar.entries.firstOrNull { it.key == avatarKey } ?: ReaderAvatar.Book,
        )
    }
}
