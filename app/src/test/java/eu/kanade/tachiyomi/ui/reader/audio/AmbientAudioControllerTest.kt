package eu.kanade.tachiyomi.ui.reader.audio

import eu.kanade.presentation.reader.audio.readerSoundscapes
import eu.kanade.presentation.reader.audio.withheldRecordingSoundscapeIds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalCoroutinesApi::class)
class AmbientAudioControllerTest {

    private class FakePlayerBackend : AmbientPlayerBackend {
        override var isPlaying: Boolean = false
        override var isIdle: Boolean = true
        var lastUri: String? = null
        var lastLooping: Boolean = false
        var currentVolume: Float = 0f
        val volumeHistory = mutableListOf<Float>()
        var prepareCount: Int = 0
        var pauseCount: Int = 0
        var resumeCount: Int = 0
        var stopAndReleaseCount: Int = 0

        override fun prepareAndPlay(uriString: String, looping: Boolean, initialVolume: Float) {
            prepareCount += 1
            lastUri = uriString
            lastLooping = looping
            isIdle = false
            currentVolume = initialVolume
            volumeHistory.add(initialVolume)
        }

        override fun pause() {
            pauseCount += 1
            isPlaying = false
        }

        override fun resume() {
            resumeCount += 1
        }

        override fun setVolume(volume: Float) {
            currentVolume = volume
            volumeHistory.add(volume)
        }

        override fun stopAndRelease() {
            stopAndReleaseCount += 1
            isPlaying = false
            isIdle = true
        }
    }

    private class FakeAudioFocusBackend(var grantOnRequest: Boolean = true) : AudioFocusBackend {
        var requestCount: Int = 0
        var abandonCount: Int = 0

        override fun requestFocus(): Boolean {
            requestCount += 1
            return grantOnRequest
        }

        override fun abandonFocus() {
            abandonCount += 1
        }
    }

    private class FakeRouteNoisyBackend : RouteNoisyBackend {
        var registerCount: Int = 0
        var unregisterCount: Int = 0
        var isRegistered: Boolean = false

        override fun register() {
            registerCount += 1
            isRegistered = true
        }

        override fun unregister() {
            unregisterCount += 1
            isRegistered = false
        }
    }

    private fun TestScope.newFixture(
        initialVolume: Float = 0.8f,
        nowMs: () -> Long = { 1_000_000L },
    ): Triple<AmbientAudioController, FakePlayerBackend, Pair<FakeAudioFocusBackend, FakeRouteNoisyBackend>> {
        val player = FakePlayerBackend()
        val focus = FakeAudioFocusBackend()
        val noisy = FakeRouteNoisyBackend()
        val controller = AmbientAudioController(
            scope = this,
            playerBackend = player,
            audioFocus = focus,
            routeNoisy = noisy,
            initialVolume = initialVolume,
            nowEpochMs = nowMs,
        )
        return Triple(controller, player, focus to noisy)
    }

    private fun startPlaying(
        controller: AmbientAudioController,
        player: FakePlayerBackend,
        id: String = "gentle_rain",
        asset: String = "gentle_rain.wav",
    ) {
        controller.selectAndPlay(id, asset, triggeredByUserGesture = true)
        player.isPlaying = true
        controller.onIsPlayingChanged(true)
    }

    @Test
    fun selectAndPlay_requiresUserGesture() = runTest {
        val (controller, player, backends) = newFixture()
        controller.selectAndPlay("gentle_rain", "gentle_rain.wav", triggeredByUserGesture = false)
        advanceUntilIdle()

        assertEquals("off", controller.state.value.activeSoundscapeId)
        assertEquals(0, player.prepareCount)
        assertEquals(0, backends.first.requestCount)
        assertFalse(backends.second.isRegistered)
    }

