package eu.kanade.tachiyomi.data.track.anilist

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class AnilistOAuthStateTest {
    private val clock = TestTimeSource()
    private val state = AnilistOAuthState(clock)

    @Test
    fun `only a matching pending state is accepted and it works once`() {
        state.consume("unsolicited") shouldBe false
        val pending = state.begin()
        state.consume(null) shouldBe false
        state.consume("unrelated") shouldBe false
        state.consume(pending) shouldBe true
        state.consume(pending) shouldBe false
    }

    @Test
    fun `starting a new login invalidates the old one`() {
        val first = state.begin()
        val second = state.begin()

        state.consume(first) shouldBe false
        state.consume(second) shouldBe true
    }

    @Test
    fun `expired and cleared states are rejected`() {
        val expired = state.begin()
        clock += 10.minutes
        state.consume(expired) shouldBe false

        val cleared = state.begin()
        state.clear()
        state.consume(cleared) shouldBe false
    }
}
