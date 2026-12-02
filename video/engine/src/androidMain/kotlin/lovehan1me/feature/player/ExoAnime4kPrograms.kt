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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lovehan1me.player.Res

private val modelReadLock = Mutex()
private val models = mutableMapOf<Anime4kModel, Anime4kPipeline>()

@OptIn(UnstableApi::class)
internal suspend fun loadAnime4kEffect(model: Anime4kModel): GlEffect {
    val pipeline = modelReadLock.withLock {
        models.getOrPut(model) {
            buildAnime4kPipeline(model, Res.readBytes("files/shaders/${model.asset}").decodeToString())
        }
    }
    return object : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
            Media3Anime4kProgram(pipeline)
    }
}

@OptIn(UnstableApi::class)
private class Media3Anime4kProgram(
    private val pipeline: Anime4kPipeline,
) : BaseGlShaderProgram(true, 1) {
    private data class Buffer(val texture: Int, val framebuffer: Int)
    private data class Draw(val pass: Anime4kPass, val program: GlProgram)

    private val draws = compilePipeline()
    private val buffers = mutableListOf<Buffer>()
    private val mediaFramebuffer = IntArray(1)
    private var input: Size? = null

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val nextInput = Size(inputWidth, inputHeight)
        if (input != nextInput) {
            input = null
            try {
                releaseBuffers()
                repeat(pipeline.bufferCount) { buffers.add(createBuffer(nextInput)) }
                val dimensions = floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat())
                val texel = floatArrayOf(1f / dimensions[0], 1f / dimensions[1])
                for ((pass, program) in draws) {
                    if (pass.usesTexelSize) program.setFloatsUniform("uTexelSize", texel)
                    if (pass.usesInputSize) program.setFloatsUniform("uInputSize", dimensions)
                }
                input = nextInput
            } catch (failure: GlUtil.GlException) {
                runCatching { releaseBuffers() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw VideoFrameProcessingException("Could not configure Anime4K frame buffers", failure)
            }
        }
        return Size(inputWidth * pipeline.outputScale, inputHeight * pipeline.outputScale)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val size = checkNotNull(input) { "Anime4K needs input dimensions before drawing" }
        val outputWidth = size.width * pipeline.outputScale
        val outputHeight = size.height * pipeline.outputScale
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, mediaFramebuffer, 0)
        try {
            for ((pass, program) in draws) {
                val slot = pass.destination
                if (slot == null) {
                    GlUtil.focusFramebufferUsingCurrentContext(mediaFramebuffer[0], outputWidth, outputHeight)
                } else {
                    GlUtil.focusFramebufferUsingCurrentContext(buffers[slot].framebuffer, size.width, size.height)
                }
                program.use()
                for ((unit, sampler) in pass.samplers.withIndex()) {
                    val texture = sampler.buffer?.let { buffers[it].texture } ?: inputTexId
                    program.setSamplerTexIdUniform(sampler.name, texture, unit)
                }
                program.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
            }
        } catch (failure: GlUtil.GlException) {
            throw VideoFrameProcessingException(failure, presentationTimeUs)
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, mediaFramebuffer[0])
            GLES20.glViewport(0, 0, outputWidth, outputHeight)
        }
    }

    override fun release() {
        val cleanup = buildList<() -> Unit> {
            add(::releaseBuffers)
            draws.forEach { add(it.program::delete) }
            add { super.release() }
        }
        try {
            releaseAll(cleanup)
        } catch (failure: GlUtil.GlException) {
            throw VideoFrameProcessingException("Could not release Anime4K resources", failure)
        }
    }

    private fun compilePipeline(): List<Draw> {
        val programs = mutableListOf<Draw>()
        var description = "vertex shader"
        try {
            for (pass in pipeline.passes) {
                description = pass.description
                val shader = GlProgram(FRAME_QUAD_VERTEX, pass.fragment)
                programs += Draw(pass, shader)
                shader.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), 4)
            }
        } catch (failure: GlUtil.GlException) {
            programs.asReversed().forEach { draw ->
                runCatching { draw.program.delete() }.exceptionOrNull()?.let(failure::addSuppressed)
            }
            throw VideoFrameProcessingException("Could not compile Anime4K pass $description", failure)
        }
        return programs
    }

    private fun createBuffer(size: Size): Buffer {
        val texture = GlUtil.createTexture(size.width, size.height, true)
        return try {
            Buffer(texture, GlUtil.createFboForTexture(texture))
        } catch (failure: GlUtil.GlException) {
            runCatching { GlUtil.deleteTexture(texture) }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    private fun releaseBuffers() {
        val old = buffers.toList()
        buffers.clear()
        releaseAll(buildList {
            for (buffer in old) {
                add { GlUtil.deleteFbo(buffer.framebuffer) }
                add { GlUtil.deleteTexture(buffer.texture) }
            }
        })
    }
}

private fun releaseAll(actions: List<() -> Unit>) {
    var firstFailure: Exception? = null
    for (action in actions) {
        try {
            action()
        } catch (failure: Exception) {
            val first = firstFailure
            if (first == null) firstFailure = failure else first.addSuppressed(failure)
        }
    }
    firstFailure?.let { throw it }
}

private const val FRAME_QUAD_VERTEX = """#version 100
attribute vec4 aFramePosition;
varying highp vec2 vTexSamplingCoord;

void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = (aFramePosition.xy + vec2(1.0)) * 0.5;
}
"""
