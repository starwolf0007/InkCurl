package eu.kanade.tachiyomi.ui.reader.loader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * One tracked job per page, including explicit retries. A cancelled job may
 * still be unwinding its cache/network work; keep the per-index execution
 * mutex until the loader is recycled, so a replacement cannot overlap it.
 * Slots are bounded by the visited page indices of this chapter.
 */
internal class PageDownloadJobs(private val scope: CoroutineScope) {
    private class Slot {
        val execution = Mutex()
        var job: Job? = null
        var forced = false
    }

    private val slots = ConcurrentHashMap<Int, Slot>()

    fun launchOnce(pageIndex: Int, eligible: () -> Boolean, load: suspend () -> Unit): Job? =
        schedule(pageIndex, force = false, eligible = eligible, load = load)

    fun retry(pageIndex: Int, load: suspend () -> Unit): Job? =
        schedule(pageIndex, force = true, eligible = { true }, load = load)

    private fun schedule(
        pageIndex: Int,
        force: Boolean,
        eligible: () -> Boolean,
        load: suspend () -> Unit,
    ): Job? {
        val slot = slots.computeIfAbsent(pageIndex) { Slot() }
        return synchronized(slot) {
            val previous = slot.job
            val active = previous?.takeUnless { it.isCancelled || it.isCompleted }
            // Ordinary demand joins the active job; repeated retry taps also
            // join an already-forced job rather than repeating the download.
            if (active != null && (!force || slot.forced)) return@synchronized active
            if (!force && previous == null && !slot.execution.isLocked && !eligible()) return@synchronized null

            val job = scope.launch(start = CoroutineStart.LAZY) {
                slot.execution.withLock {
                    // Recheck after a cancelled predecessor has finished.
                    if (force || eligible()) load()
                }
            }
            slot.job = job
            slot.forced = force
            job.invokeOnCompletion {
                synchronized(slot) {
                    if (slot.job === job) slot.job = null
                }
            }
            previous?.cancel()
            job.start()
            job
        }
    }

    fun cancelOutside(keep: Set<Int>) {
        slots.forEach { (index, slot) ->
            if (index !in keep) synchronized(slot) { slot.job?.cancel() }
        }
    }

    /** Called only after the loader's scope is cancelled. */
    fun clear() = slots.clear()
}
