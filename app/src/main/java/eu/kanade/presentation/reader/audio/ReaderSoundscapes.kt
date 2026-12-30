package eu.kanade.presentation.reader.audio

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.ui.reader.audio.ImportedAmbientSound
import eu.kanade.tachiyomi.ui.reader.audio.Media3AmbientAudioEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Pause
import mihon.icons.materialsymbols.rounded.Schedule

data class ReaderSoundscape(
    val id: String,
    val title: String,
    val subtitle: String,
    val asset: String,
)

/**
 * Shipped ambient soundscapes whose acoustic character and spectral profile
 * (300 Hz–8 kHz speaker presence, <3% sub-100 Hz power, zero clips, seamless loop)
 * match their labels on both phone speakers and headphones.
 *
 * Provenance: All 11 bundled 16 kHz mono 16-bit PCM WAV assets are copyright-clean
 * original procedural DSP loops (Apache-2.0 compatible, zero third-party samples,
 * not AI-generated audio). `gentle_rain.wav` is reused verbatim from InkCurl-AI-Lab PR #42;
 * the remaining 10 tracks were reworked for speaker/headphone label fidelity.
 *
 * Five complex real-world scenes from the original 16-track Lab list are intentionally
 * withheld rather than shipped with mismatched audio or silently relabeled:
 * `coffee_shop`, `fantasy_tavern`, `quiet_library`, `nighttime_city`, and `peaceful_piano`
 * require real CC0 recordings (or explicit user-approved relabeling). See
 * `docs/AMBIENT_AUDIO_VALIDATION.md`.
 */
val readerSoundscapes: List<ReaderSoundscape> = listOf(
    ReaderSoundscape("gentle_rain", "Gentle Rain", "Steady soft rainfall", "gentle_rain.wav"),
    ReaderSoundscape("thunderstorm", "Thunderstorm", "Heavy rain & rolling thunder", "thunderstorm.wav"),
    ReaderSoundscape("ocean_waves", "Ocean Waves", "Surging surf & shore wash", "ocean_waves.wav"),
    ReaderSoundscape("mountain_wind", "Mountain Wind", "High-altitude gusting breeze", "mountain_wind.wav"),
    ReaderSoundscape("fireplace", "Fireplace Crackling", "Warm hearth & crisp wood snaps", "fireplace.wav"),
    ReaderSoundscape("bamboo_forest", "Bamboo Forest Wind", "Rustling leaves & hollow knocks", "bamboo_forest.wav"),
    ReaderSoundscape("japanese_countryside", "Japanese Countryside", "Brook, evening crickets & wind chime", "japanese_countryside.wav"),
    ReaderSoundscape("space_ambience", "Space Ambience", "Evolving orbital synth & cabin air", "space_ambience.wav"),
    ReaderSoundscape("cyberpunk_city", "Cyberpunk City", "Neon rain, warm synth & hum", "cyberpunk_city.wav"),
    ReaderSoundscape("mystery_suspense", "Mystery / Suspense", "Dark bowed pad & distant chimes", "mystery_suspense.wav"),
    ReaderSoundscape("lofi_instrumental", "Lo-Fi Instrumental", "Warm electric keys, soft beat & vinyl", "lofi_instrumental.wav"),
)

internal val withheldRecordingSoundscapeIds: Set<String> = setOf(
    "coffee_shop",
    "fantasy_tavern",
    "quiet_library",
    "nighttime_city",
    "peaceful_piano",
)

