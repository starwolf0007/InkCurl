package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BubbleZoomDeclineNoticeTest {

    @Test
    fun `the first decline on a stretched page claims the notice`() {
        assertTrue(BubbleZoomDeclineNotice().claim(stretched = true))
    }

    @Test
    fun `a decline on an unstretched page never claims the notice`() {
        val notice = BubbleZoomDeclineNotice()
        assertFalse(notice.claim(stretched = false))
        assertFalse(notice.claim(stretched = false))
    }

    @Test
    fun `an unstretched decline does not spend the one showing`() {
        val notice = BubbleZoomDeclineNotice()
        assertFalse(notice.claim(stretched = false))
        assertTrue(notice.claim(stretched = true))
    }

    @Test
    fun `the notice is claimed at most once, however often a stretched page declines`() {
        val notice = BubbleZoomDeclineNotice()
        assertTrue(notice.claim(stretched = true))
        assertFalse(notice.claim(stretched = true))
        assertFalse(notice.claim(stretched = true))
    }
}
