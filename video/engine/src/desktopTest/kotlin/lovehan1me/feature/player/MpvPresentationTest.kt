package lovehan1me.feature.player

import lovehan1me.video.contract.VideoEnhancementLevels
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MpvPresentationTest {
    @Test
    fun profilesKeepTheSameRestorablePropertiesAcrossPlatformsAndLevels() {
        val performance = mpvEnhancementPresentation(VideoEnhancementLevels.PERFORMANCE, windows = false)
        val quality = mpvEnhancementPresentation(VideoEnhancementLevels.QUALITY, windows = false)
        val windowsQuality = mpvEnhancementPresentation(VideoEnhancementLevels.QUALITY, windows = true)

        assertTrue(mpvEnhancementPresentation(VideoEnhancementLevels.OFF, windows = false).isEmpty())
        assertEquals(performance.keys, quality.keys)
        assertEquals(quality.keys, windowsQuality.keys)
        assertNotEquals(performance.getValue("scale"), quality.getValue("scale"))
        assertEquals(quality + ("deband" to "no"), windowsQuality)
    }
}
