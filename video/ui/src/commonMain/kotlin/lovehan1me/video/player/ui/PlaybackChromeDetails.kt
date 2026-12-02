package lovehan1me.video.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import lovehan1me.video.ui.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.PlaybackSpeed
import kotlin.time.Clock

@Composable
fun PlaybackClock(modifier: Modifier = Modifier) {
    val label by produceState("") {
        while (true) {
            val time = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).time
            value = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
            delay((60 - time.second) * 1_000L)
        }
    }
    Text(label, modifier, style = MaterialTheme.typography.labelMedium)
}

@Composable
fun PlaybackDiagnosticsPanel(player: MediampPlayer, modifier: Modifier = Modifier) {
    val lines by produceState(emptyList<Pair<StringResource, String>>(), player) {
        while (true) {
            val media = player.mediaProperties.value
            value = buildList {
                add(Res.string.player_stats_backend to (player.impl::class.simpleName ?: "mediamp"))
                add(Res.string.player_stats_state to player.state.value.toString())
                media?.title?.let { add(Res.string.player_stats_media_title to it) }
                add(Res.string.player_stats_progress to "${playbackTime(player.currentPositionMillis.value)} / ${playbackTime(media?.durationMillis ?: 0L)}")
                val width = media?.videoWidth
                val height = media?.videoHeight
                if (width != null && height != null) add(Res.string.player_stats_resolution to "$width × $height")
                player.features[PlaybackSpeed]?.value?.let { add(Res.string.player_stats_playback_speed to "${compactRate(it)}×") }
            }
            delay(750L)
        }
    }
    Surface(
        modifier.widthIn(max = 360.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(stringResource(Res.string.player_stats_title), style = MaterialTheme.typography.titleSmall)
            lines.forEach { (name, value) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(name), style = MaterialTheme.typography.labelMedium)
                    Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun PlaybackVolumeRail(value: Float, maximum: Float, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val fraction = (value / maximum).coerceIn(0f, 1f)
    val rail = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    val fill = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier.fillMaxSize().padding(10.dp)
            .progressSemantics(value, 0f..maximum)
            .semantics {
                setProgress {
                    change(it.coerceIn(0f, maximum))
                    true
                }
            }
            .pointerInput(maximum) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var point = down
                    while (true) {
                        change((1f - point.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f) * maximum)
                        point.consume()
                        if (!point.pressed) break
                        point = awaitPointerEvent().changes.firstOrNull { it.id == down.id && !it.isConsumed } ?: break
                    }
                }
            },
    ) {
        val bottom = Offset(center.x, size.height)
        val marker = Offset(center.x, size.height * (1f - fraction))
        drawLine(rail, bottom, Offset(center.x, 0f), 4.dp.toPx(), StrokeCap.Round)
        drawLine(fill, bottom, marker, 4.dp.toPx(), StrokeCap.Round)
        drawCircle(fill, 5.dp.toPx(), marker)
    }
}
