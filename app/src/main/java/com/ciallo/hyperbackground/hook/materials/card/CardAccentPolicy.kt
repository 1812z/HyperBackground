package com.ciallo.hyperbackground.hook.materials.card

internal object CardAccentPolicy {
    fun alpha(color: Int): Int = ((color ushr 24) * 100 + 127) / 255
    // The OEM changes connected labels to light ink. A stronger translucent fill on
    // light pages keeps those labels distinct without turning the material opaque.
    fun connectedAlpha(color: Int, night: Boolean): Int =
        ((color ushr 24) * (if (night) 140 else 184) + 127) / 255

    fun scaleAlpha(alpha: Int, multiplier: Int): Int =
        (alpha.coerceIn(0, 255) * multiplier.coerceIn(0, 255) + 127) / 255

    fun connectedTint(color: Int, sourceAlpha: Int, night: Boolean): Int =
        (color and 0xffffff) or (scaleAlpha(connectedAlpha(color, night), sourceAlpha) shl 24)

    fun tint(color: Int): Int = (color and 0xffffff) or (alpha(color) shl 24)

    fun matches(color: Int, accent: Int, error: Int?): Boolean {
        val rgb = color and 0xffffff
        if (color ushr 24 < 32 || rgb != (accent and 0xffffff) || error != null && rgb == (error and 0xffffff)) return false
        val r = rgb ushr 16
        val g = (rgb ushr 8) and 255
        val b = rgb and 255
        return maxOf(r, g, b) - minOf(r, g, b) >= 24
    }
}
