package com.ciallo.hyperbackground.hook.targets.contacts.dialpad

import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.LiquidGlassParams
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import kotlin.math.roundToInt

/** Custom dialpad images use a separate session; only the default panel adopts glass. */
internal sealed interface DialpadMaterial {
    data object Native : DialpadMaterial
    data class Soft(val config: SoftGlassParams, val tint: Int) : DialpadMaterial
    data class Liquid(val config: LiquidGlassParams) : DialpadMaterial

    companion object {
        // Only ARGB tint alpha is scaled; preserve RGB and the native glass carrier's alpha=1.
        fun withPanelOpacity(color: Int, opacity: Float): Int =
            (color and 0x00FFFFFF) or (((color ushr 24) * opacity.coerceIn(0f, 1f)).roundToInt() shl 24)

        fun resolve(palette: DynamicMaterialPalette, night: Boolean, pkg: String): DialpadMaterial {
            val p = palette.forNight(night)
            if (!p.enabledFor(pkg, ComponentKeys.STANDALONE_CARD)) return Native
            val dark = night && !p.darkFollowsLight
            return when (p.mode) {
                CARD_BACKGROUND_SOFT_GLASS -> Soft(if (dark) p.darkGlass else p.lightGlass,
                    if (dark) p.darkFrost else p.lightFrost)
                CARD_BACKGROUND_LIQUID -> Liquid(if (dark) p.darkLiquidGlass else p.lightLiquidGlass)
                else -> Native
            }
        }
    }
}
