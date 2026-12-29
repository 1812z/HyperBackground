package com.ciallo.hyperbackground.hook.targets.settings

/** The original shader stays intact until both the active window and wallpaper are ready. */
internal object DeviceShaderReadiness {
    fun canHide(
        identityCurrent: Boolean,
        frameReady: Boolean,
        wallpaperInWindow: Boolean,
        effectInWindow: Boolean,
        fragmentInWindow: Boolean,
    ): Boolean = identityCurrent && frameReady && wallpaperInWindow && effectInWindow && fragmentInWindow
}
