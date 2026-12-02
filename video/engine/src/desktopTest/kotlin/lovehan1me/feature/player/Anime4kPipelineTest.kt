package lovehan1me.feature.player

import kotlinx.coroutines.runBlocking
import lovehan1me.player.Res
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Anime4kPipelineTest {
    @Test
    fun bundledModelsProduceValidFramebufferPlans() = runBlocking {
        val expected = listOf(Triple(4, 2, 1), Triple(8, 7, 1), Triple(9, 8, 2))
        Anime4kModel.entries.forEachIndexed { index, model ->
            val source = Res.readBytes("files/shaders/${model.asset}").decodeToString()
            val pipeline = buildAnime4kPipeline(model, source)
            assertEquals(expected[index], Triple(pipeline.passes.size, pipeline.bufferCount, pipeline.outputScale))
            val written = mutableSetOf<Int>()
            pipeline.passes.forEach { pass ->
                assertTrue(written.containsAll(pass.samplers.mapNotNull { it.buffer }), pass.description)
                pass.destination?.let { destination ->
                    assertTrue(destination in 0 until pipeline.bufferCount)
                    assertFalse(pass.samplers.any { it.buffer == destination }, pass.description)
                    written += destination
                }
            }
            assertNull(pipeline.passes.last().destination)
        }
    }

    @Test
    fun smallModelMergesTheLastConvolutionAndOriginalFrame() = runBlocking {
        val model = Anime4kModel.RestoreSmall
        val plan = buildAnime4kPipeline(model, Res.readBytes("files/shaders/${model.asset}").decodeToString())
        val merge = plan.passes.last()
        assertEquals(
            listOf(Anime4kSampler("uFeature0", plan.passes[2].destination), Anime4kSampler("uOriginalSampler")),
            merge.samplers,
        )
        assertTrue(merge.usesTexelSize)
        assertTrue(merge.fragment.contains("#define conv2d_2_tf_texOff(off)"))
    }
}
