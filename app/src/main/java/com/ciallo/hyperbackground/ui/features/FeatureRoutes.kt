package com.ciallo.hyperbackground.ui.features

/** Stable identifiers shared by Home, Features and the saved navigation stack. */
internal object FeatureRoutes {
    const val BACKGROUNDS = "feature/backgrounds"
    const val APP_BACKGROUND = "feature/background-app/"
    fun appBackground(packageName: String) = APP_BACKGROUND + packageName
    const val SETTINGS_APP = "feature/settings-app"
    const val MODULE_ENTRY = "feature/settings-app/module-entry"
    const val SETTINGS_HOME = "feature/settings-app/background"
    const val CONTACTS_APP = "feature/contacts"
    const val SMS_APP = "feature/messages"
    const val CALENDAR_APP = "feature/calendar"
    const val DEVICE_CARD = "feature/settings-app/device-card"
    const val DEVICE_INFO = "feature/settings-app/device-info"
    const val RANDOM = "feature/random"
    const val TOP = "feature/gradient/top"
    const val BOTTOM = "feature/gradient/bottom"
    const val COLOR_ADJUSTMENT = "feature/color-adjustment"
    const val COLOR_APP = "feature/color-adjustment/"
    fun appColor(packageName: String) = COLOR_APP + packageName
    const val CARD_MATERIAL = "feature/card-material"
    const val CARD_CUSTOMIZATION = "feature/card-customization"
    // Legacy restored routes open the unified material editor. No UI links remain.
    const val SOFT_GLASS = "feature/card-material/parameters"
    const val COMPONENTS = "feature/card-material/components"
    const val APP_SCOPE = "feature/app-scope"
    const val APP_COMPONENTS = "feature/app-components/"
    const val SCOPE_DETAIL = "feature/app-scope/"
    fun scope(packageName: String) = SCOPE_DETAIL + packageName
}
