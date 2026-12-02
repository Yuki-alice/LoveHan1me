package lovehan1me.video.player.ui.support

import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput

@Stable
class ActiveInputSourceState {
    var latest: PointerType = PointerType.Unknown
        private set
    var current by mutableStateOf(PointerType.Unknown)
        private set
    var hasSeenMouse by mutableStateOf(false)
        private set

    internal fun note(type: PointerType) {
        val kind = when (type) {
            PointerType.Stylus, PointerType.Eraser -> PointerType.Touch
            else -> type
        }
        if (kind != PointerType.Touch && kind != PointerType.Mouse) return
        latest = kind
        current = kind
        if (kind == PointerType.Mouse) hasSeenMouse = true
    }
}

val LocalActiveInputSource = compositionLocalOf { ActiveInputSourceState() }

fun Modifier.trackActiveInputSource(state: ActiveInputSourceState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Exit) continue
            event.changes.firstOrNull()?.let { state.note(it.type) }
        }
    }
}
