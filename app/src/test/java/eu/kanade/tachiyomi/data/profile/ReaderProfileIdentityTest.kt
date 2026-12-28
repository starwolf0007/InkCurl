package eu.kanade.tachiyomi.data.profile

import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import tachiyomi.domain.family.FamilyModePreferences

class ReaderProfileIdentityTest {
    private fun resolve(text: String): String = activeProfileIdOrUnresolved {
        validatedActiveProfileId(Json.parseToJsonElement(text) as JsonObject)
    }

    @Test
    fun `unreadable or malformed profile stays unresolved`() {
        activeProfileIdOrUnresolved { throw java.io.IOException("unreadable") } shouldBe
            FamilyModePreferences.UNRESOLVED_PROFILE_ID
        resolve("{") shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        resolve("""{"profiles":[],"activeProfileId":"default"}""") shouldBe
            FamilyModePreferences.UNRESOLVED_PROFILE_ID
        resolve("""{"profiles":[{"id":"child"}],"activeProfileId":"missing"}""") shouldBe
            FamilyModePreferences.UNRESOLVED_PROFILE_ID
    }

    @Test
    fun `known default and selected child are valid identities`() {
        resolve("{}") shouldBe ReaderProfile.DEFAULT_PROFILE_ID
        resolve("""{"displayName":"Reader","avatar":"book"}""") shouldBe ReaderProfile.DEFAULT_PROFILE_ID
        resolve("""{"profiles":[{"id":"default"},{"id":"child"}],"activeProfileId":"child"}""") shouldBe "child"
    }
}
