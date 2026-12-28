package com.ciallo.hyperbackground.hook.materials.render

import com.ciallo.hyperbackground.appearance.SoftGlassParams

internal fun customizeParams(source: FloatArray, config: SoftGlassParams): FloatArray {
    val params = source.clone()
    fun scale(index: Int, configured: Double, divisor: Float = 100f) {
        val original = params[index]
        params[index] = if (original == 0f) configured.toFloat()
        else original * (1f + configured.toFloat() / divisor)
    }
    scale(4, config.softLight, 10f)
    params[5] = (1f + config.saturation.toFloat() / 100f).coerceIn(.5f, 1.5f)
    scale(6, config.brightness)
    scale(7, config.darker)
    // Keep the OEM width finite and positive even if an unchecked model reaches the renderer.
    val shapeWidth = config.shapeEdgeWidth.takeIf { it.isFinite() }
        ?.coerceIn(-50.0, SoftGlassParams.SHAPE_EDGE_WIDTH_MAX) ?: 0.0
    scale(19, shapeWidth)
    scale(20, config.shapeEdgePower)
    scale(21, config.edgeThickness)
    // Signed channel: -10 removes edge light, values below -10 darken it.
    scale(23, config.reflectionLighten, 10f)
    scale(24, config.reflection)
    scale(28, config.directionalLightIntensity)
    scale(32, config.refraction)
    scale(33, config.backgroundSaturation)
    scale(34, config.backgroundBrightness)
    scale(35, config.burn)
    if (!config.highlight) {
        params[24] = 0f
        params[28] = 0f
    }
    // Xiaomi's expanded token also mixes a fixed white inner layer through channels
    // 15/16. Keeping it after clearing the RGB tint is what makes the island look
    // opaque gray, so zero it for cards. The palette tint is drawn by the group's
    // display list or the standalone View's native background instead of shader
    // channels 11-14.
    params[11] = 0f
    params[12] = 0f
    params[13] = 0f
    params[14] = 0f
    params[15] = 0f
    params[16] = 0f
    return params
}
