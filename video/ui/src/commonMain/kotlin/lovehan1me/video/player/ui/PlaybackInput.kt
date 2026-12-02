package lovehan1me.video.player.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lovehan1me.video.player.ui.progress.MediaProgressFramePreviewState
import lovehan1me.video.player.ui.support.LocalActiveInputSource
import lovehan1me.video.player.ui.support.trackActiveInputSource
import lovehan1me.video.ui.Res
import lovehan1me.video.ui.player_gesture_brightness
import lovehan1me.video.ui.player_gesture_volume
import lovehan1me.video.ui.player_pause
import lovehan1me.video.ui.player_play
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.AudioLevelController
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.togglePlayWhenReady
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

expect val desktopPlaybackInput: Boolean

val LocalDesktopPlaybackInput = compositionLocalOf { desktopPlaybackInput }

internal val playbackRateRange = 0.5f..2.5f
internal const val RATE_STEP = 0.25f

private enum class DragRoute { SEEK, BRIGHTNESS, FULLSCREEN, VOLUME }
private data class GestureToast(val text: String, val sequence: Int)

@Composable
fun PlaybackInput(
    player: MediampPlayer,
    controller: PlayerControllerState,
    scrub: PlaybackScrub,
    preview: MediaProgressFramePreviewState?,
    isFullscreen: Boolean,
    onFullscreenChange: ((Boolean) -> Unit)?,
    brightness: Float,
    onBrightnessChange: ((Float) -> Unit)?,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    durationFallback: Long,
    onCommitSpeed: (Float) -> Unit,
    fastForwardSpeed: Float,
    onToggleDanmaku: () -> Unit,
    onToggleStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = LocalActiveInputSource.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val activity = remember { MutableInteractionSource() }
    val gesture = remember { Any() }
    val rateOwner = remember { Any() }
    val speed = player.features[PlaybackSpeed]
    val audio = player.features[AudioLevelController]
    val volumeLabel = stringResource(Res.string.player_gesture_volume)
    val brightnessLabel = stringResource(Res.string.player_gesture_brightness)
    val playLabel = stringResource(Res.string.player_play)
    val pauseLabel = stringResource(Res.string.player_pause)
    val currentFullscreen by rememberUpdatedState(isFullscreen)
    val requestFullscreen by rememberUpdatedState(onFullscreenChange)
    val changeBrightness by rememberUpdatedState(onBrightnessChange)
    val changeVolume by rememberUpdatedState(onVolumeChange)
    val brightnessValue by rememberUpdatedState(brightness)
    val volumeValue by rememberUpdatedState(volume)
    val fallbackDuration by rememberUpdatedState(durationFallback)
    val savedRate by rememberUpdatedState(onCommitSpeed)
    val acceleration by rememberUpdatedState(fastForwardSpeed)
    val toggleDanmaku by rememberUpdatedState(onToggleDanmaku)
    val toggleStats by rememberUpdatedState(onToggleStats)
    var notification by remember { mutableStateOf<GestureToast?>(null) }
    var noticeSequence by remember { mutableIntStateOf(0) }
    var activitySequence by remember { mutableIntStateOf(0) }
    var heldRate by remember { mutableStateOf<Float?>(null) }
    var keyRepeat by remember { mutableStateOf<Job?>(null) }
    var keyDidAccelerate by remember { mutableStateOf(false) }

    fun showToast(message: String) {
        notification = GestureToast(message, ++noticeSequence)
    }

    fun showControls() {
        controller.toggleFullVisible(true)
        activitySequence++
    }

    fun isMouse(): Boolean =
        source.latest == PointerType.Mouse || (source.latest == PointerType.Unknown && desktopPlaybackInput)

    fun togglePlayback() {
        val playing = player.state.value.playWhenReady
        player.togglePlayWhenReady()
        showToast(if (playing) pauseLabel else playLabel)
    }

    fun updateLevel(target: Float, forAudio: Boolean) {
        val max = if (forAudio) audio?.maxVolume?.takeIf { it > 0f } ?: 1f else 1f
        val level = target.coerceIn(0f, max)
        if (forAudio) {
            audio?.setVolume(level)
            audio?.setMute(false)
            changeVolume(level)
        } else {
            changeBrightness?.invoke(level)
        }
        val label = if (forAudio) volumeLabel else brightnessLabel
        showToast("$label ${(100 * level).roundToInt()}%")
    }

    fun beginFastForward(): Boolean {
        val feature = speed ?: return false
        if (heldRate != null || !player.state.value.playWhenReady) return false
        heldRate = feature.value
        feature.set(acceleration.takeIf { it.isFinite() && it > 0f } ?: 3f)
        controller.setRequestProgressBar(rateOwner)
        return true
    }

    fun endFastForward() {
        heldRate?.let { speed?.set(it) }
        heldRate = null
        controller.cancelRequestProgressBarVisible(rateOwner)
    }

    fun stopKeyboardRepeat() {
        keyRepeat?.cancel()
        keyRepeat = null
        if (keyDidAccelerate) endFastForward()
        keyDidAccelerate = false
    }

    LaunchedEffect(focus) { focus.requestFocus() }
    LaunchedEffect(notification) {
        if (notification != null) {
            delay(650)
            notification = null
        }
    }
    LaunchedEffect(activitySequence, controller.alwaysOn, controller.visibility, source.current) {
        if (controller.visibility == ControllerVisibility.Visible && !controller.alwaysOn &&
            (activitySequence > 0 || source.current == PointerType.Touch || !desktopPlaybackInput)
        ) {
            delay(3_000)
            controller.toggleFullVisible(false)
        }
    }
    DisposableEffect(player) {
        onDispose {
            stopKeyboardRepeat()
            endFastForward()
            controller.cancelRequestProgressBarVisible(gesture)
        }
    }

    val controls = modifier.fillMaxSize()
        .trackActiveInputSource(source)
        .onPreviewKeyEvent { event ->
            if (event.key == Key.Enter || event.key == Key.NumPadEnter) return@onPreviewKeyEvent true
            val pressed = event.type == KeyEventType.KeyDown
            val released = event.type == KeyEventType.KeyUp
            when (event.key) {
                Key.DirectionRight -> {
                    if (pressed && keyRepeat == null) {
                        keyDidAccelerate = false
                        keyRepeat = scope.launch {
                            delay(200)
                            keyDidAccelerate = beginFastForward()
                        }
                    } else if (released) {
                        val skip = !keyDidAccelerate && keyRepeat != null
                        stopKeyboardRepeat()
                        if (skip) player.skip(5_000L)
                    }
                    true
                }
                Key.DirectionLeft -> {
                    if (released) player.skip(-5_000L)
                    true
                }
                Key.DirectionUp, Key.DirectionDown -> {
                    if (pressed) {
                        val sign = if (event.key == Key.DirectionUp) 1f else -1f
                        val change = if (event.isShiftPressed) 0.01f else 0.05f
                        updateLevel((audio?.volume?.value ?: volumeValue) + sign * change, true)
                    }
                    true
                }
                Key.Spacebar, Key.F, Key.B, Key.I -> {
                    if (released) when (event.key) {
                        Key.Spacebar -> togglePlayback()
                        Key.F -> requestFullscreen?.invoke(!currentFullscreen)
                        Key.B -> toggleDanmaku()
                        Key.I -> toggleStats()
                    }
                    true
                }
                Key.A, Key.D, Key.S, Key.One, Key.Two, Key.Three,
                Key.NumPad1, Key.NumPad2, Key.NumPad3 -> {
                    if (speed == null) return@onPreviewKeyEvent false
                    if (released) {
                        val rate = when (event.key) {
                            Key.A -> (speed.value / RATE_STEP).roundToInt() * RATE_STEP - RATE_STEP
                            Key.D -> (speed.value / RATE_STEP).roundToInt() * RATE_STEP + RATE_STEP
                            Key.Two, Key.NumPad2 -> 2f
                            Key.Three, Key.NumPad3 -> 3f
                            else -> 1f
                        }.coerceIn(playbackRateRange)
                        savedRate(rate)
                        showToast("${compactRate(rate)}×")
                    }
                    true
                }
                else -> false
            }
        }
        .focusRequester(focus)
        .onFocusChanged { if (!it.hasFocus) stopKeyboardRepeat() }
        .focusable()
        .pointerInput(player) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val mouse = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                    if (event.type == PointerEventType.Move || event.type == PointerEventType.Enter) {
                        showControls()
                    } else if (event.type == PointerEventType.Scroll && !mouse.isConsumed && mouse.scrollDelta.y != 0f) {
                        val delta = if (mouse.scrollDelta.y < 0) 0.05f else -0.05f
                        updateLevel((audio?.volume?.value ?: volumeValue) + delta, true)
                        mouse.consume()
                    }
                }
            }
        }
        .pointerInput(player) {
            awaitEachGesture {
                val start = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (start.type == PointerType.Mouse) return@awaitEachGesture
                var pointer = start
                var released = false
                val slop = viewConfiguration.touchSlop
                val startedDrag = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        pointer = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == start.id }
                            ?: break
                        if (!pointer.pressed) {
                            released = true
                            break
                        }
                        if ((pointer.position - start.position).getDistance() >= slop) break
                    }
                    true
                }
                if (released) return@awaitEachGesture
                if (startedDrag == null) {
                    if (!beginFastForward()) return@awaitEachGesture
                    try {
                        while (pointer.pressed) {
                            pointer = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == start.id }
                                ?: break
                            pointer.consume()
                        }
                    } finally {
                        endFastForward()
                    }
                    return@awaitEachGesture
                }

                val width = size.width.coerceAtLeast(1)
                val height = size.height.coerceAtLeast(1)
                val offset = pointer.position - start.position
                val route = if (abs(offset.x) > abs(offset.y)) DragRoute.SEEK else when {
                    start.position.x < width / 3f -> DragRoute.BRIGHTNESS
                    start.position.x > width * 2f / 3f -> DragRoute.VOLUME
                    else -> DragRoute.FULLSCREEN
                }
                val duration = player.mediaProperties.value?.durationMillis?.takeIf { it > 0 } ?: fallbackDuration
                if ((route == DragRoute.SEEK && duration <= 0) ||
                    (route == DragRoute.BRIGHTNESS && changeBrightness == null) ||
                    (route == DragRoute.FULLSCREEN && requestFullscreen == null)
                ) return@awaitEachGesture

                val startTime = player.currentPositionMillis.value
                val startVolume = audio?.volume?.value ?: volumeValue
                val startBrightness = brightnessValue
                var fullscreenSent = false
                if (route == DragRoute.SEEK) controller.setRequestProgressBar(gesture)
                try {
                    while (true) {
                        pointer.consume()
                        val delta: Offset = pointer.position - start.position
                        when (route) {
                            DragRoute.SEEK -> {
                                val time = (startTime + (delta.x / width * 97_000).roundToLong()).coerceIn(0, duration)
                                val cancelling = -delta.y > 144.dp.toPx()
                                scrub.preview(time, cancelling)
                                if (!pointer.pressed && !cancelling) player.seekTo(time)
                            }
                            DragRoute.BRIGHTNESS -> updateLevel(startBrightness - 2 * delta.y / height, false)
                            DragRoute.VOLUME -> updateLevel(startVolume - 2 * delta.y / height, true)
                            DragRoute.FULLSCREEN -> if (!fullscreenSent && abs(delta.y) >= 64.dp.toPx()) {
                                fullscreenSent = true
                                requestFullscreen?.invoke(delta.y < 0)
                            }
                        }
                        if (!pointer.pressed) break
                        pointer = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == start.id }
                            ?: break
                    }
                } finally {
                    if (route == DragRoute.SEEK) {
                        scrub.clear()
                        controller.cancelRequestProgressBarVisible(gesture)
                    }
                }
            }
        }
        .combinedClickable(
            interactionSource = activity,
            indication = null,
            onClick = {
                if (isMouse()) togglePlayback()
                else {
                    controller.toggleFullVisible()
                    activitySequence++
                }
                focus.requestFocus()
            },
            onDoubleClick = {
                if (isMouse()) requestFullscreen?.invoke(!currentFullscreen) else togglePlayback()
                focus.requestFocus()
            },
        )

    Box(controls) {
        val gestureSeek = if (controller.visibility != ControllerVisibility.InlineSliderOnly) scrub.position else null
        when {
            scrub.cancelling && gestureSeek != null -> Box(Modifier.align(Alignment.Center)) { SeekCancellationMessage() }
            gestureSeek != null && !isMouse() -> PlaybackPreviewCard(gestureSeek, preview, Modifier.align(Alignment.Center))
            heldRate != null -> ToastText("${compactRate(acceleration)}×", Modifier.align(Alignment.TopCenter).padding(top = 72.dp))
            else -> notification?.let { ToastText(it.text, Modifier.align(Alignment.Center)) }
        }
    }
}

internal fun compactRate(rate: Float): String = rate.toString().removeSuffix(".0")

@Composable
private fun ToastText(label: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}
