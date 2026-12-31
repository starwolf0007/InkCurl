package eu.kanade.tachiyomi.data.sync

/**
 * Reads and writes this device's [SyncPublishedState] — the record of what
 * it last published to the sync file, which is what authorizes it to mint
 * tombstones for things that have since disappeared locally.
 *
 * Implementations never throw: a lost or corrupt record reads as empty
 * (the additive "first sync" state), and a failed write is simply retried
 * implicitly by the next pass re-deriving state.
 *
 * Profile-scoped overloads default to the legacy single-profile methods so
 * existing test fakes remain source-compatible while [FileSyncPublishedStore]
 * isolates each reader profile into its own published-state file.
 */
interface SyncPublishedStore {

    suspend fun load(): SyncPublishedState

    suspend fun save(state: SyncPublishedState)

    suspend fun clear()

    suspend fun load(profileId: String): SyncPublishedState = load()

    suspend fun save(state: SyncPublishedState, profileId: String) = save(state)

    suspend fun clear(profileId: String) = clear()
}
