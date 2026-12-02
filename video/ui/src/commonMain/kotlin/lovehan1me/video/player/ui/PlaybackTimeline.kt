package lovehan1me.video.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import lovehan1me.video.player.ui.progress.MediaProgressFramePreviewState
import lovehan1me.video.ui.Res
import lovehan1me.video.ui.player_seek_release_to_cancel
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.Buffering
import org.openani.mediamp.features.chapters
import kotlin.math.roundToLong

@Stable
class PlaybackScrub {
    var position by mutableStateOf<Long?>(null)
        private set
    var cancelling by mutableStateOf(false)
        private set

    fun preview(position: Long, cancelling: Boolean) {
        this.position = position
        this.cancelling = cancelling
    }

    fun clear() {
        position = null
        cancelling = false
    }
}

fun playbackTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val minuteSeconds = "${seconds / 60 % 60}:${(seconds % 60).toString().padStart(2, '0')}"
    return if (seconds >= 3600) "${seconds / 3600}:${minuteSeconds.padStart(5, '0')}" else minuteSeconds
}

@Composable
fun PlaybackTimeLabel(player: MediampPlayer, durationFallback: Long, scrub: PlaybackScrub) {
    val position by player.currentPositionMillis.collectAsStateWithLifecycle()
    val media by player.mediaProperties.collectAsStateWithLifecycle()
    val current = playbackTime(scrub.position ?: position)
    val total = playbackTime(media?.durationMillis?.takeIf { it > 0 } ?: durationFallback)
    Text("$current / $total", style = MaterialTheme.typography.labelMedium, maxLines = 1)
}

@Composable
fun PlaybackTimeline(
    player: MediampPlayer,
    durationFallback: Long,
    state: PlayerControllerState,
    scrub: PlaybackScrub,
    preview: MediaProgressFramePreviewState?,
    onSeek: (Long) -> Unit,
    interactive: Boolean,
    showHoverImage: Boolean,
    modifier: Modifier = Modifier,
) {
    val position by player.currentPositionMillis.collectAsStateWithLifecycle()
    val media by player.mediaProperties.collectAsStateWithLifecycle()
    val duration = media?.durationMillis?.takeIf { it > 0 } ?: durationFallback
    val buffered = player.features[Buffering]?.bufferedPositionMillis?.collectAsStateWithLifecycle(0L)?.value ?: 0L
    val chapters = player.chapters?.collectAsStateWithLifecycle(emptyList())?.value.orEmpty()
    val requester = remember { Any() }
    var hover by remember(player) { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val currentDuration by rememberUpdatedState(duration)
    val enabled = interactive && duration > 0

    fun fraction(value: Long): Float = if (duration > 0) (value.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
    val played = fraction(scrub.position ?: position)
    val loaded = fraction(buffered)
    val color = MaterialTheme.colorScheme.primary
    var track = Modifier.fillMaxSize()
    if (enabled) {
        track = track.progressSemantics(played).semantics {
            setProgress { fraction ->
                seek((fraction.coerceIn(0f, 1f) * duration).roundToLong())
                true
            }
        }.pointerInput(player) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Exit) {
                        hover = null
                    } else if (event.type == PointerEventType.Move || event.type == PointerEventType.Enter) {
                        event.changes.firstOrNull { it.type == PointerType.Mouse }?.let {
                            hover = (it.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }.pointerInput(player) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val viaTouch = down.type != PointerType.Mouse
                var change = down
                if (viaTouch) state.setRequestInlineProgressSlider(requester)
                try {
                    while (true) {
                        val target = (change.position.x.toDouble() / size.width.coerceAtLeast(1))
                            .coerceIn(0.0, 1.0) * currentDuration
                        val cancelled = viaTouch && down.position.y - change.position.y > 144.dp.toPx()
                        scrub.preview(target.roundToLong(), cancelled)
                        if (!change.pressed) {
                            if (!cancelled) seek(target.roundToLong())
                            break
                        }
                        change = awaitPointerEvent().changes.firstOrNull { it.id == down.id && !it.isConsumed } ?: break
                        change.consume()
                    }
                } finally {
                    scrub.clear()
                    if (viaTouch) state.cancelRequestInlineProgressSlider(requester)
                }
            }
        }
    }
    BoxWithConstraints(modifier.height(if (interactive) 26.dp else 8.dp), contentAlignment = Alignment.CenterStart) {
        Canvas(track) {
            val thumb = if (interactive) 4.dp.toPx() else 0f
            val start = thumb
            val width = (size.width - 2 * start).coerceAtLeast(0f)
            val y = center.y
            val stroke = if (interactive) 4.dp.toPx() else 2.dp.toPx()
            fun segment(end: Float, color: Color) {
                if (end > 0f) drawLine(color, Offset(start, y), Offset(start + width * end, y), stroke, StrokeCap.Round)
            }
            segment(1f, Color.White.copy(alpha = 0.24f))
            segment(loaded, Color.White.copy(alpha = 0.55f))
            segment(played, color)
            for (chapter in chapters) {
                val x = start + width * fraction(chapter.offsetMillis)
                drawLine(Color.White.copy(alpha = 0.75f), Offset(x, y - stroke), Offset(x, y + stroke), 1.dp.toPx())
            }
            if (interactive) drawCircle(color, thumb, Offset(start + width * played, y))
        }
        val mouseTime = hover?.let { (it * duration).roundToLong() }
        val captionTime = if (!interactive) null else if (showHoverImage) scrub.position ?: mouseTime else mouseTime
        if (captionTime != null) {
            val captionWidth = minOf(maxWidth, 168.dp)
            val target = (maxWidth * fraction(captionTime) - captionWidth / 2)
                .coerceIn(0.dp, (maxWidth - captionWidth).coerceAtLeast(0.dp))
            Box(Modifier.offset(x = target, y = if (preview?.frame == null) (-28).dp else (-120).dp)
                .width(captionWidth).wrapContentSize(Alignment.BottomCenter, unbounded = true).zIndex(1f)) {
                PlaybackPreviewCard(captionTime, preview)
            }
        }
    }
}

@Composable
fun PlaybackPreviewCard(position: Long, preview: MediaProgressFramePreviewState?, modifier: Modifier = Modifier) {
    LaunchedEffect(position, preview) {
        try {
            preview?.requestFrame(position)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the timestamp available if the next frame could not be decoded.
        }
    }
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            preview?.frame?.let { frame ->
                Image(
                    bitmap = frame,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(88.dp),
                )
            }
            Text(playbackTime(position), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun SeekCancellationMessage() {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(stringResource(Res.string.player_seek_release_to_cancel), Modifier.padding(12.dp))
    }
}
