package lovehan1me.video.player.ui.progress

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaProgressFramePreviewTest {
    @Test
    fun missingNativeSymbolDisablesHoverAndWarmup() = runBlocking {
        var requests = 0
        val state = MediaProgressFramePreviewState(
            fetchFrame = {
                requests++
                throw UnsatisfiedLinkError("nTryGetPropertyDouble")
            },
            debounceMillis = 0,
        )

        state.requestFrame(0)
        state.prewarm(2_000)
        state.requestFrame(4_000)

        assertEquals(1, requests)
        assertFalse(state.isAvailable)
        assertNull(state.frame)
    }

    @Test
    fun cancellingAFrameRequestKeepsPreviewAvailable() = runBlocking {
        val state = MediaProgressFramePreviewState(
            fetchFrame = { throw CancellationException() },
            debounceMillis = 0,
        )

        assertFailsWith<CancellationException> { state.requestFrame(0) }
        assertTrue(state.isAvailable)
    }
}
