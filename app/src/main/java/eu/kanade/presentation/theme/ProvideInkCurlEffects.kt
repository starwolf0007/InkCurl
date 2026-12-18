package eu.kanade.presentation.theme

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceProfile
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import mihon.app.di.appGraph
import tachiyomi.presentation.core.util.collectAsState

// Unmigrated surfaces (including the reader) retain their existing behavior.
internal val LocalInkCurlChromeMaterial = compositionLocalOf { InkCurlChromeMaterial.EnhancedTonal }

@Composable
internal fun ProvideInkCurlEffects(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val preference = remember(context) { context.appGraph.uiPreferences.effectsProfile }
    val profile by preference.collectAsState()
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var capabilities by remember(context, power) { mutableStateOf(readCapabilities(context, power)) }

    LifecycleResumeEffect(context, power) {
        // Recovery waits for the next foreground session; safety downgrades apply immediately.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (power?.isPowerSaveMode == true) {
                    capabilities = capabilities.copy(powerSaver = true)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power != null) {
            PowerManager.OnThermalStatusChangedListener { status ->
                if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                    capabilities = capabilities.copy(thermalLimited = true)
                }
            }.also { power.addThermalStatusListener(ContextCompat.getMainExecutor(context), it) }
        } else {
            null
        }
        // Snapshot after registration so changes cannot fall between read and subscription.
        capabilities = readCapabilities(context, power)
        onPauseOrDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermal != null) {
                power?.removeThermalStatusListener(thermal)
            }
            context.unregisterReceiver(receiver)
        }
    }

    val material = remember(profile, capabilities) { resolveInkCurlChromeMaterial(profile, capabilities) }
    CompositionLocalProvider(LocalInkCurlChromeMaterial provides material, content = content)
}

private fun readCapabilities(context: Context, power: PowerManager?): InkCurlEffectsCapabilities {
    val budget = when (DevicePerformanceProfile.fromContext(context).tier) {
        DevicePerformanceTier.CONSTRAINED -> InkCurlUiBudget.Constrained
        DevicePerformanceTier.BALANCED -> InkCurlUiBudget.Balanced
        DevicePerformanceTier.FLAGSHIP -> InkCurlUiBudget.Flagship
    }
    return InkCurlEffectsCapabilities(
        budget = budget,
        powerSaver = power?.isPowerSaveMode == true,
        thermalLimited = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE) >= PowerManager.THERMAL_STATUS_SEVERE,
        reducedMotion = !ValueAnimator.areAnimatorsEnabled(),
        efficientBackdropAvailable = false,
    )
}
