package com.ciallo.hyperbackground.hook.lifecycle

import com.ciallo.hyperbackground.hook.background.applyGlobal
import com.ciallo.hyperbackground.hook.background.stopGlobal
import com.ciallo.hyperbackground.hook.background.destroyGlobal

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.view.View
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import java.util.Collections
import java.util.WeakHashMap

internal object FrameworkLifecycleHooks {
    // One pending first-frame application per Activity, shared across module instances.
    private val PENDING_GLOBAL: MutableMap<Activity, Runnable> =
        Collections.synchronizedMap(WeakHashMap())

    private val activeActivities = Collections.synchronizedMap(WeakHashMap<Activity, Unit>())

    /** Snapshot for an explicit material toggle; no extra hooks and no retained strong roots. */
    fun activeDecorViews(): List<View> =
        synchronized(activeActivities) { activeActivities.keys.toList() }.mapNotNull { activity ->
            if (activity.isFinishing || activity.isDestroyed) null
            else activity.window?.peekDecorView()?.takeIf { it.isAttachedToWindow }
        }

    private fun rememberActivity(activity: Activity) {
        if (activity.packageName == HookRuntime.targetPackage && !activity.isFinishing && !activity.isDestroyed) {
            activeActivities[activity] = Unit
        }
    }

    fun install(packageName: String?, classLoader: ClassLoader) {
        hookGlobalActivities()
        hookInstrumentationLifecycle()
        hookKnownPackageLifecycle(packageName, classLoader)
        if (packageName == com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.PACKAGE)
            com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.discoverPanelOwner(classLoader)
        if (packageName == BackgroundContract.PACKAGE_SECURITY_CENTER) {
            com.ciallo.hyperbackground.hook.targets.security.search.SecuritySearchBackdrop.install(classLoader)
        }
    }

    private fun hookInstrumentationLifecycle() {
        try {
            hookMethod(
                Instrumentation::class.java,
                "callActivityOnCreate",
                Activity::class.java,
                Bundle::class.java
            ) {
                val activity = args[0] as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
            }
            hookMethod(Instrumentation::class.java, "callActivityOnResume", Activity::class.java) {
                val activity = args[0] as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
                PageRandomRefreshHook.requestGlobal(activity)
            }
        } catch (error: Throwable) {
            logHookError("Instrumentation lifecycle", error)
        }
    }

    private fun hookGlobalActivities() {
        try {
            hookMethod(Activity::class.java, "onCreate", Bundle::class.java) {
                val activity = thisObject as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
            }
            hookMethod(Activity::class.java, "onPostCreate", Bundle::class.java) {
                val activity = thisObject as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
            }
            hookMethod(Activity::class.java, "onResume") {
                val activity = thisObject as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
            }
            hookMethod(Activity::class.java, "onContentChanged") {
                val activity = thisObject as? Activity ?: return@hookMethod
                applyGlobalNow(activity)
            }
            hookMethod(Activity::class.java, "onStop") {
                val activity = thisObject as? Activity ?: return@hookMethod
                activeActivities.remove(activity)
                stopGlobal(activity)
            }
            hookMethod(Activity::class.java, "onDestroy") {
                val activity = thisObject as? Activity ?: return@hookMethod
                activeActivities.remove(activity)
                destroyGlobal(activity)
            }
        } catch (error: Throwable) {
            logHookError("Global Activities", error)
        }
    }

    private fun hookKnownPackageLifecycle(packageName: String?, classLoader: ClassLoader) {
        var className: String? = null
        when (packageName) {
            BackgroundContract.PACKAGE_PHONE ->
                className = "com.android.phone.settings.BaseActivity"
            BackgroundContract.PACKAGE_ACCOUNT ->
                className = "com.xiaomi.account.ui.BaseActivity"
            BackgroundContract.PACKAGE_THEME_MANAGER ->
                className = "com.android.thememanager.basemodule.base.AbstractBaseActivity"
        }
        if (className == null) return
        try {
            hookMethod(className, classLoader, "onCreate", Bundle::class.java) {
                val activity = thisObject as? Activity ?: return@hookMethod
                rememberActivity(activity)
                scheduleGlobal(activity)
            }
            HookRuntime.log("[HyperBackground] precise lifecycle hook=$className")
        } catch (error: Throwable) {
            // The launcher settings class can be supplied by a shared native runtime and
            // may not declare onCreate itself. Framework lifecycle hooks remain active.
            logHookError("precise lifecycle $className", error)
        }
    }

    // 内容层刚 inflate 完成（onContentChanged）时同步挂背景，赶在第一帧绘制之前，
    // 避免先绘制原生底色、再于下一帧 post 补背景造成的黑/白闪。挂载失败时退回异步兜底。
    private fun applyGlobalNow(activity: Activity) {
        if (activity.isFinishing) return
        // BaseIRRCActivity.setContentView(U()) is immediately followed by N(): native N
        // selects content.getChildAt(0) to apply the status/action-bar insets. Do not insert
        // wallpaper until the native onCreate stack has returned, or it pads our media instead.
        if (activity.packageName == com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.PACKAGE) {
            scheduleGlobal(activity)
            return
        }
        try {
            applyGlobal(activity)
        } catch (_: Throwable) {
            scheduleGlobal(activity)
        }
    }

    private fun scheduleGlobal(activity: Activity) {
        if (activity.isFinishing) return
        try {
            // Do not force PhoneWindow.installDecor while the Activity's base onCreate
            // is still returning. The real content callback applies synchronously;
            // instrumentation/post-create/resume cover builds without that callback.
            val decor = activity.window?.peekDecorView() ?: return
            synchronized(PENDING_GLOBAL) {
                if (PENDING_GLOBAL.containsKey(activity)) return
                val task = Runnable {
                    synchronized(PENDING_GLOBAL) { PENDING_GLOBAL.remove(activity) }
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        applyGlobal(activity)
                    }
                }
                PENDING_GLOBAL[activity] = task
                decor.post(task)
            }
        } catch (_: Throwable) {
            applyGlobal(activity)
        }
    }
}
