package eu.kanade.tachiyomi.data.profile

import android.util.AtomicFile
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.family.FamilyModePreferences
import java.io.File
import java.io.IOException

class ReaderProfileMigrationTest {

    @TempDir
    lateinit var directory: File
    private val baseFile get() = File(directory, "reader_profile_v1.json")
    private val prefs = FamilyModePreferences(InMemoryPreferenceStore())

    @Test
    fun `legacy identity is persisted before selecting gated profile`() = runTest {
        baseFile.writeText("""{"displayName":"Reader","avatar":"book","totalXp":42,"future":"preserve"}""")
        prefs.enabled.set(true)
        val store = store()
        val profile = store.readAll().activeProfile
        val persistedBeforeGate = baseFile.readText()
        prefs.gatedProfileIds.set(setOf(profile.id))
        val reopened = store().readAll().activeProfile

        reopened shouldBe profile
        reopened.totalXp shouldBe 42L
        val saved = Json.parseToJsonElement(persistedBeforeGate) as JsonObject
        saved.containsKey("profiles") shouldBe true
        saved["future"].toString() shouldBe "\"preserve\""
        prefs.isEffectiveForProfile(reopened.id) shouldBe true
    }

    @Test
    fun `missing document is persisted before selecting gated profile`() = runTest {
        prefs.enabled.set(true)
        val profile = store().readAll().activeProfile
        val persistedBeforeGate = baseFile.exists()
        prefs.gatedProfileIds.set(setOf(profile.id))
        store().readAll().activeProfile shouldBe profile
        persistedBeforeGate shouldBe true
        prefs.isEffectiveForProfile(profile.id) shouldBe true
    }

    @Test
    fun `already locked legacy single gated identity can recover without ungating`() = runTest {
        baseFile.writeText("""{"displayName":"Reader","totalXp":42}""")
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf(ReaderProfile.DEFAULT_PROFILE_ID))
        val store = store()
        val profile = store.readAll().activeProfile
        profile.totalXp shouldBe 42L
        prefs.isEffectiveForProfile(profile.id) shouldBe true
        (Json.parseToJsonElement(baseFile.readText()) as JsonObject).containsKey("profiles") shouldBe true
    }

    @Test
    fun `already locked missing document with sole default gate stays gated`() = runTest {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf(ReaderProfile.DEFAULT_PROFILE_ID))
        val store = store()
        val profile = store.readAll().activeProfile
        prefs.isEffectiveForProfile(profile.id) shouldBe true
        baseFile.exists() shouldBe true
        store().readAll().activeProfile shouldBe profile
    }

    @Test
    fun `missing file with unrelated gated profile remains unresolved`() = runTest {
        prefs.enabled.set(true)
        prefs.gatedProfileIds.set(setOf("child"))
        val store = store()
        runCatching { store.readAll() }.isFailure shouldBe true
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        baseFile.exists() shouldBe false
    }

    @Test
    fun `malformed identity is never overwritten`() = runTest {
        baseFile.writeText("""{"profiles":[{"id":"child"}],"activeProfileId":"missing"}""")
        val original = baseFile.readText()
        prefs.enabled.set(true)
        val store = store()
        runCatching { store.readAll() }.isFailure shouldBe true
        store.activeProfileIdFlow.value shouldBe FamilyModePreferences.UNRESOLVED_PROFILE_ID
        baseFile.readText() shouldBe original
    }

    private fun store(): ReaderProfileStore {
        val staged = File(directory, "profile.staged")
        val file = mockk<AtomicFile> {
            every { baseFile } returns this@ReaderProfileMigrationTest.baseFile
            every { readFully() } answers { this@ReaderProfileMigrationTest.baseFile.readBytes() }
            every { startWrite() } answers { staged.outputStream() }
            every { finishWrite(any()) } answers {
                firstArg<java.io.FileOutputStream>().close()
                if (!staged.renameTo(this@ReaderProfileMigrationTest.baseFile)) throw IOException("commit failed")
            }
            every { failWrite(any()) } answers {
                firstArg<java.io.FileOutputStream>().close()
                staged.delete()
                Unit
            }
        }
        return ReaderProfileStore(file, File(directory, "avatars"), prefs)
    }
}
