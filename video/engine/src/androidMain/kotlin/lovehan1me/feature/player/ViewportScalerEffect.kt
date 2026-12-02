package lovehan1me.feature.player

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lovehan1me.player.Res

@OptIn(UnstableApi::class)
internal class ViewportScalerEffect(
    private val vertexSource: String,
    private val fragmentSource: String,
    private val viewportWidth: Int,
    private val viewportHeight: Int,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        try {
            val shader = GlProgram(vertexSource, fragmentSource)
            try {
                shader.setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                )
                return BicubicViewportProgram(shader, Size(viewportWidth, viewportHeight))
            } catch (failure: GlUtil.GlException) {
                runCatching { shader.delete() }
                throw failure
            }
        } catch (failure: GlUtil.GlException) {
            throw VideoFrameProcessingException("Could not initialize bicubic viewport shader", failure)
        }
    }
}

@OptIn(UnstableApi::class)
private class BicubicViewportProgram(
    private val shader: GlProgram,
    private val viewport: Size,
) : BaseGlShaderProgram(true, 1) {
    private val sourceDimensions = FloatArray(2)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        sourceDimensions[0] = inputWidth.toFloat()
        sourceDimensions[1] = inputHeight.toFloat()

        val width = viewport.width
        val height = viewport.height
        val scaledWidth = width.toLong() * inputHeight
        val scaledHeight = height.toLong() * inputWidth
        return if (scaledWidth <= scaledHeight) {
            Size(width, ((scaledWidth + inputWidth / 2) / inputWidth).toInt().coerceAtLeast(1))
        } else {
            Size(((scaledHeight + inputHeight / 2) / inputHeight).toInt().coerceAtLeast(1), height)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            with(shader) {
                use()
                setFloatsUniform("uInputSize", sourceDimensions)
                setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                bindAttributesAndUniforms()
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (failure: GlUtil.GlException) {
            throw VideoFrameProcessingException(failure, presentationTimeUs)
        }
    }

    override fun release() {
        try {
            shader.delete()
        } catch (failure: GlUtil.GlException) {
            throw VideoFrameProcessingException("Could not release bicubic viewport shader", failure)
        } finally {
            super.release()
        }
    }
}


private val viewportShaderLock = Mutex()
private var viewportShaders: Pair<String, String>? = null

@OptIn(UnstableApi::class)
internal suspend fun loadScalerSources(): Pair<String, String> = viewportShaderLock.withLock {
    viewportShaders?.let { return@withLock it }
    val directory = "files/shaders/exo-effects"
    val sources = try {
        Res.readBytes("$directory/viewport_bicubic.vert").decodeToString() to
            Res.readBytes("$directory/viewport_bicubic.frag").decodeToString()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        throw VideoFrameProcessingException("Could not read viewport shaders", failure)
    }
    viewportShaders = sources
    sources
}
