package com.ciallo.hyperbackground.appearance

/**
 * 柔光玻璃材质参数（42 参 shader 的自定义通道，语义见 docs/soft-glass-api.md），
 * 默认值对齐 HyperIsland 灵动岛材质。浅色/深色各存一份，深色可整体跟随浅色。
 */
data class SoftGlassParams(
    val blurRadiusDp: Int = 35,
    val softLight: Double = 0.0,
    val saturation: Double = 0.0,
    val brightness: Double = 0.0,
    val darker: Double = 0.0,
    val transparency: Double = -0.57,
    val burn: Double = 0.0,
    val refraction: Double = 0.0,
    val edgeThickness: Double = 0.8,
    val reflection: Double = 0.0,
    val directionalLightIntensity: Double = 1.0,
    val backgroundSaturation: Double = 0.0,
    val backgroundBrightness: Double = 0.04,
    val shapeEdgeWidth: Double = 0.0,
    val shapeEdgePower: Double = 0.0,
    val reflectionLighten: Double = 0.0,
    val highlight: Boolean = true,
    val syncHyperLight: Boolean = false,
    val touchGlow: Boolean = false,
    val blendColorArgb: Int? = null,
    val touchGlowSize: Int = 175,
    val touchGlowIntensity: Int = 130,
) {
    companion object {
        // Native channel 19 (shapeEdgePx): +100 doubles the baseline width.
        const val SHAPE_EDGE_WIDTH_MAX = 100.0
    }
}

/** SharedPreferences 不支持嵌套对象，管道符编码为单键字符串，保留旧版 14 段顺序，新参数追加在末尾。 */
internal fun SoftGlassParams.encodeSoftGlass(): String = StringBuilder().apply {
    append(blurRadiusDp)
    append('|').append(softLight)
    append('|').append(saturation)
    append('|').append(brightness)
    append('|').append(darker)
    append('|').append(transparency)
    append('|').append(burn)
    append('|').append(refraction)
    append('|').append(edgeThickness)
    append('|').append(reflection)
    append('|').append(directionalLightIntensity)
    append('|').append(backgroundSaturation)
    append('|').append(backgroundBrightness)
    append('|').append(if (highlight) 1 else 0)
    append('|').append(shapeEdgeWidth)
    append('|').append(shapeEdgePower)
    append('|').append(reflectionLighten)
    append('|').append(if (syncHyperLight) 1 else 0)
    append('|').append(if (touchGlow) 1 else 0)
    append('|').append(blendColorArgb?.toString().orEmpty())
    append('|').append(touchGlowSize)
    append('|').append(touchGlowIntensity)
}.toString()

internal fun decodeSoftGlass(raw: String?): SoftGlassParams {
    val defaults = SoftGlassParams()
    val parts = raw?.split('|') ?: return defaults
    if (parts.size !in setOf(14, 17, 18, 20, 22)) return defaults
    fun decimal(index: Int, fallback: Double, max: Double = 50.0): Double =
        parts.getOrNull(index)?.toDoubleOrNull()?.adjustment(fallback, max) ?: fallback
    return SoftGlassParams(
        blurRadiusDp = parts[0].toIntOrNull()?.coerceIn(0, 80) ?: defaults.blurRadiusDp,
        softLight = decimal(1, defaults.softLight),
        saturation = decimal(2, defaults.saturation),
        brightness = decimal(3, defaults.brightness),
        darker = decimal(4, defaults.darker),
        transparency = decimal(5, defaults.transparency),
        burn = decimal(6, defaults.burn),
        refraction = decimal(7, defaults.refraction),
        edgeThickness = decimal(8, defaults.edgeThickness),
        reflection = decimal(9, defaults.reflection),
        directionalLightIntensity = decimal(10, defaults.directionalLightIntensity),
        backgroundSaturation = decimal(11, defaults.backgroundSaturation),
        backgroundBrightness = decimal(12, defaults.backgroundBrightness),
        shapeEdgeWidth = decimal(14, defaults.shapeEdgeWidth, SoftGlassParams.SHAPE_EDGE_WIDTH_MAX),
        shapeEdgePower = decimal(15, defaults.shapeEdgePower),
        reflectionLighten = decimal(16, defaults.reflectionLighten),
        highlight = when (parts[13]) { "0" -> false; "1" -> true; else -> defaults.highlight },
        syncHyperLight = parts.getOrNull(17) == "1",
        touchGlow = parts.getOrNull(18) == "1",
        blendColorArgb = parts.getOrNull(19)?.toIntOrNull(),
        touchGlowSize = (parts.getOrNull(20)?.toIntOrNull() ?: defaults.touchGlowSize).coerceIn(50, 300),
        touchGlowIntensity = (parts.getOrNull(21)?.toIntOrNull() ?: defaults.touchGlowIntensity).coerceIn(0, 200),
    )
}

private fun Double.adjustment(default: Double, max: Double = 50.0): Double =
    if (isFinite()) coerceIn(-50.0, max) else default

private val softGlassDefaults = SoftGlassParams()

internal fun SoftGlassParams.normalized() = copy(
    touchGlowSize = touchGlowSize.coerceIn(50, 300),
    touchGlowIntensity = touchGlowIntensity.coerceIn(0, 200),
    blurRadiusDp = blurRadiusDp.coerceIn(0, 80),
    softLight = softLight.adjustment(softGlassDefaults.softLight),
    saturation = saturation.adjustment(softGlassDefaults.saturation),
    brightness = brightness.adjustment(softGlassDefaults.brightness),
    darker = darker.adjustment(softGlassDefaults.darker),
    transparency = transparency.adjustment(softGlassDefaults.transparency),
    burn = burn.adjustment(softGlassDefaults.burn),
    refraction = refraction.adjustment(softGlassDefaults.refraction),
    shapeEdgeWidth = shapeEdgeWidth.adjustment(softGlassDefaults.shapeEdgeWidth, SoftGlassParams.SHAPE_EDGE_WIDTH_MAX),
    shapeEdgePower = shapeEdgePower.adjustment(softGlassDefaults.shapeEdgePower),
    reflectionLighten = reflectionLighten.adjustment(softGlassDefaults.reflectionLighten),
    edgeThickness = edgeThickness.adjustment(softGlassDefaults.edgeThickness),
    reflection = reflection.adjustment(softGlassDefaults.reflection),
    directionalLightIntensity = directionalLightIntensity.adjustment(softGlassDefaults.directionalLightIntensity),
    backgroundSaturation = backgroundSaturation.adjustment(softGlassDefaults.backgroundSaturation),
    backgroundBrightness = backgroundBrightness.adjustment(softGlassDefaults.backgroundBrightness),
)
