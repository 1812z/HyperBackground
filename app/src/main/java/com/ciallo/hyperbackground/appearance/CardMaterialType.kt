package com.ciallo.hyperbackground.appearance

internal fun resolveCardMaterialType(
    lightEnabled: Boolean, lightMode: Int, darkMode: Int?, followsLight: Boolean, dark: Boolean,
): Int {
    val light = if (lightEnabled) lightMode.coerceIn(CARD_BACKGROUND_COLOR, CARD_BACKGROUND_SOFT_GLASS)
        else CARD_BACKGROUND_SYSTEM
    return if (dark && !followsLight) darkMode?.takeIf { it in CARD_BACKGROUND_SYSTEM..CARD_BACKGROUND_SOFT_GLASS } ?: light
        else light
}