    @Test
    fun selectAndPlay_preparesLoopsAndFadesInSmoothly() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.8f)
        controller.selectAndPlay("gentle_rain", "gentle_rain.wav", triggeredByUserGesture = true)
        runCurrent()

        assertEquals("gentle_rain", controller.state.value.activeSoundscapeId)
        assertEquals("asset:///audio/gentle_rain.wav", player.lastUri)
        assertTrue(player.lastLooping)
        assertFalse(controller.state.value.isPlaying, "isPlaying must wait for backend callback")

        player.isPlaying = true
        controller.onIsPlayingChanged(true)
        assertTrue(controller.state.value.isPlaying)

        advanceUntilIdle()
        assertTrue(player.volumeHistory.size > 10, "fade-in should have multiple smooth steps")
        assertEquals(0f, player.volumeHistory.first(), 0.001f)
        assertEquals(0.8f, player.currentVolume, 0.001f)
        for (i in 1 until player.volumeHistory.size) {
            assertTrue(
                player.volumeHistory[i] >= player.volumeHistory[i - 1] - 0.0001f,
                "fade-in should be monotonic: ${player.volumeHistory[i - 1]} -> ${player.volumeHistory[i]}",
            )
        }
    }

    @Test
    fun selectAndPlay_sameActiveTrackWhenPlaying_isNoOp() = runTest {
        val (controller, player, _) = newFixture()
        startPlaying(controller, player, "gentle_rain", "gentle_rain.wav")
        advanceUntilIdle()
        assertEquals(1, player.prepareCount)

        controller.selectAndPlay("gentle_rain", "gentle_rain.wav", triggeredByUserGesture = true)
        advanceUntilIdle()
        assertEquals(1, player.prepareCount)
    }

    @Test
    fun switchTrack_fadesOutSwapsAndFadesIn() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.6f)
        startPlaying(controller, player, "gentle_rain", "gentle_rain.wav")
        advanceUntilIdle()
        player.volumeHistory.clear()

        controller.selectAndPlay("fireplace", "fireplace.wav", triggeredByUserGesture = true)
        runCurrent()
        assertEquals("asset:///audio/gentle_rain.wav", player.lastUri)
        assertTrue(player.currentVolume < 0.6f)

        advanceTimeBy(AmbientAudioController.SWITCH_FADE_OUT_MS + 32L)
        runCurrent()
        assertEquals("fireplace", controller.state.value.activeSoundscapeId)
        assertEquals("asset:///audio/fireplace.wav", player.lastUri)
        assertEquals(2, player.prepareCount)

        advanceUntilIdle()
        assertEquals(0.6f, player.currentVolume, 0.001f)
    }

    @Test
    fun setVolume_respectsActiveDuckAndFade() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.8f)
        startPlaying(controller, player)
        advanceUntilIdle()
        assertEquals(0.8f, player.currentVolume, 0.001f)

        controller.onAudioFocusLossTransientCanDuck()
        advanceUntilIdle()
        assertEquals(0.20f, player.currentVolume, 0.005f)

        controller.setVolume(0.4f)
        assertEquals(0.10f, player.currentVolume, 0.005f)

        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertEquals(0.4f, player.currentVolume, 0.005f)
    }

    @Test
    fun audioFocusDuck_andGain_fadeSmoothlyWithoutClobberingSlider() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 1.0f)
        startPlaying(controller, player)
        advanceUntilIdle()
        player.volumeHistory.clear()

        controller.onAudioFocusLossTransientCanDuck()
        advanceUntilIdle()
        assertTrue(player.volumeHistory.size >= 5, "duck down should animate over multiple steps")
        assertEquals(AmbientAudioController.DUCK_TARGET_FACTOR, player.currentVolume, 0.005f)

        player.volumeHistory.clear()
        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertTrue(player.volumeHistory.size >= 5, "duck up should animate over multiple steps")
        assertEquals(1.0f, player.currentVolume, 0.005f)
    }

    @Test
    fun audioFocusLossTransient_pausesPreservesId_andGainResumes() = runTest {
        val (controller, player, backends) = newFixture()
        startPlaying(controller, player, "ocean_waves", "ocean_waves.wav")
        advanceUntilIdle()

        controller.onAudioFocusLossTransient()
        assertEquals("ocean_waves", controller.state.value.activeSoundscapeId)
        assertTrue(controller.state.value.pausedByAudioFocus)
        assertFalse(controller.state.value.isPlaying)
        assertEquals(1, player.pauseCount)
        assertFalse(player.isIdle)

        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertEquals(1, player.resumeCount)
        assertFalse(controller.state.value.pausedByAudioFocus)
        assertEquals(1, backends.first.requestCount)
    }

    @Test
    fun audioFocusLoss_releasesPlayerPreservesId_andTogglePlayPauseResumes() = runTest {
        val (controller, player, backends) = newFixture()
        startPlaying(controller, player, "mountain_wind", "mountain_wind.wav")
        advanceUntilIdle()
        assertEquals(1, backends.first.requestCount)

        controller.onAudioFocusLoss()
        assertEquals("mountain_wind", controller.state.value.activeSoundscapeId)
        assertTrue(controller.state.value.pausedByAudioFocus)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(player.isIdle)
        assertEquals(1, player.stopAndReleaseCount)

        controller.togglePlayPause(triggeredByUserGesture = true)
        advanceUntilIdle()
        assertEquals(2, backends.first.requestCount)
        assertEquals(2, player.prepareCount)
        assertEquals("asset:///audio/mountain_wind.wav", player.lastUri)
        assertFalse(controller.state.value.pausedByAudioFocus)
    }

    @Test
    fun onAppBackgrounded_releasesPlayerPreservesId_andStopsSleepTimer() = runTest {
        val (controller, player, backends) = newFixture()
        startPlaying(controller, player, "bamboo_forest", "bamboo_forest.wav")
        advanceUntilIdle()
        controller.setSleepTimerMinutes(15)
        assertNotNull(controller.state.value.sleepTimerEndsAtEpochMs)

        controller.onAppBackgrounded(keepPlayingInBackground = false)
        assertEquals("bamboo_forest", controller.state.value.activeSoundscapeId)
        assertFalse(controller.state.value.isPlaying)
        assertNull(controller.state.value.sleepTimerEndsAtEpochMs)
        assertTrue(player.isIdle)
        assertFalse(backends.second.isRegistered)
    }

    @Test
    fun routeDisconnect_pausesAndSetsFlag_andTogglePlayPauseClearsFlagAndResumes() = runTest {
        val (controller, player, backends) = newFixture()
        startPlaying(controller, player, "japanese_countryside", "japanese_countryside.wav")
        advanceUntilIdle()

        controller.onRouteDisconnect()
        assertEquals("japanese_countryside", controller.state.value.activeSoundscapeId)
        assertTrue(controller.state.value.pausedByRouteDisconnect)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(player.isIdle)
        assertFalse(backends.second.isRegistered)

        controller.togglePlayPause(triggeredByUserGesture = true)
        advanceUntilIdle()
        assertFalse(controller.state.value.pausedByRouteDisconnect)
        assertEquals(2, player.prepareCount)
        assertTrue(backends.second.isRegistered)
    }

    @Test
    fun stopAndFadeOut_fadesToZeroReleasesAndResetsActiveIdToOff() = runTest {
        val (controller, player, backends) = newFixture(initialVolume = 0.7f)
        startPlaying(controller, player, "lofi_instrumental", "lofi_instrumental.wav")
        advanceUntilIdle()
        player.volumeHistory.clear()

        controller.stopAndFadeOut(durationMs = 320L)
        advanceUntilIdle()

        assertEquals("off", controller.state.value.activeSoundscapeId)
        assertFalse(controller.state.value.isPlaying)
        assertTrue(player.isIdle)
        assertEquals(0f, player.currentVolume, 0.005f)
        assertTrue(player.volumeHistory.size >= 10)
        assertEquals(1, backends.first.abandonCount)
        assertFalse(backends.second.isRegistered)
    }

    @Test
    fun sleepTimer_doesNotEmitPerSecond_andFadesOutOnExpiry() = runTest {
        val (controller, player, _) = newFixture(nowMs = { 5_000L })
        startPlaying(controller, player, "space_ambience", "space_ambience.wav")
        advanceUntilIdle()

        var emissions = 0
        val collectJob = backgroundScope.launch {
            controller.state.collect { emissions += 1 }
        }
        runCurrent()
        val beforeTimer = emissions

        controller.setSleepTimerMinutes(1)
        runCurrent()
        assertEquals(65_000L, controller.state.value.sleepTimerEndsAtEpochMs)
        val afterStart = emissions
        assertEquals(1, afterStart - beforeTimer, "Setting sleep timer should emit once")

        advanceTimeBy(59_000L)
        runCurrent()
        assertEquals(afterStart, emissions, "Sleep timer must NOT emit every second")
        assertEquals("space_ambience", controller.state.value.activeSoundscapeId)

        advanceTimeBy(1_000L + AmbientAudioController.SLEEP_FADE_OUT_MS + 500L)
        runCurrent()
        assertEquals("off", controller.state.value.activeSoundscapeId)
        assertNull(controller.state.value.sleepTimerEndsAtEpochMs)
        assertTrue(player.isIdle)
        collectJob.cancel()
    }

    @Test
    fun sleepTimer_cancelledOnManualStopOrBackground() = runTest {
        val (controller, player, _) = newFixture()
        startPlaying(controller, player, "lofi_instrumental", "lofi_instrumental.wav")
        advanceUntilIdle()

        controller.setSleepTimerMinutes(15)
        assertNotNull(controller.state.value.sleepTimerEndsAtEpochMs)
        controller.stopAndFadeOut(durationMs = 0L)
        advanceUntilIdle()
        assertNull(controller.state.value.sleepTimerEndsAtEpochMs)

        startPlaying(controller, player, "thunderstorm", "thunderstorm.wav")
        advanceTimeBy(15 * 60_000L + 5_000L)
        runCurrent()
        assertEquals("thunderstorm", controller.state.value.activeSoundscapeId)
    }

    @Test
    fun close_cancelsJobsReleasesPlayerAndUnregistersNoisyReceiver() = runTest {
        val (controller, player, backends) = newFixture()
        startPlaying(controller, player, "cyberpunk_city", "cyberpunk_city.wav")
        controller.setSleepTimerMinutes(15)
        runCurrent()

        controller.close()
        assertEquals(1, player.stopAndReleaseCount)
        assertEquals(1, backends.first.abandonCount)
        assertEquals(1, backends.second.unregisterCount)
        assertFalse(backends.second.isRegistered)
    }

    @Test
    fun playImportedSound_onlyAcceptsExpectedCustomAudioPath() = runTest {
        val (controller, player, _) = newFixture()
        val expected = "/data/user/0/app.foldchiyomi.foss/no_backup/reader-ambient/custom-audio"

        controller.playImportedSound("/tmp/evil.mp3", expected, exists = true, uriString = "file:///tmp/evil.mp3")
        advanceUntilIdle()
        assertEquals(0, player.prepareCount)

        controller.playImportedSound(expected, expected, exists = false, uriString = "file://$expected")
        advanceUntilIdle()
        assertEquals(0, player.prepareCount)

        controller.playImportedSound(expected, expected, exists = true, uriString = "file://$expected")
        advanceUntilIdle()
        assertEquals(1, player.prepareCount)
        assertEquals("custom", controller.state.value.activeSoundscapeId)
        assertEquals("file://$expected", player.lastUri)
    }

    @Test
    fun onPlayerError_setsPlaybackFailedAndStopsPlaying() = runTest {
        val (controller, player, _) = newFixture()
        startPlaying(controller, player, "mystery_suspense", "mystery_suspense.wav")
        runCurrent()
        assertTrue(controller.state.value.isPlaying)

        controller.onPlayerError()
        assertFalse(controller.state.value.isPlaying)
        assertTrue(controller.state.value.playbackFailed)
    }

    @Test
    fun stopAndFadeOut_midDuck_cancelsDuckJobAndResetsDuckFactor() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.8f)
        startPlaying(controller, player, "gentle_rain", "gentle_rain.wav")
        advanceUntilIdle()

        controller.onAudioFocusLossTransientCanDuck()
        advanceTimeBy(64L)
        runCurrent()

        controller.stopAndFadeOut(durationMs = 0L)
        advanceUntilIdle()
        assertEquals("off", controller.state.value.activeSoundscapeId)

        startPlaying(controller, player, "fireplace", "fireplace.wav")
        advanceUntilIdle()
        assertEquals(0.8f, player.currentVolume, 0.005f)
    }

    @Test
    fun audioFocusLossTransient_midFadeIn_restoresFullVolumeOnGain() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.8f)
        startPlaying(controller, player, "ocean_waves", "ocean_waves.wav")
        advanceTimeBy(96L)
        runCurrent()
        assertTrue(player.currentVolume < 0.7f, "Expected partial fade-in volume before interruption")

        controller.onAudioFocusLossTransient()
        assertTrue(controller.state.value.pausedByAudioFocus)

        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertEquals(1, player.resumeCount)
        assertEquals(0.8f, player.currentVolume, 0.005f)
    }

    @Test
    fun stopAndFadeOut_calledConcurrently_keepsIsStoppingTrueUntilLatestFinishes() = runTest {
        val (controller, player, _) = newFixture(initialVolume = 0.8f)
        startPlaying(controller, player, "bamboo_forest", "bamboo_forest.wav")
        advanceUntilIdle()

        controller.stopAndFadeOut(durationMs = 320L)
        advanceTimeBy(48L)
        runCurrent()

        controller.stopAndFadeOut(durationMs = 320L)
        advanceTimeBy(16L)
        runCurrent()

        controller.onIsPlayingChanged(false)
        controller.onIsPlayingChanged(true)
        assertFalse(
            controller.state.value.isPlaying,
            "isPlaying must remain suppressed while second stop fade-out is active",
        )

        advanceUntilIdle()
        assertEquals("off", controller.state.value.activeSoundscapeId)
        assertTrue(player.isIdle)
    }

    @Test
    fun audioFocusGain_afterPermanentLoss_rerequestsFocusBeforePlaying() = runTest {
        val (controller, player, backends) = newFixture(initialVolume = 0.7f)
        startPlaying(controller, player, "mountain_wind", "mountain_wind.wav")
        advanceUntilIdle()
        assertEquals(1, backends.first.requestCount)

        controller.onAudioFocusLoss()
        assertTrue(player.isIdle)
        assertEquals(1, backends.first.abandonCount)

        backends.first.grantOnRequest = false
        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertEquals(2, backends.first.requestCount)
        assertEquals(1, player.prepareCount)
        assertTrue(player.isIdle)

        backends.first.grantOnRequest = true
        controller.onAudioFocusGain()
        advanceUntilIdle()
        assertEquals(3, backends.first.requestCount)
        assertEquals(2, player.prepareCount)
        assertFalse(player.isIdle)
    }

    @Test
    fun onPlayerError_cancelsJobsReleasesResourcesAndClearsSleepTimer() = runTest {
        val (controller, player, backends) = newFixture(initialVolume = 0.8f)
        startPlaying(controller, player, "thunderstorm", "thunderstorm.wav")
        advanceUntilIdle()
        controller.setSleepTimerMinutes(5)
        assertNotNull(controller.state.value.sleepTimerEndsAtEpochMs)

        controller.onAudioFocusLossTransientCanDuck()
        advanceTimeBy(64L)
        runCurrent()
        val callsAtError = player.volumeHistory.size

        controller.onPlayerError()
        advanceTimeBy(500L)
        runCurrent()

        assertFalse(controller.state.value.isPlaying)
        assertTrue(controller.state.value.playbackFailed)
        assertNull(controller.state.value.sleepTimerEndsAtEpochMs)
        assertTrue(player.isIdle)
        assertEquals(1, backends.first.abandonCount)
        assertFalse(backends.second.isRegistered)
        assertEquals(callsAtError, player.volumeHistory.size, "duckJob must not keep mutating volume after error")

        startPlaying(controller, player, "thunderstorm", "thunderstorm.wav")
        advanceUntilIdle()
        assertEquals(0.8f, player.currentVolume, 0.005f)
    }

    @Test
    fun audioFocusGain_whileStopping_doesNotResume() = runTest {
        val (controller, player, _) = newFixture()
        startPlaying(controller, player, "fireplace", "fireplace.wav")
        advanceUntilIdle()

        controller.onAudioFocusLossTransient()
        controller.stopAndFadeOut(durationMs = 320L)
        controller.onAudioFocusGain()
        advanceUntilIdle()

        assertEquals(0, player.resumeCount)
        assertEquals("off", controller.state.value.activeSoundscapeId)
        assertTrue(player.isIdle)
    }

    @Test
    fun close_blocksSubsequentMutationsAndPrepareCalls() = runTest {
        val (controller, player, backends) = newFixture(initialVolume = 0.7f)
        startPlaying(controller, player, "bamboo_forest", "bamboo_forest.wav")
        advanceUntilIdle()
        assertEquals(1, player.prepareCount)

        controller.close()
        val releaseCount = player.stopAndReleaseCount
        val reqCount = backends.first.requestCount

        controller.selectAndPlay("fireplace", "fireplace.wav", triggeredByUserGesture = true)
        controller.playImportedSound("/a", "/a", exists = true, uriString = "file:///a")
        controller.togglePlayPause(triggeredByUserGesture = true)
        controller.setVolume(0.1f)
        controller.setSleepTimerMinutes(10)
        controller.onAudioFocusGain()
        controller.onPlayerError()
        controller.onIsPlayingChanged(true)
        advanceUntilIdle()

        assertEquals(1, player.prepareCount)
        assertEquals(releaseCount, player.stopAndReleaseCount)
        assertEquals(reqCount, backends.first.requestCount)
        assertEquals(0.7f, controller.state.value.volume, 0.001f)
        assertNull(controller.state.value.sleepTimerEndsAtEpochMs)
        assertFalse(controller.state.value.playbackFailed)
        assertFalse(controller.state.value.isPlaying)
    }

    @Test
    fun setVolume_ignoresNaNAndInfinity() = runTest {
        val (controller, player, _) = newFixture(initialVolume = Float.NaN)
        assertEquals(0.55f, controller.state.value.volume, 0.001f)

        startPlaying(controller, player, "lofi_instrumental", "lofi_instrumental.wav")
        advanceUntilIdle()
        assertEquals(0.55f, player.currentVolume, 0.001f)

        controller.setVolume(Float.NaN)
        controller.setVolume(Float.POSITIVE_INFINITY)
        controller.setVolume(Float.NEGATIVE_INFINITY)

        assertEquals(0.55f, controller.state.value.volume, 0.001f)
        assertEquals(0.55f, player.currentVolume, 0.001f)
    }

    @Test
    fun selectAndPlay_rejectsAssetPathTraversal() = runTest {
        val (controller, player, backends) = newFixture()
        controller.selectAndPlay("traversal", "../../secret.wav", triggeredByUserGesture = true)
        controller.selectAndPlay("slash", "sub/audio.wav", triggeredByUserGesture = true)
        controller.selectAndPlay("backslash", "sub\\audio.wav", triggeredByUserGesture = true)
        controller.selectAndPlay("ext", "track.mp3", triggeredByUserGesture = true)
        advanceUntilIdle()

        assertEquals(0, player.prepareCount)
        assertEquals(0, backends.first.requestCount)
        assertEquals("off", controller.state.value.activeSoundscapeId)
    }

    @Test
    fun catalog_excludesWithheldNeedsRecordingsIds_andHasUniqueEntries() {
        val ids = readerSoundscapes.map { it.id }
        assertEquals(11, ids.size)
        assertEquals(ids.size, ids.toSet().size, "Soundscape IDs must be unique")
        ids.forEach { id ->
            assertFalse(
                id in withheldRecordingSoundscapeIds,
                "Withheld needs-recordings track '$id' must not be shipped without authentic recordings",
            )
        }
    }

    @Test
    fun bundledWavAssets_matchCatalogAndPassIntegrityAndSpectralGates() {
        val audioDir = listOf(
            File("src/main/assets/audio"),
            File("app/src/main/assets/audio"),
        ).firstOrNull { it.isDirectory }
        assertNotNull(audioDir, "Bundled assets/audio directory must exist")

        val diskFiles = audioDir!!.listFiles { f -> f.isFile && f.name.endsWith(".wav") }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
        val catalogFiles = readerSoundscapes.map { it.asset }.toSet()
        assertEquals(catalogFiles, diskFiles, "Bundled WAV files must match readerSoundscapes 1:1")

        // Verify RIFF PCM header, zero clipping, seamless loop, and speaker-band presence (>60% in 300-8000 Hz, <10% in <100 Hz)
        val nFft = 1024
        val hann = DoubleArray(nFft) { i -> 0.5 - 0.5 * cos(2.0 * PI * i / (nFft - 1)) }

        readerSoundscapes.forEach { sound ->
            val bytes = File(audioDir, sound.asset).readBytes()
            assertTrue(bytes.size > 44, "${sound.asset} too small")
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII), "${sound.asset} missing RIFF")
            assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII), "${sound.asset} missing WAVE")

            val hdr = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
            val audioFormat = hdr.getShort(20).toInt()
            val channels = hdr.getShort(22).toInt()
            val sampleRate = hdr.getInt(24)
            val bitsPerSample = hdr.getShort(34).toInt()
            val dataBytes = hdr.getInt(40)

            assertEquals(1, audioFormat, "${sound.asset} must be PCM")
            assertEquals(1, channels, "${sound.asset} must be mono")
            assertEquals(16000, sampleRate, "${sound.asset} must be 16 kHz")
            assertEquals(16, bitsPerSample, "${sound.asset} must be 16-bit")
            assertEquals(bytes.size - 44, dataBytes, "${sound.asset} data length mismatch")

            val nFrames = dataBytes / 2
            assertTrue(nFrames >= 16000 * 32, "${sound.asset} must be at least 32s")

            val pcm = ByteBuffer.wrap(bytes, 44, dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            var clips = 0
            var sum = 0.0
            val samples = ShortArray(nFrames)
            for (i in 0 until nFrames) {
                val s = pcm.getShort()
                samples[i] = s
                if (abs(s.toInt()) >= 32767) clips++
                sum += s.toDouble()
            }
            assertEquals(0, clips, "${sound.asset} has clipped samples")
            val dc = abs(sum / nFrames)
            assertTrue(dc <= 2.0, "${sound.asset} DC offset too high: $dc")
            val seam = abs(samples.first().toInt() - samples.last().toInt())
            assertTrue(seam <= 2, "${sound.asset} loop seam discontinuity too large: $seam")

            // Welch PSD across 16 evenly spaced windows
            val psd = DoubleArray(nFft / 2 + 1)
            val numWindows = 16
            val stride = (nFrames - nFft) / (numWindows - 1)
            val re = DoubleArray(nFft)
            val im = DoubleArray(nFft)
            for (w in 0 until numWindows) {
                val start = w * stride
                for (k in 0 until nFft) {
                    re[k] = (samples[start + k] / 32768.0) * hann[k]
                    im[k] = 0.0
                }
                fftRadix2(re, im)
                for (k in 0..nFft / 2) {
                    psd[k] += re[k] * re[k] + im[k] * im[k]
                }
            }
            val df = sampleRate.toDouble() / nFft
            var totalPwr = 0.0
            var sub100Pwr = 0.0
            var spkr300To8kPwr = 0.0
            for (k in 1..nFft / 2) {
                val f = k * df
                totalPwr += psd[k]
                if (f < 100.0) sub100Pwr += psd[k]
                if (f >= 300.0) spkr300To8kPwr += psd[k]
            }
            val sub100Pct = 100.0 * sub100Pwr / totalPwr
            val spkrPct = 100.0 * spkr300To8kPwr / totalPwr
            assertTrue(sub100Pct < 10.0, "${sound.asset} sub-100Hz power too high: $sub100Pct%")
            assertTrue(spkrPct >= 60.0, "${sound.asset} speaker-band (300-8kHz) power too low: $spkrPct%")
        }
    }

    private fun fftRadix2(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenRe = cos(ang)
            val wlenIm = sin(ang)
            val half = len shr 1
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wlenRe - wIm * wlenIm
                    wIm = wRe * wlenIm + wIm * wlenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
