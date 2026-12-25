package eu.kanade.tachiyomi.ui.reader.audio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

data class AmbientPlaybackState(
    val activeSoundscapeId: String = "off",
    val isPlaying: Boolean = false,
    val volume: Float = 0.55f,
    val sleepTimerEndsAtEpochMs: Long? = null,
    val pausedByAudioFocus: Boolean = false,
    val pausedByRouteDisconnect: Boolean = false,
    val userInitiatedPlayback: Boolean = false,
    val playbackFailed: Boolean = false,
)

interface AmbientPlayerBackend {
    val isPlaying: Boolean
    val isIdle: Boolean
    fun prepareAndPlay(uriString: String, looping: Boolean, initialVolume: Float)
    fun pause()
    fun resume()
    fun setVolume(volume: Float)
    fun stopAndRelease()
}

interface AudioFocusBackend {
    fun requestFocus(): Boolean
    fun abandonFocus()
}

interface RouteNoisyBackend {
    fun register()
    fun unregister()
}

/**
 * Pure-Kotlin state machine and gain arbiter for ambient audio playback.
 * Zero Android dependencies so all lifecycle, focus, fade, ducking, and sleep-timer
 * behavior can be verified directly in JVM unit tests.
 */
class AmbientAudioController(
    private val scope: CoroutineScope,
    private val playerBackend: AmbientPlayerBackend,
    private val audioFocus: AudioFocusBackend,
    private val routeNoisy: RouteNoisyBackend,
    initialVolume: Float = 0.55f,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) : AutoCloseable {

    private var fadeJob: Job? = null
    private var duckJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var fadeEnvelope: Float = 1f
    private var duckFactor: Float = 1f
    private var hasAudioFocus: Boolean = false
    private var isStopping: Boolean = false
    private var stopGeneration: Long = 0L
    private var isClosed: Boolean = false
    private var lastUriString: String? = null

    private val sanitizedInitialVolume: Float =
        if (initialVolume.isFinite()) initialVolume.coerceIn(0f, 1f) else DEFAULT_VOLUME

    private val _state = MutableStateFlow(AmbientPlaybackState(volume = sanitizedInitialVolume))
    val state: StateFlow<AmbientPlaybackState> = _state.asStateFlow()

    fun selectAndPlay(soundscapeId: String, assetFileName: String?, triggeredByUserGesture: Boolean) {
        if (isClosed || !triggeredByUserGesture) return
        if (soundscapeId == "off" || assetFileName.isNullOrBlank()) {
            stopAndFadeOut()
            return
        }
        if (!SAFE_ASSET_NAME_REGEX.matches(assetFileName)) {
            return
        }
        playUri(soundscapeId, "asset:///audio/$assetFileName")
    }

    fun playImportedSound(candidatePath: String, expectedPath: String, exists: Boolean, uriString: String) {
        if (isClosed) return
        if (candidatePath == expectedPath && exists) {
            playUri("custom", uriString)
        }
    }

    fun playUri(soundscapeId: String, uriString: String, bypassFocusCheck: Boolean = false) {
        if (isClosed) return
        if (
            soundscapeId == _state.value.activeSoundscapeId &&
            !playerBackend.isIdle &&
            playerBackend.isPlaying &&
            !isStopping
        ) {
            return
        }
        if (!bypassFocusCheck && !ensureAudioFocus()) return
        routeNoisy.register()

        stopGeneration += 1
        isStopping = false
        lastUriString = uriString
        fadeJob?.cancel()
        fadeJob = scope.launch {
            if (!playerBackend.isIdle && playerBackend.isPlaying) {
                animateFade(fadeEnvelope, 0f, SWITCH_FADE_OUT_MS)
            }
            coroutineContext.ensureActive()
            fadeEnvelope = 0f
            _state.update {
                it.copy(
                    activeSoundscapeId = soundscapeId,
                    pausedByAudioFocus = false,
                    pausedByRouteDisconnect = false,
                    userInitiatedPlayback = true,
                    playbackFailed = false,
                )
            }
            playerBackend.prepareAndPlay(uriString, looping = true, initialVolume = 0f)
            animateFade(0f, 1f, FADE_IN_MS)
        }
    }

    fun togglePlayPause(triggeredByUserGesture: Boolean) {
        if (isClosed || !triggeredByUserGesture) return
        if (!playerBackend.isIdle && playerBackend.isPlaying) {
            fadeJob?.cancel()
            fadeEnvelope = 1f
            applyGain()
            playerBackend.pause()
            _state.update { it.copy(isPlaying = false) }
        } else if (_state.value.activeSoundscapeId != "off") {
            val uri = lastUriString ?: return
            if (playerBackend.isIdle) {
                playUri(_state.value.activeSoundscapeId, uri)
            } else if (ensureAudioFocus()) {
                routeNoisy.register()
                fadeEnvelope = 1f
                applyGain()
                playerBackend.resume()
                _state.update {
                    it.copy(
                        pausedByAudioFocus = false,
                        pausedByRouteDisconnect = false,
                        playbackFailed = false,
                    )
                }
            }
        }
    }

    fun setVolume(volume: Float) {
        if (isClosed || !volume.isFinite()) return
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        applyGain()
    }

    fun setSleepTimerMinutes(minutes: Int) {
        if (isClosed) return
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerEndsAtEpochMs = null) }
            return
        }
        val durationMs = minutes * 60_000L
        _state.update { it.copy(sleepTimerEndsAtEpochMs = nowEpochMs() + durationMs) }
        sleepTimerJob = scope.launch {
            delay(durationMs)
            stopAndFadeOut(durationMs = SLEEP_FADE_OUT_MS)
        }
    }

    fun stopAndFadeOut(durationMs: Long = DEFAULT_FADE_OUT_MS) {
        if (isClosed) return
        fadeJob?.cancel()
        duckJob?.cancel()
        sleepTimerJob?.cancel()
        duckFactor = 1f
        val gen = ++stopGeneration
        isStopping = true
        val shouldFade = !playerBackend.isIdle && playerBackend.isPlaying && durationMs > 0L
        fadeJob = scope.launch {
            try {
                if (shouldFade) {
                    animateFade(fadeEnvelope, 0f, durationMs)
                }
                coroutineContext.ensureActive()
                releasePlayerAndReceivers()
                lastUriString = null
                _state.update {
                    it.copy(
                        activeSoundscapeId = "off",
                        isPlaying = false,
                        sleepTimerEndsAtEpochMs = null,
                        pausedByAudioFocus = false,
                        pausedByRouteDisconnect = false,
                    )
                }
            } finally {
                if (stopGeneration == gen) {
                    isStopping = false
                }
            }
        }
    }

    fun onAppBackgrounded(keepPlayingInBackground: Boolean = false) {
        if (isClosed) return
        if (!keepPlayingInBackground) {
            fadeJob?.cancel()
            duckJob?.cancel()
            sleepTimerJob?.cancel()
            stopGeneration += 1
            isStopping = false
            releasePlayerAndReceivers()
            _state.update {
                it.copy(
                    isPlaying = false,
                    sleepTimerEndsAtEpochMs = null,
                    pausedByAudioFocus = false,
                    pausedByRouteDisconnect = false,
                )
            }
        }
    }

    fun onRouteDisconnect() {
        if (isClosed) return
        fadeJob?.cancel()
        duckJob?.cancel()
        sleepTimerJob?.cancel()
        stopGeneration += 1
        isStopping = false
        releasePlayerAndReceivers()
        _state.update {
            it.copy(
                isPlaying = false,
                sleepTimerEndsAtEpochMs = null,
                pausedByAudioFocus = false,
                pausedByRouteDisconnect = true,
            )
        }
    }

    fun onAudioFocusLoss() {
        if (isClosed) return
        hasAudioFocus = false
        fadeJob?.cancel()
        duckJob?.cancel()
        sleepTimerJob?.cancel()
        stopGeneration += 1
        isStopping = false
        releasePlayerAndReceivers()
        _state.update {
            it.copy(
                isPlaying = false,
                sleepTimerEndsAtEpochMs = null,
                pausedByAudioFocus = true,
                pausedByRouteDisconnect = false,
            )
        }
    }

    fun onAudioFocusLossTransient() {
        if (isClosed) return
        hasAudioFocus = false
        fadeJob?.cancel()
        duckJob?.cancel()
        fadeEnvelope = 1f
        duckFactor = 1f
        applyGain()
        playerBackend.pause()
        _state.update { it.copy(isPlaying = false, pausedByAudioFocus = true) }
    }

    fun onAudioFocusLossTransientCanDuck() {
        if (isClosed) return
        duckJob?.cancel()
        duckJob = scope.launch {
            animateDuck(duckFactor, DUCK_TARGET_FACTOR, DUCK_DOWN_MS)
        }
    }

    fun onAudioFocusGain() {
        if (isClosed || isStopping) return
        val current = _state.value
        if (current.pausedByAudioFocus && current.activeSoundscapeId != "off") {
            val uri = lastUriString ?: return
            if (playerBackend.isIdle) {
                playUri(current.activeSoundscapeId, uri, bypassFocusCheck = false)
            } else {
                hasAudioFocus = true
                duckJob?.cancel()
                if (duckFactor < 1f) {
                    duckJob = scope.launch {
                        animateDuck(duckFactor, 1f, DUCK_UP_MS)
                    }
                }
                routeNoisy.register()
                fadeEnvelope = 1f
                applyGain()
                playerBackend.resume()
                _state.update {
                    it.copy(
                        pausedByAudioFocus = false,
                        pausedByRouteDisconnect = false,
                        playbackFailed = false,
                    )
                }
            }
        } else if (!playerBackend.isIdle && playerBackend.isPlaying) {
            hasAudioFocus = true
            duckJob?.cancel()
            if (duckFactor < 1f) {
                duckJob = scope.launch {
                    animateDuck(duckFactor, 1f, DUCK_UP_MS)
                }
            }
        }
    }

    fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isClosed) return
        if (isStopping && isPlaying) return
        _state.update { it.copy(isPlaying = isPlaying) }
    }

    fun onPlayerError() {
        if (isClosed) return
        fadeJob?.cancel()
        duckJob?.cancel()
        sleepTimerJob?.cancel()
        stopGeneration += 1
        isStopping = false
        releasePlayerAndReceivers()
        _state.update {
            it.copy(
                isPlaying = false,
                sleepTimerEndsAtEpochMs = null,
                playbackFailed = true,
            )
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        fadeJob?.cancel()
        duckJob?.cancel()
        sleepTimerJob?.cancel()
        stopGeneration += 1
        isStopping = false
        releasePlayerAndReceivers()
        _state.update {
            it.copy(
                isPlaying = false,
                sleepTimerEndsAtEpochMs = null,
            )
        }
    }

    private fun ensureAudioFocus(): Boolean {
        if (hasAudioFocus) return true
        val granted = audioFocus.requestFocus()
        hasAudioFocus = granted
        return granted
    }

    private fun releasePlayerAndReceivers() {
        audioFocus.abandonFocus()
        hasAudioFocus = false
        routeNoisy.unregister()
        playerBackend.stopAndRelease()
        fadeEnvelope = 1f
        duckFactor = 1f
    }

    private fun applyGain() {
        val effective = (_state.value.volume * fadeEnvelope * duckFactor).coerceIn(0f, 1f)
        playerBackend.setVolume(effective)
    }

    private suspend fun animateFade(from: Float, to: Float, durationMs: Long) {
        val steps = (durationMs / STEP_INTERVAL_MS).toInt().coerceIn(1, MAX_FADE_STEPS)
        val stepDelay = (durationMs / steps).coerceAtLeast(STEP_INTERVAL_MS)
        for (i in 1..steps) {
            coroutineContext.ensureActive()
            val t = i.toFloat() / steps.toFloat()
            val smooth = t * t * (3f - 2f * t)
            fadeEnvelope = (from + (to - from) * smooth).coerceIn(0f, 1f)
            applyGain()
            delay(stepDelay)
        }
    }

    private suspend fun animateDuck(from: Float, to: Float, durationMs: Long) {
        val steps = (durationMs / STEP_INTERVAL_MS).toInt().coerceIn(1, MAX_FADE_STEPS)
        val stepDelay = (durationMs / steps).coerceAtLeast(STEP_INTERVAL_MS)
        for (i in 1..steps) {
            coroutineContext.ensureActive()
            val t = i.toFloat() / steps.toFloat()
            val smooth = t * t * (3f - 2f * t)
            duckFactor = (from + (to - from) * smooth).coerceIn(DUCK_TARGET_FACTOR, 1f)
            applyGain()
            delay(stepDelay)
        }
    }

    companion object {
        internal const val DUCK_TARGET_FACTOR = 0.25f
        internal const val DUCK_DOWN_MS = 180L
        internal const val DUCK_UP_MS = 350L
        internal const val SWITCH_FADE_OUT_MS = 220L
        internal const val FADE_IN_MS = 360L
        internal const val DEFAULT_FADE_OUT_MS = 320L
        internal const val SLEEP_FADE_OUT_MS = 1500L
        private const val DEFAULT_VOLUME = 0.55f
        private const val STEP_INTERVAL_MS = 16L
        private const val MAX_FADE_STEPS = 100
        private val SAFE_ASSET_NAME_REGEX = Regex("^[a-z0-9_]+\\.wav$")
    }
}
