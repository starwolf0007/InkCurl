package eu.kanade.presentation.theme

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InkCurlVisualEffectsPolicyTest {
    private val capable = InkCurlEffectsCapabilities(
        budget = InkCurlUiBudget.Flagship,
        powerSaver = false,
        thermalLimited = false,
        reducedMotion = false,
        efficientBackdropAvailable = true,
    )

    @Test
    fun `manual Matte keeps all expensive effects off on a flagship`() {
        assertEquals(
            InkCurlVisualEffects(false, false, false, false),
            resolveInkCurlEffects(InkCurlEffectsProfile.Matte, capable),
        )
    }

    @Test
    fun `power thermal and device limits override Enhanced`() {
        listOf(
            capable.copy(powerSaver = true),
            capable.copy(thermalLimited = true),
            capable.copy(budget = InkCurlUiBudget.Constrained),
        ).forEach {
            assertEquals(
                InkCurlVisualEffects(false, false, false, false),
                resolveInkCurlEffects(InkCurlEffectsProfile.Enhanced, it),
            )
        }
    }

    @Test
    fun `no renderer support does not enable fallback backdrop sampling`() {
        val effects = resolveInkCurlEffects(
            InkCurlEffectsProfile.Enhanced,
            capable.copy(efficientBackdropAvailable = false, reducedMotion = true),
        )
        assertTrue(effects.tonalGlass)
        assertFalse(effects.backdropBlur)
        assertFalse(effects.decorativeMotion)
    }

    @Test
    fun `Automatic uses tonal glass without premium effects on a balanced device`() {
        assertEquals(
            InkCurlVisualEffects(true, false, false, true),
            resolveInkCurlEffects(InkCurlEffectsProfile.Automatic, capable.copy(budget = InkCurlUiBudget.Balanced)),
        )
    }

    @Test
    fun `balanced hardware can opt into richer tonal chrome without backdrop blur`() {
        val balanced = capable.copy(budget = InkCurlUiBudget.Balanced, efficientBackdropAvailable = false)
        assertEquals(InkCurlChromeMaterial.Tonal, resolveInkCurlChromeMaterial(InkCurlEffectsProfile.Automatic, balanced))
        assertEquals(
            InkCurlChromeMaterial.EnhancedTonal,
            resolveInkCurlChromeMaterial(InkCurlEffectsProfile.Enhanced, balanced),
        )
        assertEquals(
            InkCurlChromeMaterial.Matte,
            resolveInkCurlChromeMaterial(InkCurlEffectsProfile.Enhanced, balanced.copy(powerSaver = true)),
        )
    }

    @Test
    fun `only the black background and black surface use the OLED fallback`() {
        assertTrue(isInkCurlAmoledCanvas(backgroundIsBlack = true, surfaceIsBlack = true))
        assertFalse(isInkCurlAmoledCanvas(backgroundIsBlack = true, surfaceIsBlack = false))
        assertFalse(isInkCurlAmoledCanvas(backgroundIsBlack = false, surfaceIsBlack = true))
    }
}
