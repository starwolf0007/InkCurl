package eu.kanade.tachiyomi.ui.reader.ai

import android.graphics.Bitmap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.domain.ai.vision.SegmentedRegion

/**
 * Flavor-isolatable hook for optional on-device text/bubble box detection.
 * FOSS builds bind [FossNoOpTextBoxProvider] so zero proprietary ML Kit or
 * Play Services dependencies ever enter `app/src/main` or the `foss` variant.
 */
interface PageTextBoxProvider {
    val isOnDeviceOcrAvailable: Boolean

    suspend fun detectTextBoxes(bitmap: Bitmap): List<SegmentedRegion>
}

@Inject
@SingleIn(AppScope::class)
class FossNoOpTextBoxProvider : PageTextBoxProvider {
    override val isOnDeviceOcrAvailable: Boolean = false

    override suspend fun detectTextBoxes(bitmap: Bitmap): List<SegmentedRegion> = emptyList()
}
