package lovehan1me.feature.player

internal enum class Anime4kModel(
    val asset: String,
    val convolutionCount: Int,
    val outputScale: Int,
) {
    RestoreSmall("Anime4K_Restore_CNN_S.glsl", 3, 1),
    RestoreMedium("Anime4K_Restore_CNN_M.glsl", 7, 1),
    UpscaleMedium("Anime4K_Upscale_CNN_x2_M.glsl", 7, 2),
}

internal data class Anime4kSampler(val name: String, val buffer: Int? = null)

internal data class Anime4kPass(
    val description: String,
    val fragment: String,
    val samplers: List<Anime4kSampler>,
    val destination: Int?,
    val usesTexelSize: Boolean = false,
    val usesInputSize: Boolean = false,
)

internal data class Anime4kPipeline(
    val passes: List<Anime4kPass>,
    val bufferCount: Int,
    val outputScale: Int,
)

internal fun buildAnime4kPipeline(model: Anime4kModel, source: String): Anime4kPipeline {
    val sections = readAnime4kPasses(source)
    val depthToSpace = model.outputScale > 1
    val combineIndex = model.convolutionCount
    val expected = combineIndex + if (depthToSpace) 2 else 1
    require(sections.size == expected) { "${model.asset} requires $expected shader passes, found ${sections.size}" }

    val layerNames = List(combineIndex, ::anime4kFeatureName)
    val combine = sections[combineIndex]
    val features = combine.bindings.filterNot { it == "MAIN" }
    val mergeOriginal = "MAIN" in combine.bindings
    val mergeUsesOffsets = "_texOff(" in combine.body
    require(features.isNotEmpty() && features.all(layerNames::contains)) {
        "Unknown feature bindings in ${model.asset}: $features"
    }

    val passes = mutableListOf<Anime4kPass>()
    val saved = mutableMapOf<String, Int>()
    var previous: Int? = null
    var bufferCount = 0
    fun freeBuffer(excluded: Collection<Int>, input: Int? = null): Int {
        val slot = (0..bufferCount).first { it !in excluded && it != input }
        bufferCount = maxOf(bufferCount, slot + 1)
        return slot
    }

    for (index in layerNames.indices) {
        val layer = layerNames[index]
        val inputName = if (index == 0) "MAIN" else layerNames[index - 1]
        // Only features used in the merge remain live until that pass.
        val target = freeBuffer(saved.values, previous)
        passes += Anime4kPass(
            description = layer,
            fragment = anime4kConvPrologue(inputName) + sections[index].body + ANIME4K_MAIN_EPILOGUE,
            samplers = listOf(Anime4kSampler("uTexSampler", previous)),
            destination = target,
            usesTexelSize = true,
        )
        if (layer in features) saved[layer] = target
        previous = target
    }

    val mergeBuffer = if (depthToSpace) freeBuffer(saved.values) else null
    val mergeSamplers = features.mapIndexed { i, feature ->
        Anime4kSampler("uFeature$i", saved.getValue(feature))
    }
    passes += Anime4kPass(
        description = "merge features",
        fragment = anime4kCombinePrologue(features, mergeOriginal, mergeUsesOffsets) +
            combine.body + ANIME4K_MAIN_EPILOGUE,
        samplers = if (mergeOriginal) mergeSamplers + Anime4kSampler("uOriginalSampler") else mergeSamplers,
        destination = mergeBuffer,
        usesTexelSize = mergeUsesOffsets,
    )

    if (mergeBuffer != null) {
        passes += Anime4kPass(
            description = "rearrange pixels",
            fragment = anime4kDepthToSpacePrologue() + sections.last().body + ANIME4K_MAIN_EPILOGUE,
            samplers = listOf(Anime4kSampler("uFeatureSampler", mergeBuffer), Anime4kSampler("uOriginalSampler")),
            destination = null,
            usesTexelSize = true,
            usesInputSize = true,
        )
    }
    return Anime4kPipeline(passes, bufferCount, model.outputScale)
}