@Composable
fun rememberReaderAudio(): Media3AmbientAudioEngine {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val engine = remember(context, scope) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        Media3AmbientAudioEngine(
            context = context,
            scope = scope,
            initialVolume = prefs.getFloat(KEY_VOLUME, DEFAULT_VOLUME),
        )
    }
    DisposableEffect(lifecycle, engine) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                engine.onAppBackgrounded()
            }
        }
        lifecycle.addObserver(listener)
        onDispose {
            lifecycle.removeObserver(listener)
            engine.close()
        }
    }
    return engine
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderSoundscapeSheet(
    engine: Media3AmbientAudioEngine,
    onDismissRequest: () -> Unit,
) {
    val state by engine.state.collectAsState()
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    val imported = remember(context) { ImportedAmbientSound(context) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var hasCustom by remember { mutableStateOf(imported.file.isFile) }
    var importing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val timerEndsAt = state.sleepTimerEndsAtEpochMs
    val activeTimerMinutes = remember(timerEndsAt) {
        if (timerEndsAt == null) {
            0
        } else {
            val mins = ((timerEndsAt - System.currentTimeMillis()) / 60_000L).toInt()
            when {
                mins <= 20 -> 15
                mins <= 45 -> 30
                else -> 60
            }
        }
    }

    val pickCustom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            notice = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        imported.save({ context.contentResolver.openInputStream(uri) }) {
                            coroutineContext.ensureActive()
                        }
                    }
                    hasCustom = true
                    notice = "Saved on this device. Tap Play my soundscape to listen."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    notice = "Couldn’t import that audio. Try an MP3, M4A, Ogg, or WAV under 32 MiB."
                } finally {
                    importing = false
                }
            }
        }
    }

    val activeTitle = remember(state.activeSoundscapeId) {
        when (state.activeSoundscapeId) {
            "off" -> null
            "custom" -> "My soundscape"
            else -> readerSoundscapes.firstOrNull { it.id == state.activeSoundscapeId }?.title
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ambient Sound",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = when {
                            state.playbackFailed -> "Couldn’t play that sound. Try another track."
                            state.isPlaying && activeTitle != null -> "Playing offline · $activeTitle"
                            activeTitle != null -> "Paused · $activeTitle"
                            else -> "Off until you pick a sound"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.playbackFailed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (activeTitle != null) {
                    IconButton(onClick = { engine.togglePlayPause(triggeredByUserGesture = true) }) {
                        if (state.isPlaying) {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Pause,
                                contentDescription = "Pause ambient sound",
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_play_arrow_24dp),
                                contentDescription = "Resume ambient sound",
                            )
                        }
                    }
                    IconButton(onClick = { engine.stopAndFadeOut() }) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = "Stop ambient sound",
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Volume slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Volume",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    value = state.volume,
                    onValueChange = { value ->
                        engine.setVolume(value)
                        prefs.edit().putFloat(KEY_VOLUME, value).apply()
                    },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(state.volume * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Sleep timer chips when active
            if (state.isPlaying || activeTitle != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Schedule,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Sleep timer",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0, 15, 30, 60).forEach { minutes ->
                        FilterChip(
                            selected = activeTimerMinutes == minutes,
                            onClick = { engine.setSleepTimerMinutes(minutes) },
                            label = { Text(if (minutes == 0) "Off" else "${minutes}m") },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            // Scrollable soundscape list + local audio import
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SoundscapeRow(
                    title = "Off",
                    subtitle = "Silent reading",
                    selected = state.activeSoundscapeId == "off",
                    playing = false,
                    onClick = { engine.stopAndFadeOut() },
                )

                readerSoundscapes.forEach { sound ->
                    val isSelected = state.activeSoundscapeId == sound.id
                    SoundscapeRow(
                        title = sound.title,
                        subtitle = sound.subtitle,
                        selected = isSelected,
                        playing = isSelected && state.isPlaying,
                        onClick = {
                            engine.selectAndPlay(
                                soundscapeId = sound.id,
                                assetFileName = sound.asset,
                                triggeredByUserGesture = true,
                            )
                        },
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        enabled = !importing,
                        onClick = {
                            engine.onAppBackgrounded()
                            pickCustom.launch(arrayOf("audio/*"))
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (importing) "Importing…" else "Import local audio")
                    }
                    if (hasCustom) {
                        IconButton(
                            enabled = !importing,
                            onClick = {
                                engine.onAppBackgrounded()
                                scope.launch {
                                    val deleted = withContext(Dispatchers.IO) {
                                        imported.file.delete() || !imported.file.exists()
                                    }
                                    if (deleted) {
                                        hasCustom = false
                                        notice = "Removed imported audio copy."
                                    } else {
                                        notice = "Couldn’t remove imported audio copy."
                                    }
                                }
                            },
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Delete,
                                contentDescription = "Remove imported audio",
                            )
                        }
                    }
                }

                if (hasCustom) {
                    val customSelected = state.activeSoundscapeId == "custom"
                    SoundscapeRow(
                        title = "My soundscape",
                        subtitle = "Imported audio saved on device",
                        selected = customSelected,
                        playing = customSelected && state.isPlaying,
                        onClick = { engine.playImportedSound(imported.file) },
                    )
                }

                notice?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                Text(
                    text = "Real-world café, tavern, library, night street, and solo acoustic piano beds require authentic CC0 recordings and can be imported above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismissRequest) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun SoundscapeRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (playing) "$title · Playing" else title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MaterialSymbols.Rounded.Check,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private const val PREFS_NAME = "reader-ambient"
private const val KEY_VOLUME = "volume"
private const val DEFAULT_VOLUME = 0.55f
