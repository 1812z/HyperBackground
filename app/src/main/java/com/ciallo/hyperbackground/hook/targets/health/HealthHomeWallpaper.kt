package com.ciallo.hyperbackground.hook.targets.health

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

/** Mi Fitness embeds React surfaces that reject View.setBackground. Only insert our own
 * layer into the verified native home layout; no subtree walks or host background mutations. */
internal object HealthHomeWallpaper {
    private val leases = mutableMapOf<ViewGroup, Lease>()

    fun install(loader: ClassLoader) {
        HealthRnHomeWallpaper.install(loader)
        val attach = try {
            Class.forName(HealthHomePolicy.COORDINATOR, false, loader).getDeclaredMethod("onAttachedToWindow")
        } catch (_: ReflectiveOperationException) { return }
        hookMethod(attach) {
            val host = thisObject as? ViewGroup ?: return@hookMethod
            val activity = owner(host.context) ?: return@hookMethod
            if (!eligible(activity) || !isHomeSurface(host)) return@hookMethod
            // Wait until native attach/layout dispatch ends before inserting our child.
            host.post {
                if (host.isAttachedToWindow && host !in leases && eligible(activity) && isHomeSurface(host)) {
                    Lease(activity, host).also { leases[host] = it; it.start() }
                }
            }
        }
    }

    private fun owner(context: Context): Activity? {
        var c = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            val next = c.baseContext ?: return null
            if (next === c) return null
            c = next
        }
        return null
    }

    private fun eligible(a: Activity) = !a.isDestroyed && !a.isFinishing &&
        a.packageName == HealthHomePolicy.PACKAGE &&
        HealthHomePolicy.ownsHome(a.javaClass.name, a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)

    private fun id(v: View): String? = if (v.id <= 0) null else try {
        if (v.resources.getResourcePackageName(v.id) == HealthHomePolicy.PACKAGE)
            v.resources.getResourceEntryName(v.id) else null
    } catch (_: Resources.NotFoundException) { null }

    private fun isHomeSurface(host: ViewGroup): Boolean {
        val parent = host.parent as? ViewGroup ?: return false
        var appBar = false
        var frame = false
        for (i in 0 until host.childCount) {
            val v = host.getChildAt(i)
            if (v.javaClass.name == "com.google.android.material.appbar.AppBarLayout" && id(v) == "app_bar") appBar = true
            if (v.javaClass == FrameLayout::class.java && id(v) == "fl_container") frame = true
        }
        return HealthHomePolicy.ownsSurface(host.javaClass.name, id(host), parent.javaClass.name, id(parent), appBar, frame)
    }

    private class Lease(val owner: Activity, val host: ViewGroup) :
        View.OnAttachStateChangeListener, Application.ActivityLifecycleCallbacks {
        private var media: BackgroundMediaView? = null
        fun start() {
            host.addOnAttachStateChangeListener(this)
            owner.application.registerActivityLifecycleCallbacks(this)
            refresh()
        }

        private fun refresh() {
            if (!eligible(owner) || !globalWallpaperAllowedFor(owner.packageName)) { clear(); return }
            PageRandomRefreshHook.requestGlobal(owner)
            val source = HookBackgroundSource.query(owner, BackgroundContract.GLOBAL)
            if (!source.exists) { clear(); return }
            if (media?.sourceKey() == source.cacheKey()) { media?.onHostResume(); return }
            clear()
            // Draw above the verified native page color, below the existing app bar and content.
            // The original layout, backgrounds, React children and touch targets are unchanged.
            media = BackgroundMediaView(owner, source).also {
                host.addView(it, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }

        private fun clear() {
            val previous = media ?: return
            media = null
            if (previous.parent === host) host.removeView(previous)
            previous.dispose()
        }

        private fun close() {
            if (leases.remove(host) !== this) return
            host.removeOnAttachStateChangeListener(this)
            owner.application.unregisterActivityLifecycleCallbacks(this)
            clear()
        }

        override fun onActivityResumed(a: Activity) { if (a === owner) refresh() }
        override fun onActivityStopped(a: Activity) { if (a === owner) media?.onHostStop() }
        override fun onActivityDestroyed(a: Activity) { if (a === owner) close() }
        override fun onViewDetachedFromWindow(v: View) { close() }
        override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityPaused(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onViewAttachedToWindow(v: View) = Unit
    }
}