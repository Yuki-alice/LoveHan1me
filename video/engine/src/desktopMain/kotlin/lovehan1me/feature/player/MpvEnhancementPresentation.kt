package lovehan1me.feature.player

import lovehan1me.video.contract.VideoEnhancementLevels

internal fun mpvEnhancementPresentation(level: Int, windows: Boolean): Map<String, String> {
    if (level == VideoEnhancementLevels.OFF) return emptyMap()
    val quality = level == VideoEnhancementLevels.QUALITY
    return buildMap {
        // The CNN shaders do the reconstruction. These filters cover the remaining
        // resizing of luma and chroma to the viewport.
        put("scale", if (quality) "ewa_lanczossharp" else "spline36")
        put("dscale", "mitchell")
        put("cscale", "spline36")
        put("scale-antiring", if (quality) "0.65" else "0.35")
        put("dscale-antiring", "0.0")
        put("correct-downscaling", "yes")
        put("sigmoid-upscaling", "yes")
        put("linear-downscaling", "yes")

        // Retain the lightweight Windows path. A fine deband pass on other
        // desktop platforms smooths the small gradients left by the CNN.
        put("deband-threshold", "24")
        put("deband-range", "12")
        put("deband-iterations", "1")
        put("deband-grain", "0")
        put("deband", if (windows) "no" else "yes")
    }
}
