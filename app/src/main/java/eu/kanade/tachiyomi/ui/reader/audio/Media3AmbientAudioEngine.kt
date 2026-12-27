package eu.kanade.tachiyomi.ui.reader.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Thin Android wrapper binding AndroidX Media3 ExoPlayer, AudioManager focus,
 * and ACTION_AUDIO_BECOMING_NOISY receiver to the pure-Kotlin [AmbientAudioController].
 */
class Media3AmbientAudioEngine(
    context: Context,
    scope: CoroutineScope,
    initialVolume: Float = 0.55f,
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var exoPlayer: ExoPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false

    private val audioFocusListener: AudioManager.OnAudioFocusChangeListener =
        AudioManager.OnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> controller.onAudioFocusLoss()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> controller.onAudioFocusLossTransient()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> controller.onAudioFocusLossTransientCanDuck()
                AudioManager.AUDIOFOCUS_GAIN -> controller.onAudioFocusGain()
            }
        }

    private val noisyReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                controller.onRouteDisconnect()
            }
        }
    }

    private val playerBackend: AmbientPlayerBackend = object : AmbientPlayerBackend {
        override val isPlaying: Boolean
            get() = exoPlayer?.isPlaying == true

        override val isIdle: Boolean
            get() {
                val player = exoPlayer ?: return true
                val state = player.playbackState
                return state == Player.STATE_IDLE || state == Player.STATE_ENDED
            }

        override fun prepareAndPlay(uriString: String, looping: Boolean, initialVolume: Float) {
            val player = ensurePlayer()
            player.setMediaItem(MediaItem.fromUri(uriString.toUri()))
            player.repeatMode = if (looping) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val safeVolume = if (initialVolume.isFinite()) initialVolume.coerceIn(0f, 1f) else 0f
            player.volume = safeVolume
            player.prepare()
            player.play()
        }

        override fun pause() {
            exoPlayer?.pause()
        }

        override fun resume() {
            exoPlayer?.play()
        }

        override fun setVolume(volume: Float) {
            if (!volume.isFinite()) return
            exoPlayer?.volume = volume.coerceIn(0f, 1f)
        }

        override fun stopAndRelease() {
            exoPlayer?.run {
                stop()
                release()
            }
            exoPlayer = null
        }
    }

    private val audioFocusBackend: AudioFocusBackend = object : AudioFocusBackend {
        override fun requestFocus(): Boolean {
            val am = audioManager ?: return true
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(audioFocusListener, Handler(Looper.getMainLooper()))
                    .build()
                val granted = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                focusRequest = if (granted) req else null
                granted
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    audioFocusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        }

        override fun abandonFocus() {
            val am = audioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(audioFocusListener)
            }
        }
    }

    private val routeNoisyBackend: RouteNoisyBackend = object : RouteNoisyBackend {
        override fun register() {
            if (!noisyReceiverRegistered) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appContext.registerReceiver(
                        noisyReceiver,
                        IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                        Context.RECEIVER_NOT_EXPORTED,
                    )
                } else {
                    appContext.registerReceiver(
                        noisyReceiver,
                        IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    )
                }
                noisyReceiverRegistered = true
            }
        }

        override fun unregister() {
            if (noisyReceiverRegistered) {
                runCatching { appContext.unregisterReceiver(noisyReceiver) }
                noisyReceiverRegistered = false
            }
        }
    }

    private val controller: AmbientAudioController = AmbientAudioController(
        scope = scope,
        playerBackend = playerBackend,
        audioFocus = audioFocusBackend,
        routeNoisy = routeNoisyBackend,
        initialVolume = initialVolume,
    )

    val state: StateFlow<AmbientPlaybackState> = controller.state

    fun selectAndPlay(soundscapeId: String, assetFileName: String?, triggeredByUserGesture: Boolean) {
        controller.selectAndPlay(soundscapeId, assetFileName, triggeredByUserGesture)
    }

    fun playImportedSound(file: File) {
        val sound = File(appContext.noBackupFilesDir, "reader-ambient/custom-audio")
        controller.playImportedSound(
            candidatePath = file.path,
            expectedPath = sound.path,
            exists = file.isFile,
            uriString = Uri.fromFile(sound).toString(),
        )
    }

    fun togglePlayPause(triggeredByUserGesture: Boolean) {
        controller.togglePlayPause(triggeredByUserGesture)
    }

    fun setVolume(volume: Float) {
        controller.setVolume(volume)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        controller.setSleepTimerMinutes(minutes)
    }

    fun stopAndFadeOut(durationMs: Long = AmbientAudioController.DEFAULT_FADE_OUT_MS) {
        controller.stopAndFadeOut(durationMs)
    }

    fun onAppBackgrounded(keepPlayingInBackground: Boolean = false) {
        controller.onAppBackgrounded(keepPlayingInBackground)
    }

    private fun ensurePlayer(): ExoPlayer {
        val existing = exoPlayer
        if (existing != null) return existing
        val mediaAudioAttrs = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(appContext)
            .setAudioAttributes(mediaAudioAttrs, false)
            .build()
            .also { player ->
                exoPlayer = player
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        controller.onIsPlayingChanged(isPlaying)
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        controller.onPlayerError()
                    }
                })
            }
    }

    override fun close() {
        controller.close()
    }
}
