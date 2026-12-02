package lovehan1me.video.player.ui.progress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.FramePreview
import org.openani.mediamp.features.PreviewFrame

@Stable
class MediaProgressFramePreviewState(
    private val fetchFrame: suspend (Long) -> ImageBitmap?,
    private val debounceMillis: Long = 50,
    private val positionGridMillis: Long = 2_000,
    private val cacheSize: Int = 8,
) {
    private val recentFrames = LinkedHashMap<Long, ImageBitmap>()
    private var mediaRevision = 0
    private var requestedPosition: Long? = null

    var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var isAvailable by mutableStateOf(true)
        private set

    suspend fun requestFrame(positionMillis: Long) {
        if (!isAvailable) return
        val position = framePosition(positionMillis)
        requestedPosition = position
        resolveFrame(position, debounceMillis)?.let {
            if (requestedPosition == position) frame = it
        }
    }

    suspend fun prewarm(positionMillis: Long) {
        resolveFrame(framePosition(positionMillis), 0)
    }

    fun onMediaChanged() {
        mediaRevision++
        requestedPosition = null
        recentFrames.clear()
        frame = null
    }

    private fun framePosition(position: Long): Long {
        val bounded = position.coerceAtLeast(0)
        return if (positionGridMillis > 0) bounded - bounded % positionGridMillis else bounded
    }

    private suspend fun resolveFrame(position: Long, waitMillis: Long): ImageBitmap? {
        if (!isAvailable) return null
        recentFrames.remove(position)?.let {
            recentFrames[position] = it
            return it
        }
        val revision = mediaRevision
        if (waitMillis > 0) delay(waitMillis)
        if (revision != mediaRevision || !isAvailable) return null
        val decoded = try {
            fetchFrame(position)
        } catch (failure: Error) {
            if (!failure.isFramePreviewLinkageError()) throw failure
            isAvailable = false
            onMediaChanged()
            return null
        } ?: return null
        if (revision != mediaRevision || !isAvailable) return null
        if (cacheSize > 0) {
            recentFrames[position] = decoded
            if (recentFrames.size > cacheSize) recentFrames.remove(recentFrames.keys.first())
        }
        return decoded
    }
}

@Composable
fun rememberMediaProgressFramePreviewState(player: MediampPlayer): MediaProgressFramePreviewState? {
    val decoder = player.features[FramePreview] ?: return null
    val density = LocalDensity.current
    val width = with(density) { 192.dp.roundToPx() }
    val height = with(density) { 128.dp.roundToPx() }
    val preview = remember(decoder, width, height) {
        MediaProgressFramePreviewState(
            fetchFrame = { time -> decoder.getPreviewFrame(time, width, height)?.toImageBitmap() },
        )
    }
    LaunchedEffect(player, preview) {
        player.mediaData.collectLatest { current ->
            preview.onMediaChanged()
            if (current != null) {
                try {
                    preview.prewarm(player.currentPositionMillis.value)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A temporary decoder error can be retried during an interaction.
                }
            }
        }
    }
    return preview.takeIf { it.isAvailable }
}

internal expect fun PreviewFrame.toImageBitmap(): ImageBitmap
internal expect fun Error.isFramePreviewLinkageError(): Boolean
