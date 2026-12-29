package com.ciallo.hyperbackground.background.config

internal object SettingsHomeLayoutConfig {
    const val MODE = "settings_home_layout_mode"
    const val HEIGHT = "settings_home_tile_height_dp"
    const val DEVICE_INFO = "settings_home_device_info"
    const val SYSTEM = 0
    const val DOUBLE = 1
    const val DEFAULT_DP = 68
    const val MIN_DP = 56
    const val MAX_DP = 112
    fun height(value: Int) = value.coerceIn(MIN_DP, MAX_DP)
}
