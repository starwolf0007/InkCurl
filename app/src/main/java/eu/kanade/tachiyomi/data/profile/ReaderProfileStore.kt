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
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.family.FamilyModePreferences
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
@SingleIn(AppScope::class)
class ReaderProfileStore internal constructor(
    private val file: AtomicFile,
    private val avatarsDir: File,
    private val familyPreferences: FamilyModePreferences,
) {
    @Inject
    constructor(context: Context, familyPreferences: FamilyModePreferences) : this(
        file = AtomicFile(File(context.noBackupFilesDir, "reader_profile_v1.json")),
        avatarsDir = File(context.noBackupFilesDir, "profile_avatars"),
        familyPreferences = familyPreferences,
    )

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

    /**
     * Called by the parent-authorized Family Mode editor. Resolve and persist
     * the identity first, then publish the selected profile gate under the same
     * lock. A failed profile write must not leave a new gate pointing at an
     * unpersisted identity.
     */
    suspend fun setProfileGated(profileId: String, gated: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readSnapshotLocked()
            require(current.profiles.any { it.id == profileId }) { "Unknown profile id: $profileId" }
            familyPreferences.gatedProfileIds.getAndSet { ids ->
                if (gated) ids + profileId else ids - profileId
            }
        }
    }

    suspend fun save(profile: ReaderProfile): ReaderProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            val normalized = profile.copy(displayName = ReaderProfile.normalizeName(profile.displayName))
            require(ReaderProfile.isNameValid(normalized.displayName))
            val current = readSnapshotLocked()
            // Identity edits may not implicitly change the active profile.
            require(normalized.id == current.activeProfileId) { "Profile changed while editing" }
            val updatedList = current.profiles.map { if (it.id == normalized.id) normalized else it }
            val next = current.copy(
                activeProfileId = normalized.id,
                profiles = updatedList,
            )
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            normalized
        }
    }

    suspend fun switchProfile(profileId: String, authorization: ProfileChangeAuthorization? = null): ReaderProfilesSnapshot = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readSnapshotLocked()
            require(current.profiles.any { it.id == profileId }) { "Unknown profile id: $profileId" }
            if (current.activeProfileId == profileId) return@withLock current
            require(mayLeaveProfile(current.activeProfileId, authorization)) { "Parent authorization required" }
            val next = current.copy(activeProfileId = profileId)
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            next
        }
    }

    suspend fun createProfile(
        displayName: String,
        persona: ReaderPersona = ReaderPersona.Fox,
        authorization: ProfileChangeAuthorization? = null,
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
            require(mayLeaveProfile(current.activeProfileId, authorization)) { "Parent authorization required" }
            val next = current.copy(
                activeProfileId = created.id,
                profiles = current.profiles + created,
            )
            writeSnapshotLocked(next)
            _activeProfileIdFlow.value = next.activeProfileId
            created
        }
    }

    private fun mayLeaveProfile(profileId: String, authorization: ProfileChangeAuthorization?): Boolean =
        !familyPreferences.isEffectiveForProfile(profileId) ||
            authorization?.consume(profileId, familyPreferences) == true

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

    private fun readInitialActiveProfileId(): String = activeProfileIdOrUnresolved {
        decodeSnapshot().activeProfileId
    }

    private fun readSnapshotLocked(): ReaderProfilesSnapshot = try {
        val document = readDocument()
        val snapshot = decodeSnapshot(document, migrateMatchingGate = true)
        // Persist the canonical multi-profile shape even for a read. In
        // particular the editor's first read must durably migrate v1 (or a
        // genuinely new file) before a parent can choose specific profile IDs.
        if ("profiles" !in document) writeSnapshotLocked(snapshot)
        _activeProfileIdFlow.value = snapshot.activeProfileId
        snapshot
    } catch (e: Exception) {
        // Retain an unresolved identity on later failures too. Never turn
        // a corrupt profile document into an unrestricted default session.
        _activeProfileIdFlow.value = FamilyModePreferences.UNRESOLVED_PROFILE_ID
        throw e
    }

    private fun decodeSnapshot(
        doc: JsonObject = readDocument(),
        migrateMatchingGate: Boolean = false,
    ): ReaderProfilesSnapshot {
        val activeId = validatedActiveProfileId(doc)
        val gatedIds = familyPreferences.gatedProfileIds.get()
        // A legacy or missing document cannot establish which profile was
        // active after profile-specific gating. Recover the v1.8.48 lockout
        // only if the single recoverable ID is itself the sole gated ID.
        // The identity is still gated and nothing can become unrestricted.
        // A cold synchronous read remains unresolved until migration commits.
        // Do not persist an unrelated fallback while the gate is disabled:
        // a later re-enable could otherwise trust the wrong active identity.
        require(
            "profiles" in doc || gatedIds.isEmpty() ||
                (migrateMatchingGate && gatedIds == setOf(activeId)),
        ) { "Profile identity is unavailable" }
        if ("profiles" in doc) {
            val parsed = (doc.getValue("profiles") as JsonArray).map { (it as JsonObject).toProfile() }
            return ReaderProfilesSnapshot(activeProfileId = activeId, profiles = parsed)
        }
        // Valid legacy v1 single-profile or a genuinely new install.
        val legacy = doc.toProfile()
        return ReaderProfilesSnapshot(activeProfileId = activeId, profiles = listOf(legacy))
    }

    private fun writeSnapshotLocked(snapshot: ReaderProfilesSnapshot) {
        try {
            persistSnapshot(snapshot)
        } catch (e: Exception) {
            _activeProfileIdFlow.value = FamilyModePreferences.UNRESOLVED_PROFILE_ID
            throw e
        }
    }

    private fun persistSnapshot(snapshot: ReaderProfilesSnapshot) {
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

/** Do not guess the active identity when the profile document cannot be read. */
internal fun activeProfileIdOrUnresolved(read: () -> String): String =
    runCatching(read).getOrDefault(FamilyModePreferences.UNRESOLVED_PROFILE_ID)

/** Strict active identity parsing; legacy single-profile documents are supported. */
internal fun validatedActiveProfileId(doc: JsonObject): String {
    fun validId(value: JsonPrimitive?): String {
        val primitive = requireNotNull(value) { "Missing profile identity" }
        require(primitive.isString) { "Invalid profile identity" }
        val id = primitive.content
        require(id.isNotBlank() && id != FamilyModePreferences.UNRESOLVED_PROFILE_ID)
        return id
    }
    if ("profiles" !in doc) {
        require("activeProfileId" !in doc) { "Missing profile list" }
        return if ("id" in doc) {
            validId(doc["id"] as? JsonPrimitive)
        } else {
            ReaderProfile.DEFAULT_PROFILE_ID
        }
    }
    val profiles = doc["profiles"] as? JsonArray ?: error("Invalid profiles")
    val ids = profiles.map { row ->
        val profile = row as? JsonObject ?: error("Invalid profile")
        validId(profile["id"] as? JsonPrimitive)
    }
    require(ids.isNotEmpty() && ids.distinct().size == ids.size)
    val activeId = validId(doc["activeProfileId"] as? JsonPrimitive)
    require(activeId in ids) { "Unknown active profile" }
    return activeId
}
