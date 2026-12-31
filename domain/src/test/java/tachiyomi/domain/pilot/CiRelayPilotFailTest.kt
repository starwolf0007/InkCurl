package tachiyomi.domain.pilot

import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class CiRelayPilotFailTest {
    @Test
    fun `deliberate failure for ci-relay live pilot`() {
        fail("ci-relay pilot: deliberate unit-test failure; do not merge")
    }
}
