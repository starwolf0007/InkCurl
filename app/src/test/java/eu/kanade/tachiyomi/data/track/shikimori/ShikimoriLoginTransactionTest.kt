package eu.kanade.tachiyomi.data.track.shikimori

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class ShikimoriLoginTransactionTest {
    @Test
    fun onlyMatchingPendingStateCanBeUsedOnce() {
        val transaction = ShikimoriLoginTransaction()
        assertNull(transaction.consume("unsolicited"))

        val state = transaction.begin()
        assertNull(transaction.consume(null))
        assertNull(transaction.consume("wrong"))

        val attempt = checkNotNull(transaction.consume(state))
        assertNull(transaction.consume(state))
        var writes = 0
        transaction.commit(attempt) { writes++ }
        transaction.commit(attempt) { writes++ }
        assertEquals(1, writes)
    }

    @Test
    fun expiredStateCannotBeUsed() {
        val clock = TestTimeSource()
        val transaction = ShikimoriLoginTransaction(clock)
        val state = transaction.begin()
        clock += 30.minutes
        assertNull(transaction.consume(state))
    }

    @Test
    fun startingAgainOrLoggingOutDiscardsEarlierAttempt() {
        val transaction = ShikimoriLoginTransaction()
        val originalState = transaction.begin()
        val originalAttempt = checkNotNull(transaction.consume(originalState))

        val newState = transaction.begin()
        assertNotEquals(originalState, newState)
        assertNull(transaction.consume(originalState))
        val newAttempt = checkNotNull(transaction.consume(newState))

        var writes = 0
        transaction.commit(originalAttempt) { writes++ }
        transaction.clear()
        transaction.commit(newAttempt) { writes++ }
        assertEquals(0, writes)
    }
}
