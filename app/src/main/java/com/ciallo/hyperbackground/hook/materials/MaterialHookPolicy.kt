package com.ciallo.hyperbackground.hook.materials

/** Only enable a costly family when one of its consumers needs it. */
internal data class MaterialHookPolicy(val card: Boolean, val top: Boolean, val bottom: Boolean) {
    companion object {
        fun resolve(
            scoped: Boolean,
            customCard: Boolean,
            topButtonMaterial: Boolean,
            topClear: Boolean,
            topBlur: Boolean,
            bottomClear: Boolean,
            bottomGradient: Boolean,
            sheetMaterial: Boolean = false,
        ) = MaterialHookPolicy(
            card = scoped && customCard,
            top = scoped && (
                topClear || (topBlur && !(bottomGradient && !bottomClear)) ||
                    topButtonMaterial || (customCard && sheetMaterial)
                ),
            bottom = scoped && (bottomClear || bottomGradient),
        )
    }
}