package lovehan1me.video.player.ui.progress

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.openani.mediamp.features.PreviewFrame

internal actual fun PreviewFrame.toImageBitmap(): ImageBitmap {
    val rgba = ByteArray(pixels.size * 4)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val offset = index * 4
        rgba[offset] = (pixel ushr 16).toByte()
        rgba[offset + 1] = (pixel ushr 8).toByte()
        rgba[offset + 2] = pixel.toByte()
        rgba[offset + 3] = (pixel ushr 24).toByte()
    }
    val bitmap = Bitmap()
    bitmap.installPixels(
        ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL),
        rgba,
        width * 4,
    )
    return bitmap.asComposeImageBitmap()
}

internal actual fun Error.isFramePreviewLinkageError(): Boolean = this is LinkageError
