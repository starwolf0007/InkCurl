package eu.kanade.tachiyomi.ui.reader.ai

import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import eu.kanade.tachiyomi.source.model.Page
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.ai.AiPreferences
import java.io.File

class SafeReaderPageDecoderAndGuardsTest {

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("Could not locate InkCurl repo root from ${System.getProperty("user.dir")}")
    }

    @Test
    fun `computeInSampleSize returns bounded power of two`() {
        SafeReaderPageDecoder.computeInSampleSize(800, 1200, maxPixels = 2_000_000) shouldBe 1
        SafeReaderPageDecoder.computeInSampleSize(3000, 4000, maxPixels = 2_000_000) shouldBe 4
        SafeReaderPageDecoder.computeInSampleSize(12000, 12000, maxPixels = 1_000_000) shouldBe 16
        SafeReaderPageDecoder.computeInSampleSize(0, 100) shouldBe 1
    }

    @Test
    fun `computeScaledDimensions preserves aspect ratio within max side`() {
        SafeReaderPageDecoder.computeScaledDimensions(800, 1000, 1280) shouldBe (800 to 1000)
        SafeReaderPageDecoder.computeScaledDimensions(2560, 1280, 1280) shouldBe (1280 to 640)
        SafeReaderPageDecoder.computeScaledDimensions(1000, 2000, 1000) shouldBe (500 to 1000)
    }

    @Test
    fun `awaitPageTerminalState resolves Ready Error and times out when stalled`() = runTest {
        val readyFlow = MutableStateFlow<Page.State>(Page.State.Queue)
        val waiter = launch {
            SafeReaderPageDecoder.awaitPageTerminalState(readyFlow, timeoutMs = 5_000L) shouldBe Page.State.Ready
        }
        readyFlow.value = Page.State.Ready
        waiter.join()

        val errorState = Page.State.Error(IllegalStateException("network boom"))
        val errFlow = MutableStateFlow<Page.State>(errorState)
        SafeReaderPageDecoder.awaitPageTerminalState(errFlow, timeoutMs = 5_000L) shouldBe errorState

        val stalled = MutableStateFlow<Page.State>(Page.State.LoadPage)
        assertThrows(TimeoutCancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                SafeReaderPageDecoder.awaitPageTerminalState(stalled, timeoutMs = 80L)
            }
        }
    }

    @Test
    fun `AiPreferences defaults all new AI features OFF and marks device-local keys as appState`() {
        val prefs = AiPreferences(InMemoryPreferenceStore())
        prefs.aiEnabled.get() shouldBe false
        prefs.recapEnabled.get() shouldBe false
        prefs.smartPanelZoomEnabled.get() shouldBe false
        prefs.translationEnabled.get() shouldBe false
        prefs.cloudImageUploadConsent.get() shouldBe false
        prefs.translationWifiOnly.get() shouldBe true

        assertTrue(Preference.isAppState(prefs.cloudImageUploadConsent.key()))
        assertTrue(Preference.isAppState(prefs.translationWifiOnly.key()))
        assertTrue(Preference.isAppState(prefs.rpmLimit.key()))
        assertTrue(Preference.isAppState(prefs.monthlySpendCapCents.key()))
        assertTrue(Preference.isAppState(prefs.spendMonthKey.key()))
        assertTrue(Preference.isAppState(prefs.monthlySpentMicroCents.key()))
    }

    @Test
    fun `static FOSS guard finds zero proprietary AI SDK imports in domain and app main`() {
        val root = findRepoRoot()
        val forbiddenPrefixes = listOf(
            "import " + "com.google.mlkit.",
            "import " + "com.google.firebase.ai.",
            "import " + "com.google.android.gms.",
            "import " + "com.google.android.apps.aicore.",
        )
        val scanRoots = listOf(File(root, "domain/src/main"), File(root, "app/src/main"))
        val hits = mutableListOf<String>()
        scanRoots.forEach { base ->
            base.walkTopDown().filter { it.extension == "kt" }.forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trimStart()
                    if (forbiddenPrefixes.any { trimmed.startsWith(it) }) {
                        hits += "${file.relativeTo(root)}:${idx + 1}: $trimmed"
                    }
                }
            }
        }
        hits shouldBe emptyList()
    }

    @Test
    fun `static AI guard finds zero blur calls hardcoded hex colors or idle WorkManager backoff`() {
        val root = findRepoRoot()
        val aiFiles = listOf(
            "app/src/main/java/eu/kanade/presentation/ai",
            "app/src/main/java/eu/kanade/presentation/reader/ai",
            "app/src/main/java/eu/kanade/presentation/more/settings/widget/AiConnectionStatusCard.kt",
            "app/src/main/java/eu/kanade/presentation/more/settings/screen/SettingsAiScreen.kt",
            "app/src/main/java/eu/kanade/tachiyomi/data/ai",
            "app/src/main/java/eu/kanade/tachiyomi/ui/reader/ai",
            "domain/src/main/java/tachiyomi/domain/ai",
        ).map { File(root, it) }
            .flatMap { target ->
                if (target.isDirectory) target.walkTopDown().filter { it.extension == "kt" }.toList()
                else listOf(target)
            }

        val violations = mutableListOf<String>()
        aiFiles.forEach { file ->
            val lines = file.readLines()
            val text = lines.joinToString("\n")
            lines.forEachIndexed { idx, line ->
                val codeOnly = line.substringBefore("//").trim()
                if (codeOnly.startsWith("*") || codeOnly.startsWith("/*")) return@forEachIndexed
                if (codeOnly.contains("Modifier.blur(")) {
                    violations += "${file.relativeTo(root)}:${idx + 1}: Modifier.blur"
                }
                if (codeOnly.contains("Color(0x")) {
                    violations += "${file.relativeTo(root)}:${idx + 1}: hardcoded Color(0x"
                }
            }
            if (text.contains("setRequiresDeviceIdle") && text.contains("setBackoffCriteria")) {
                violations += "${file.relativeTo(root)}: WorkManager idle+backoff combination"
            }
        }
        violations shouldBe emptyList()
    }
}
