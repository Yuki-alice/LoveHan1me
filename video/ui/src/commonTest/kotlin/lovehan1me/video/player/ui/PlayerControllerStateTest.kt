package lovehan1me.video.player.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerControllerStateTest {
    @Test
    fun visibilityFollowsRequestsUntilEachOwnerReleases() {
        val state = PlayerControllerState(ControllerVisibility.Invisible)
        val controlsA = Any()
        val controlsB = Any()
        val surfaceSeek = Any()
        val barSeek = Any()
        assertEquals(ControllerVisibility.Invisible, state.visibility)

        state.setRequestProgressBar(surfaceSeek)
        assertEquals(ControllerVisibility.DetachedSliderOnly, state.visibility)
        state.setRequestAlwaysOn(controlsA, true)
        state.setRequestAlwaysOn(controlsB, true)
        state.setRequestAlwaysOn(controlsA, false)
        assertEquals(ControllerVisibility.Visible, state.visibility)

        state.setRequestInlineProgressSlider(barSeek)
        assertEquals(ControllerVisibility.InlineSliderOnly, state.visibility)
        state.cancelRequestInlineProgressSlider(barSeek)
        assertEquals(ControllerVisibility.Visible, state.visibility)
        state.setRequestAlwaysOn(controlsB, false)
        assertEquals(ControllerVisibility.DetachedSliderOnly, state.visibility)
        state.cancelRequestProgressBarVisible(surfaceSeek)
        assertEquals(ControllerVisibility.Invisible, state.visibility)
    }

    @Test
    fun fullControlsCanBeToggledOrSetExplicitly() {
        val chrome = PlayerControllerState(ControllerVisibility.Visible)
        chrome.toggleFullVisible()
        assertEquals(ControllerVisibility.Invisible, chrome.visibility)
        chrome.toggleFullVisible()
        assertEquals(ControllerVisibility.Visible, chrome.visibility)
        chrome.toggleFullVisible(false)
        assertEquals(ControllerVisibility.Invisible, chrome.visibility)
        chrome.toggleFullVisible(true)
        assertEquals(ControllerVisibility.Visible, chrome.visibility)
    }
}
