package eu.kanade.tachiyomi.data.backup

import android.net.Uri
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.source.service.SourceManager

@Inject
class BackupFileValidator(
    private val sourceManager: SourceManager,
    private val trackerManager: TrackerManager,
    private val backupDecoder: BackupDecoder,
) {

    /**
     * Checks for critical backup file data.
     *
     * Streams the backup via [BackupDecoder.inspect] instead of fully decoding it, so
     * validation no longer loads the whole backup into memory (ShinKu fix #40).
     *
     * @return List of missing sources or missing trackers.
     */
    suspend fun validate(uri: Uri): Results {
        val inspection = try {
            backupDecoder.inspect(uri)
        } catch (e: Exception) {
            throw IllegalStateException(e)
        }

        val sources = inspection.sources.associate { it.sourceId to it.name }
        val missingSources = sources
            .filterKeys { sourceManager.get(it) == null }
            .values.map {
                val id = it.toLongOrNull()
                if (id == null) {
                    it
                } else {
                    sourceManager.getOrStub(id).toString()
                }
            }
            .distinct()
            .sorted()

        val missingTrackers = inspection.trackerIds
            .mapNotNull { trackerManager.get(it.toLong()) }
            .filter { !it.isLoggedIn }
            .map { it.name }
            .sorted()

        return Results(missingSources, missingTrackers, inspection.summary)
    }

    data class Results(
        val missingSources: List<String>,
        val missingTrackers: List<String>,
        val contents: BackupContentsSummary? = null,
    )
}
