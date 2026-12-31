package tachiyomi.domain.ai

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.IOException
import java.time.YearMonth

class AiBudgetExceededException(message: String) : IOException(message)

/**
 * Enforces a sliding 60-second monotonic RPM window and a device-local monthly
 * spend cap (tracked in integer micro-cents: 1 cent = 1,000,000 micro-cents).
 * Checks fail closed BEFORE any outbound HTTP call is started.
 */
@Inject
@SingleIn(AppScope::class)
class AiBudgetTracker(
    private val aiPreferences: AiPreferences,
) {
    /** Test seam: injectable monotonic clock in milliseconds. */
    internal var monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000L }

    /** Test seam: injectable YYYY-MM month key for rollover verification. */
    internal var currentMonthKey: () -> String = { YearMonth.now().toString() }

    private val lock = Any()
    private val requestTimestamps = ArrayDeque<Long>()

    fun estimateCostMicroCents(
        provider: AiProviderId,
        inputChars: Int,
        estimatedOutputChars: Int = DEFAULT_ESTIMATED_OUTPUT_CHARS,
    ): Long {
        val inBlocks = ((inputChars.coerceAtLeast(1) + 999) / 1000).toLong()
        val outBlocks = ((estimatedOutputChars.coerceAtLeast(1) + 999) / 1000).toLong()
        return inBlocks * provider.approxInputMicroCentsPer1KChars +
            outBlocks * provider.approxOutputMicroCentsPer1KChars
    }

    fun checkAndReserve(estimatedCostMicroCents: Long): Result<Unit> = synchronized(lock) {
        rolloverMonthIfNeededLocked()

        val limitRpm = aiPreferences.rpmLimit.get().coerceIn(MIN_RPM, MAX_RPM)
        val now = monotonicMillis()
        val cutoff = now - WINDOW_MS
        while (requestTimestamps.isNotEmpty() && requestTimestamps.first() <= cutoff) {
            requestTimestamps.removeFirst()
        }
        if (requestTimestamps.size >= limitRpm) {
            return Result.failure(
                AiBudgetExceededException("AI rate limit reached ($limitRpm requests/minute). Try again shortly."),
            )
        }

        val capMicroCents = aiPreferences.monthlySpendCapCents.get().coerceAtLeast(0).toLong() * MICRO_CENTS_PER_CENT
        val currentSpent = aiPreferences.monthlySpentMicroCents.get().coerceAtLeast(0L)
        val safeEstimate = estimatedCostMicroCents.coerceAtLeast(0L)
        if (capMicroCents > 0L && currentSpent + safeEstimate > capMicroCents) {
            return Result.failure(
                AiBudgetExceededException(
                    "Monthly AI spend cap reached (\$${aiPreferences.monthlySpendCapCents.get() / 100}). " +
                        "Reset or adjust the cap in Settings → AI.",
                ),
            )
        }

        requestTimestamps.addLast(now)
        aiPreferences.monthlySpentMicroCents.set(currentSpent + safeEstimate)
        return Result.success(Unit)
    }

    fun refundReservation(estimatedCostMicroCents: Long) = synchronized(lock) {
        rolloverMonthIfNeededLocked()
        val currentSpent = aiPreferences.monthlySpentMicroCents.get().coerceAtLeast(0L)
        val updated = (currentSpent - estimatedCostMicroCents.coerceAtLeast(0L)).coerceAtLeast(0L)
        aiPreferences.monthlySpentMicroCents.set(updated)
    }

    fun recordActualCost(deltaMicroCents: Long) = synchronized(lock) {
        rolloverMonthIfNeededLocked()
        val currentSpent = aiPreferences.monthlySpentMicroCents.get().coerceAtLeast(0L)
        val updated = (currentSpent + deltaMicroCents).coerceAtLeast(0L)
        aiPreferences.monthlySpentMicroCents.set(updated)
    }

    fun currentMonthlySpendCents(): Long = synchronized(lock) {
        rolloverMonthIfNeededLocked()
        aiPreferences.monthlySpentMicroCents.get().coerceAtLeast(0L) / MICRO_CENTS_PER_CENT
    }

    fun resetMonthlySpend() = synchronized(lock) {
        aiPreferences.spendMonthKey.set(currentMonthKey())
        aiPreferences.monthlySpentMicroCents.set(0L)
        requestTimestamps.clear()
    }

    private fun rolloverMonthIfNeededLocked() {
        val month = currentMonthKey()
        if (aiPreferences.spendMonthKey.get() != month) {
            aiPreferences.spendMonthKey.set(month)
            aiPreferences.monthlySpentMicroCents.set(0L)
        }
    }

    companion object {
        const val MICRO_CENTS_PER_CENT = 1_000_000L
        private const val WINDOW_MS = 60_000L
        private const val MIN_RPM = 1
        private const val MAX_RPM = 60
        private const val DEFAULT_ESTIMATED_OUTPUT_CHARS = 800
    }
}
