package com.ciallo.hyperbackground.appearance

/** Independent edge optics, optional base tint, and touch-local deformation. */
data class LiquidGlassParams(
    val touchWave: Boolean = true,
    val refractionStrength: Int = 55,
    val edgeWidthDp: Int = 12,
    val baseColorArgb: Int = 0x00FFFFFF,
    val touchStrength: Int = 100,
    val touchRangeDp: Int = 72,
    val edgeConcentration: Int = 75,
    val edgeHighlight: Boolean = false,
    val blurRadiusDp: Int = 0,
    val highlightStrength: Int = 100,
    val highlightWidth: Int = 100,
    val dispersionStrength: Int = 0,
) {
    val touchEnabled: Boolean get() = touchWave && touchStrength > 0

    val needsBackdrop: Boolean get() = refractionStrength > 0 || touchEnabled || blurRadiusDp > 0

    val highlightEnabled: Boolean get() = edgeHighlight && highlightStrength > 0
    // 100% retains the original sub-dp reflection lip.
    val highlightWidthDp: Float get() = .95f * (highlightWidth / 100f)

    fun normalized() = copy(
        blurRadiusDp = blurRadiusDp.coerceIn(0, MAX_BLUR_DP),
        refractionStrength = refractionStrength.coerceIn(0, 100),
        edgeWidthDp = edgeWidthDp.coerceIn(1, 40),
        touchStrength = touchStrength.coerceIn(0, 200),
        touchRangeDp = touchRangeDp.coerceIn(32, 144),
        edgeConcentration = edgeConcentration.coerceIn(0, 100),
        highlightStrength = highlightStrength.coerceIn(0, 200),
        highlightWidth = highlightWidth.coerceIn(20, 400),
        dispersionStrength = dispersionStrength.coerceIn(0, MAX_DISPERSION_STRENGTH),
    )

    fun encode() = normalized().let {
        val legacy = "${it.touchWave},${it.refractionStrength},${it.edgeWidthDp},${it.baseColorArgb},${it.touchStrength},${it.touchRangeDp},${it.edgeConcentration},${it.edgeHighlight},${it.blurRadiusDp},${it.highlightStrength},${it.highlightWidth}"
        // Retain the legacy record when dispersion is off, including for backups.
        if (it.dispersionStrength == 0) legacy else "$legacy,${it.dispersionStrength}"
    }

    companion object {
        const val MAX_BLUR_DP = 24
        const val MAX_DISPERSION_STRENGTH = 100
        fun decode(raw: String?): LiquidGlassParams {
            val defaults = LiquidGlassParams()
            // Older 3/6/8/9/11-field records keep their original optics and highlight defaults.
            val fields = raw?.split(',') ?: return defaults
            if (fields.size !in listOf(3, 6, 8, 9, 11, 12)) return defaults
            return LiquidGlassParams(
                touchWave = fields[0].toBooleanStrictOrNull() ?: defaults.touchWave,
                refractionStrength = fields[1].toIntOrNull() ?: defaults.refractionStrength,
                edgeWidthDp = fields[2].toIntOrNull() ?: defaults.edgeWidthDp,
                baseColorArgb = fields.getOrNull(3)?.toIntOrNull() ?: defaults.baseColorArgb,
                touchStrength = fields.getOrNull(4)?.toIntOrNull() ?: defaults.touchStrength,
                touchRangeDp = fields.getOrNull(5)?.toIntOrNull() ?: defaults.touchRangeDp,
                edgeConcentration = fields.getOrNull(6)?.toIntOrNull() ?: defaults.edgeConcentration,
                edgeHighlight = fields.getOrNull(7)?.toBooleanStrictOrNull() ?: defaults.edgeHighlight,
                blurRadiusDp = fields.getOrNull(8)?.toIntOrNull() ?: defaults.blurRadiusDp,
                highlightStrength = fields.getOrNull(9)?.toIntOrNull() ?: defaults.highlightStrength,
                highlightWidth = fields.getOrNull(10)?.toIntOrNull() ?: defaults.highlightWidth,
                dispersionStrength = fields.getOrNull(11)?.toIntOrNull() ?: defaults.dispersionStrength,
            ).normalized()
        }
    }
}
