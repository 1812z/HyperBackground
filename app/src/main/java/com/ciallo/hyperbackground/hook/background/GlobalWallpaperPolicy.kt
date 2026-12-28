package com.ciallo.hyperbackground.hook.background

import android.content.SharedPreferences
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_GLOBAL_WALLPAPER
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_LAYOUT_CLEANUP
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES

/**
 * 「全局壁纸」通道的开关快照：组件作用域的总开关 + 软件作用域的整包/按组件禁用集合。
 * 读的是 settings_appearance 的远端 SharedPreferences，跨进程读取开销大，所以进程内缓存，
 * 并挂变更监听刷新（与动态材质同一套键）。
 */
private data class GlobalWallpaperConfig(
    val enabled: Boolean = true,
    val cleanupEnabled: Boolean = false,
    val disabledPackages: Set<String> = emptySet(),
    val disabledComponents: Set<String> = emptySet(),
)

@Volatile
private var globalWallpaperCache: GlobalWallpaperConfig? = null
private var globalWallpaperPrefs: SharedPreferences? = null

private val globalWallpaperListener =
    SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == KEY_COMPONENT_GLOBAL_WALLPAPER ||
            key == KEY_COMPONENT_LAYOUT_CLEANUP ||
            key == KEY_APP_SCOPE_DISABLED || key == KEY_APP_COMPONENT_DISABLED
        ) {
            globalWallpaperCache = readGlobalWallpaper(prefs)
        }
    }

private fun readGlobalWallpaper(prefs: SharedPreferences) = GlobalWallpaperConfig(
    enabled = prefs.getBoolean(KEY_COMPONENT_GLOBAL_WALLPAPER, true),
    cleanupEnabled = prefs.getBoolean(KEY_COMPONENT_LAYOUT_CLEANUP, false),
    disabledPackages = prefs.getStringSet(KEY_APP_SCOPE_DISABLED, emptySet())
        ?.toSet().orEmpty(),
    disabledComponents = prefs.getStringSet(KEY_APP_COMPONENT_DISABLED, emptySet())
        ?.toSet().orEmpty(),
)

private fun globalWallpaperConfig(): GlobalWallpaperConfig {
    globalWallpaperCache?.let { return it }
    val prefs = HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
        ?: return GlobalWallpaperConfig()
    val loaded = readGlobalWallpaper(prefs)
    if (globalWallpaperPrefs == null) {
        globalWallpaperPrefs = prefs
        prefs.registerOnSharedPreferenceChangeListener(globalWallpaperListener)
    }
    globalWallpaperCache = loaded
    return loaded
}

/**
 * 「全局壁纸」是否对该进程生效：组件作用域总开关 → 软件作用域整包开关 → 该包该组件的单独开关。
 * 包名为空（框架进程未上报）时只受总开关约束。
 */
internal fun globalWallpaperAllowedFor(packageName: String?): Boolean {
    val config = globalWallpaperConfig()
    if (!config.enabled) return false
    val pkg = packageName ?: return true
    if (pkg in config.disabledPackages) return false
    return ComponentKeys.encode(ComponentKeys.GLOBAL_WALLPAPER, pkg) !in config.disabledComponents
}

internal fun layoutCleanupAllowedFor(packageName: String): Boolean {
    val config = globalWallpaperConfig()
    return config.cleanupEnabled && config.enabled && packageName !in config.disabledPackages &&
        ComponentKeys.encode(ComponentKeys.GLOBAL_WALLPAPER, packageName) !in config.disabledComponents &&
        ComponentKeys.encode(ComponentKeys.LAYOUT_CLEANUP, packageName) !in config.disabledComponents
}
