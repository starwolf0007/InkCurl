package mihon.baselineprofile

import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/**
 * Wall-clock time from tapping Start/Resume until the reader is ready.
 *
 * Macrobenchmark's [androidx.benchmark.macro.StartupTimingMetric] covers
 * process/activity launch, not in-app chapter open. These samples are written
 * next to the Macrobenchmark JSON so a before/after comparison can include
 * time-to-first-page without adding traces to the shipped app.
 */
internal object ChapterOpenTiming {
    private const val TAG = "InkCurlReaderPerf"
    private val samplesMs = mutableListOf<Long>()

    fun record(label: String, elapsedMs: Long) {
        samplesMs += elapsedMs
        Log.i(TAG, "$label timeToFirstPageMs=$elapsedMs")
        writeSidecar(label)
    }

    fun measure(label: String, block: () -> Boolean): Boolean {
        val start = SystemClock.elapsedRealtime()
        val ok = block()
        val elapsed = SystemClock.elapsedRealtime() - start
        if (ok) {
            record(label, elapsed)
        } else {
            Log.w(TAG, "$label failed after ${elapsed}ms")
        }
        return ok
    }

    private fun writeSidecar(label: String) {
        val dirPath = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?: return
        val dir = File(dirPath)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "chapter-open-timing.json")
        val body = buildString {
            append("{\n")
            append("  \"label\": \"").append(label).append("\",\n")
            append("  \"unit\": \"ms\",\n")
            append("  \"note\": \"UiAutomator wall clock from Start/Resume to reader ready; not a Macrobenchmark StartupTimingMetric\",\n")
            append("  \"samplesMs\": [")
            append(samplesMs.joinToString(", "))
            append("]\n")
            append("}\n")
        }
        file.writeText(body)
    }
}
