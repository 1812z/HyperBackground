package com.ciallo.hyperbackground.hook.targets.calendar

import android.app.Activity
import android.animation.ValueAnimator
import android.view.View
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layer.applyLayer
import com.ciallo.hyperbackground.hook.background.layer.removeLayer
import com.ciallo.hyperbackground.hook.background.layer.stopLayer
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import java.util.WeakHashMap

/** Xiaomi Calendar phone homepage only. No event provider or private calendar data is accessed. */
internal object CalendarHooks {
    private const val HOME = "com.android.calendar.homepage.AllInOneActivity"
    private const val SESSION = "hb_calendar_background_layer"
    private val screens = WeakHashMap<Activity, CalendarScreen>()
    private var materials = false

    fun install(classLoader: ClassLoader) {
        val home = runCatching { Class.forName(HOME, false, classLoader) }.getOrNull() ?: return
        // Match only declared callbacks. An unknown build must never fall back to hooking Activity.
        fun after(name: String, block: (Activity) -> Unit) {
            val method = runCatching { home.getDeclaredMethod(name) }.getOrNull() ?: return
            hookMethod(method) {
                val activity = thisObject as? Activity ?: return@hookMethod
                if (activity.packageName == BackgroundContract.PACKAGE_CALENDAR) block(activity)
            }
        }
        after("onResume") { activity ->
            val screen = screens.getOrPut(activity) { CalendarScreen(activity) }
            val allowed = globalWallpaperAllowedFor(activity.packageName)
            if (allowed) {
                applyLayer(activity, BackgroundContract.CALENDAR, SESSION, false)
                PageRandomRefreshHook.requestCalendar(activity)
            } else removeWallpaper(activity)
            screen.start(materials, allowed && layer(activity)?.media?.isReady == true)
        }
        after("onStop") { activity ->
            screens.remove(activity)?.dispose()
            stopLayer(activity, SESSION)
        }
        after("onDestroy") { activity ->
            screens.remove(activity)?.dispose()
            removeWallpaper(activity)
        }
    }

    fun onBackgroundReady(activity: Activity) {
        screens[activity]?.start(materials, globalWallpaperAllowedFor(activity.packageName))
    }

    fun enableMaterials(classLoader: ClassLoader) {
        materials = true
        // This ROM drives collapse using translation, not a height/layout callback. Watch only
        // these two declared setters while card material is enabled; no frame polling.
        for (name in arrayOf(CalendarSchema.MOTION, CalendarSchema.PANEL)) {
            val setter = runCatching {
                Class.forName(name, false, classLoader)
                    .getDeclaredMethod("setTranslationY", Float::class.javaPrimitiveType)
            }.getOrNull() ?: continue
            MaterialHookDomains.card.hook(HookRuntime.module(), setter).intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View
                if (view != null) screens.values.firstOrNull { it.ownsMotion(view) }?.movePlate()
                result
            }
        }
        // The year pager may be laid out after the host global layout. Verify the stable
        // native class and signature, and request one pre-draw scan after its real layout.
        runCatching {
            val type = classLoader.loadClass(CalendarSchema.YEAR)
            val layout = type.getDeclaredMethod("onLayout", Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            MaterialHookDomains.card.hook(HookRuntime.module(), layout).intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View
                if (view != null) screens.values.forEach { it.yearLayoutChanged(view) }
                result
            }
        }
        CalendarNativeTransition.install(classLoader)
        refreshMaterials()
    }

    fun nativeTransition(owner: View, animator: ValueAnimator, toWeek: Boolean) {
        screens.values.firstOrNull { it.ownsTransition(owner) }?.nativeTransition(animator, toWeek)
    }

    fun disableMaterials() {
        materials = false
        refreshMaterials()
    }

    fun refreshMaterials() {
        screens.toMap().forEach { (activity, screen) ->
            if (materials) screen.afterSharedRefresh()
            val allowed = globalWallpaperAllowedFor(activity.packageName)
            if (!allowed) removeWallpaper(activity)
            screen.start(materials, allowed && layer(activity)?.media?.isReady == true)
        }
    }

    private fun layer(activity: Activity) = activity.getAdditionalInstanceField(SESSION) as? LayerSession
    private fun removeWallpaper(activity: Activity) {
        layer(activity)?.let { removeLayer(activity, SESSION, it) }
    }
}
