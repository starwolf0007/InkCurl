package eu.kanade.tachiyomi.data.profile

import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.family.FamilyModePreferences

class ProfileChangeAuthorizationTest {

    @Test
    fun `pin proof is scoped to the profile and consumed once`() {
        val preferences = mockk<FamilyModePreferences> {
            every { mayLeaveProfile("child", "1234", false) } returns true
        }
        val proof = ProfileChangeAuthorization.pin("child", "1234")
        assertFalse(proof.consume("other-child", preferences))
        assertTrue(proof.consume("child", preferences))
        assertFalse(proof.consume("child", preferences))
    }

    @Test
    fun `pin changed before store write rejects stale proof`() {
        val preferences = mockk<FamilyModePreferences> {
            every { mayLeaveProfile("child", "1234", false) } returns false
        }
        val proof = ProfileChangeAuthorization.pin("child", "1234")
        assertFalse(proof.consume("child", preferences))
        every { preferences.mayLeaveProfile("child", "1234", false) } returns true
        assertFalse(proof.consume("child", preferences))
    }
}
