package eu.kanade.tachiyomi.crash.recovery

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement

/**
 * The reader's last known position, persisted on page turn / chapter switch /
 * posture switch / onPause so a cold start after a crash can offer to resume
 * exactly where the reader died (Extension Track, Priority Anchor 1).
 *
 * [cleanExit] is the crash signal: the reader writes `false` while a session
 * is live and flips it to `true` on a clean pause/finish path. A cold start
 * that finds `false` knows the previous session did not end cleanly.
 *
 * [postureBucket] is coarse by design: the reader does not run a fold
 * tracker of its own, so the bucket is derived from the window size class
 * (see [ReaderPostureBucket]) — COVER_NARROW / INNER_SQUARE / TABLET_WIDE /
 * PHONE_STANDARD, or UNKNOWN when no size was known yet.
 *
 * Unknown JSON keys are carried in [unknownFields] and re-emitted on encode,
 * following the Sync Hardening H1 pattern ([eu.kanade.tachiyomi.data.sync.SyncFileCodec]),
 * so a field written by a newer build survives this build's round trips.
 */
@Serializable
data class ReaderSessionSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val mangaId: Long = -1L,
    val chapterId: Long = -1L,
    /** Zero-based page index within the chapter. */
    val pageIndex: Int = 0,
    /** Reading-mode / viewer identifier, e.g. the ReadingMode name or "WEBGPU" / "CLASSIC". */
    val viewerMode: String = "",
    val postureBucket: String = ReaderPostureBucket.UNKNOWN,
    val cleanExit: Boolean = true,
    val consecutiveWebGpuCrashes: Int = 0,
    /** Wall-clock UTC epoch millis of the last snapshot write. */
    val timestampUtc: Long = 0L,
    /** True when the most recent crash was attributed to the WebGPU viewer. */
    val lastCrashInWebGpu: Boolean = false,
    /** OS PID of the process that wrote this snapshot (0 when unavailable or written by an older build). */
    val processPid: Int = 0,
    @Transient
    val unknownFields: Map<String, JsonElement> = emptyMap(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/** Coarse posture buckets for the snapshot, derived from window size only. */
object ReaderPostureBucket {
    const val UNKNOWN = "UNKNOWN"
    const val COVER_NARROW = "COVER_NARROW"
    const val INNER_SQUARE = "INNER_SQUARE"
    const val TABLET_WIDE = "TABLET_WIDE"
    const val PHONE_STANDARD = "PHONE_STANDARD"

    /**
     * Pure size-class bucketing: a tall narrow window is a cover screen, a
     * near-square mid-size window is an unfolded foldable, a large window is
     * a tablet, everything else is a standard phone. No hinge/fold APIs —
     * the reader only has its window size, and the bucket is diagnostic
     * context, not a layout input.
     */
    fun fromWindowSize(widthDp: Int, heightDp: Int): String {
        if (widthDp <= 0 || heightDp <= 0) return UNKNOWN
        val ratio = widthDp.toFloat() / heightDp.toFloat()
        val smallest = minOf(widthDp, heightDp)
        return when {
            ratio <= 0.44f && smallest < 600 -> COVER_NARROW
            smallest >= 600 -> TABLET_WIDE
            ratio in 0.75f..1.33f && smallest >= 500 -> INNER_SQUARE
            else -> PHONE_STANDARD
        }
    }
}
