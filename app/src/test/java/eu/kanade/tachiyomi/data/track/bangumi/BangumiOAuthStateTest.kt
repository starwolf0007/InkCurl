package eu.kanade.tachiyomi.data.track.bangumi

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BangumiOAuthStateTest {
    private var now = 0L
    private val state = BangumiOAuthState { now }

    @Test
    fun `unsolicited callbacks cannot be consumed`() {
        assertFalse(state.consume("unsolicited"))
    }

    @Test
    fun `missing and incorrect state leave the pending login usable once`() {
        val issued = state.start()

        assertFalse(state.consume(null))
        assertFalse(state.consume("incorrect"))
        assertTrue(state.consume(issued))
        assertFalse(state.consume(issued))
    }

    @Test
    fun `starting a new login invalidates the previous state`() {
        val previous = state.start()
        val current = state.start()

        assertFalse(state.consume(previous))
        assertTrue(state.consume(current))
    }

    @Test
    fun `expired state is rejected`() {
        val issued = state.start()
        now += 10 * 60 * 1000L

        assertFalse(state.consume(issued))
    }

    @Test
    fun `clearing state invalidates the pending login`() {
        val issued = state.start()
        state.clear()

        assertFalse(state.consume(issued))
    }
}
