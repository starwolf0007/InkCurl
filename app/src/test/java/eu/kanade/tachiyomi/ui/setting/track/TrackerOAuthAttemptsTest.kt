package eu.kanade.tachiyomi.ui.setting.track

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TrackerOAuthAttemptsTest {
    private var now = 0L
    private val attempts = TrackerOAuthAttempts { now }

    @Test
    fun `unsolicited callbacks are rejected`() {
        attempts.consume(OAuthTracker.ANILIST, null) shouldBe false
        attempts.consume(OAuthTracker.BANGUMI, "unexpected") shouldBe false
    }

    @Test
    fun `only the matching provider and state can consume an attempt once`() {
        val bangumi = attempts.start(OAuthTracker.BANGUMI)
        val shikimori = attempts.start(OAuthTracker.SHIKIMORI)

        attempts.consume(OAuthTracker.SHIKIMORI, bangumi) shouldBe false
        attempts.consume(OAuthTracker.BANGUMI, null) shouldBe false
        attempts.consume(OAuthTracker.BANGUMI, bangumi) shouldBe true
        attempts.consume(OAuthTracker.BANGUMI, bangumi) shouldBe false
        attempts.consume(OAuthTracker.SHIKIMORI, shikimori) shouldBe true
    }

    @Test
    fun `a new attempt replaces only the previous attempt for that provider`() {
        val first = attempts.start(OAuthTracker.ANILIST)
        val other = attempts.start(OAuthTracker.BANGUMI)
        val latest = attempts.start(OAuthTracker.ANILIST)

        attempts.consume(OAuthTracker.ANILIST, first) shouldBe false
        attempts.consume(OAuthTracker.ANILIST, latest) shouldBe true
        attempts.consume(OAuthTracker.BANGUMI, other) shouldBe true
    }

    @Test
    fun `an expired state cannot be consumed`() {
        val state = attempts.start(OAuthTracker.ANILIST)
        now += 10 * 60 * 1000

        attempts.consume(OAuthTracker.ANILIST, state) shouldBe false
    }
}
