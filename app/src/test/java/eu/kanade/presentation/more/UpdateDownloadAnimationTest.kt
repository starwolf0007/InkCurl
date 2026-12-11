package eu.kanade.presentation.more

import eu.kanade.tachiyomi.ui.more.NewUpdateScreenModel
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * The update-download animation's progress mapping. The curl and the track
 * must sit exactly at the real download percent — never ahead of it — and
 * the animation only shows while a download is actually running or finished
 * and waiting for install.
 */
@Execution(ExecutionMode.CONCURRENT)
class UpdateDownloadAnimationTest {

    @Test
    fun `Progress maps linearly onto the curl fraction`() {
        curlFractionForProgress(0) shouldBe 0f
        curlFractionForProgress(25) shouldBe 0.25f
        curlFractionForProgress(50) shouldBe 0.5f
        curlFractionForProgress(100) shouldBe 1f
    }

    @Test
    fun `Progress outside 0-100 clamps instead of overshooting the curl`() {
        curlFractionForProgress(-10) shouldBe 0f
        curlFractionForProgress(150) shouldBe 1f
    }

    @Test
    fun `Animation shows while downloading and once downloaded`() {
        isUpdateAnimationVisible(NewUpdateScreenModel.Stage.Downloading) shouldBe true
        isUpdateAnimationVisible(NewUpdateScreenModel.Stage.Downloaded) shouldBe true
    }

    @Test
    fun `Animation hides on the available and failed states`() {
        isUpdateAnimationVisible(NewUpdateScreenModel.Stage.Available) shouldBe false
        isUpdateAnimationVisible(NewUpdateScreenModel.Stage.Failed) shouldBe false
    }
}
