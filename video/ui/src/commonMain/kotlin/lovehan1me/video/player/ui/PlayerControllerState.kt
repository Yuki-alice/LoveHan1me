package lovehan1me.video.player.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class ControllerVisibility {
    Visible,
    Invisible,
    InlineSliderOnly,
    DetachedSliderOnly,
}

@Stable
class PlayerControllerState(initialVisibility: ControllerVisibility) {
    private var chromeOpen by mutableStateOf(initialVisibility == ControllerVisibility.Visible)
    private val persistent = mutableStateListOf<Any>()
    private val inlineSeek = mutableStateListOf<Any>()
    private val gestures = mutableStateListOf<Any>()

    val alwaysOn: Boolean get() = persistent.isNotEmpty()
    val visibility: ControllerVisibility
        get() = when {
            inlineSeek.isNotEmpty() -> ControllerVisibility.InlineSliderOnly
            chromeOpen || alwaysOn -> ControllerVisibility.Visible
            gestures.isNotEmpty() -> ControllerVisibility.DetachedSliderOnly
            else -> ControllerVisibility.Invisible
        }

    fun toggleFullVisible(visible: Boolean? = null) {
        chromeOpen = visible ?: !chromeOpen
    }

    fun setRequestAlwaysOn(requester: Any, isAlwaysOn: Boolean) {
        if (isAlwaysOn) persistent.addOnce(requester) else persistent.remove(requester)
    }

    fun setRequestInlineProgressSlider(requester: Any) { inlineSeek.addOnce(requester) }
    fun cancelRequestInlineProgressSlider(requester: Any) { inlineSeek.remove(requester) }
    fun setRequestProgressBar(requester: Any) { gestures.addOnce(requester) }
    fun cancelRequestProgressBarVisible(requester: Any) { gestures.remove(requester) }
}

private fun MutableList<Any>.addOnce(owner: Any) {
    if (owner !in this) add(owner)
}
