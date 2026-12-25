package eu.kanade.tachiyomi.data.profile

import android.content.Context
import android.util.AtomicFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

/**
 * Private on-device store for reader identity and family profiles.
 *
 * Stored in [Context.getNoBackupFilesDir] so profiles, progression, and custom
 * avatars stay strictly on-device and never leak into cloud backups or Drive sync.
 * Fully backward-compatible with legacy single-profile `reader_profile_v1.json`.
 */
@Inject
@SingleIn(AppScope::class)
class ReaderProfileStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "reader_profile_v1.json"))
    private val avatarsDir = File(context.noBackupFilesDir, "profile_avatars")
    private val mutex = Mutex()

    private val _activeProfileIdFlow = MutableStateFlow(readInitialActiveProfileId())

    /**
     * Reactive active profile ID observed by [eu.kanade.domain.family.FamilyModeGate]
     * and per-profile Drive sync. Seeded synchronously from disk on construction so
     * gated profiles start fail-closed on cold launch before any async read finishes.
     */
    val activeProfileIdFlow: StateFlow<String> = _activeProfileIdFlow.asStateFlow()

    suspend fun read(): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            val snapshot = readSnapshotLocked()
            _activeProfileIdFlow.value = snapshot.activeProfileId
            snapshot.activeProfile
        }
    }

    suspend fun readAll(): ReaderProfilesSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val snapshot = readSnapshotLocked()
            _activeProfileIdFlow.value = snapshot.activeProfileId
            snapshot
        }
    }

    suspend fun save(profile: ReaderProfile): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            val normalized = profile.copy(displayName = ReaderProfile.normalizeName(profile.displayName))
            require(ReaderProfile.isNameValid(normalized.displayName))
            val current = readSnapshotLocked()
            val updatedList = if (current.profiles.any { it.id == normalized.id }) {
                current.profiles.map { if (it.id == normalized.id) normalized else it }
            } else {
                current.profiles + normalized
            }
            val next = current.copy(
                activeProfileId = normalized.id,
                profiles = updatedList,
            )
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            normalized
        }
    }

    suspend fun switchProfile(profileId: String): ReaderProfilesSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readSnapshotLocked()
            require(current.profiles.any { it.id == profileId }) { "Unknown profile id: $profileId" }
            val next = current.copy(activeProfileId = profileId)
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            next
        }
    }

    suspend fun createProfile(
        displayName: String,
        persona: ReaderPersona = ReaderPersona.Fox,
    ): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            val normalizedName = ReaderProfile.normalizeName(displayName)
            require(ReaderProfile.isNameValid(normalizedName))
            val created = ReaderProfile(
                id = "profile_${UUID.randomUUID().toString().take(8)}",
                displayName = normalizedName,
                persona = persona,
            )
            val current = readSnapshotLocked()
            val next = current.copy(
                activeProfileId = created.id,
                profiles = current.profiles + created,
            )
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            created
        }
    }

    /**
     * Scoped progression update under the store mutex so Stats updates never
     * clobber concurrent edits to display name, persona, or custom avatar.
     */
    suspend fun updateProgression(
        profileId: String,
        transform: (ReaderProfile) -> ReaderProfile,
    ): ReaderProfile? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readSnapshotLocked()
            val target = current.profiles.firstOrNull { it.id == profileId } ?: return@withLock null
            val transformed = transform(target).copy(
                id = target.id,
                displayName = target.displayName,
                avatar = target.avatar,
                persona = target.persona,
                customAvatarPath = target.customAvatarPath,
            )
            if (transformed == target) return@withLock target
            val next = current.copy(
                profiles = current.profiles.map { if (it.id == target.id) transformed else it },
            )
            writeSnapshotLocked(next)
            transformed
        }
    }

    suspend fun saveCustomAvatar(profileId: String, imageBytes: ByteArray): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            avatarsDir.mkdirs()
            val safeId = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val uniqueName = "$safeId-${UUID.randomUUID().toString().take(8)}.img"
            val target = AtomicFile(File(avatarsDir, uniqueName))
            val stream = target.startWrite()
            try {
                stream.write(imageBytes)
                target.finishWrite(stream)
            } catch (e: Exception) {
                target.failWrite(stream)
                throw e
            }
            target.baseFile.absolutePath
        }
    }

    suspend fun deleteAvatarIfUnused(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        mutex.withLock {
            val candidate = runCatching { File(path).canonicalFile }.getOrNull() ?: return@withLock
            val root = runCatching { avatarsDir.canonicalFile }.getOrNull() ?: return@withLock
            if (candidate.parentFile != root) return@withLock
            val snapshot = readSnapshotLocked()
            val stillReferenced = snapshot.profiles.any {
                it.customAvatarPath?.let { p -> runCatching { File(p).canonicalFile }.getOrNull() } == candidate
            }
            if (!stillReferenced && candidate.isFile) {
                candidate.delete()
            }
        }
    }

    private fun readInitialActiveProfileId(): String = runCatching {
        readSnapshotLocked().activeProfileId
    }.getOrDefault(ReaderProfile.DEFAULT_PROFILE_ID)

    private fun readSnapshotLocked(): ReaderProfilesSnapshot {
        val doc = readDocument()
        val profilesArray = doc["profiles"] as? JsonArray
        if (profilesArray != null && profilesArray.isNotEmpty()) {
            val parsed = profilesArray.mapNotNull { (it as? JsonObject)?.toProfile() }
            if (parsed.isNotEmpty()) {
                val activeId = (doc["activeProfileId"] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { id -> parsed.any { it.id == id } }
                    ?: parsed.first().id
                return ReaderProfilesSnapshot(activeProfileId = activeId, profiles = parsed)
            }
        }
        // Legacy v1 single-profile migration path.
        val legacy = doc.toProfile()
        return ReaderProfilesSnapshot(activeProfileId = legacy.id, profiles = listOf(legacy))
    }

    private fun writeSnapshotLocked(snapshot: ReaderProfilesSnapshot) {
        val active = snapshot.activeProfile
        val existing = readDocument()
        val document = JsonObject(
            existing + mapOf(
                // Keep legacy top-level keys mirrored for safe downgrade compatibility.
                "displayName" to JsonPrimitive(active.displayName),
                "avatar" to JsonPrimitive(active.avatar.key),
                "activeProfileId" to JsonPrimitive(snapshot.activeProfileId),
                "profiles" to JsonArray(snapshot.profiles.map { it.toJson() }),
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
    }

    private fun readDocument(): JsonObject = try {
        val bytes = file.readFully()
        Json.parseToJsonElement(bytes.decodeToString()) as JsonObject
    } catch (e: FileNotFoundException) {
        if (file.baseFile.exists()) throw e
        JsonObject(emptyMap())
    }

    private fun JsonObject.toProfile(): ReaderProfile {
        val avatarKey = (get("avatar") as? JsonPrimitive)?.contentOrNull
        val personaKey = (get("persona") as? JsonPrimitive)?.contentOrNull
        val badges = (get("earnedBadges") as? JsonArray)?.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val at = (obj["earnedAtMillis"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
            ReaderBadge(id = id, earnedAtMillis = at)
        }.orEmpty()
        return ReaderProfile(
            id = (get("id") as? JsonPrimitive)?.contentOrNull ?: ReaderProfile.DEFAULT_PROFILE_ID,
            displayName = (get("displayName") as? JsonPrimitive)?.contentOrNull.orEmpty(),
            avatar = ReaderAvatar.entries.firstOrNull { it.key == avatarKey } ?: ReaderAvatar.Book,
            persona = ReaderPersona.fromKey(personaKey),
            customAvatarPath = (get("customAvatarPath") as? JsonPrimitive)?.contentOrNull,
            personalBestStreakDays = (get("personalBestStreakDays") as? JsonPrimitive)?.intOrNull ?: 0,
            totalXp = (get("totalXp") as? JsonPrimitive)?.longOrNull ?: 0L,
            earnedBadges = badges,
        )
    }

    private fun ReaderProfile.toJson(): JsonObject = JsonObject(
        buildMap {
            put("id", JsonPrimitive(id))
            put("displayName", JsonPrimitive(displayName))
            put("avatar", JsonPrimitive(avatar.key))
            put("persona", JsonPrimitive(persona.key))
            customAvatarPath?.let { put("customAvatarPath", JsonPrimitive(it)) }
            put("personalBestStreakDays", JsonPrimitive(personalBestStreakDays))
            put("totalXp", JsonPrimitive(totalXp))
            put(
                "earnedBadges",
                JsonArray(
                    earnedBadges.map {
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive(it.id),
                                "earnedAtMillis" to JsonPrimitive(it.earnedAtMillis),
                            ),
                        )
                    },
                ),
            )
        },
    )
}
