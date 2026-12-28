package com.ciallo.hyperbackground.hook.targets.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.appearance.APPEARANCE_SLOT_DEVICE
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
import com.ciallo.hyperbackground.hook.targets.settings.appearance.SettingsAppearanceSources
import com.ciallo.hyperbackground.hook.targets.settings.appearance.SettingsBackgroundView
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.runtime.bridge.callMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

internal object SettingsHooks {
    fun install(classLoader: ClassLoader) {
        // 「配置」栏目 - 设置页软件入口：往设置首页 Header 列表插入模块条目。
        SettingsHomeEntryHook.install(classLoader)
        // 搜索框材质由动态管线负责；搜索结果的页面遮罩仍是 Settings 专属层，
        // 输入文字时会被反复显示，必须单独保持透明以免盖住主页背景。
        SettingsSearchMaskOverride.install(classLoader)
        hookHomeActivity(classLoader)
        hookHomeFragment(classLoader)
        hookDeviceFragment(classLoader)
        hookApplicationPreload()
    }

    private fun hookHomeActivity(classLoader: ClassLoader) {
        try {
            hookMethod(
                "com.android.settings.MiuiSettings",
                classLoader,
                "onCreate",
                Bundle::class.java
            ) {
                val activity = thisObject as? Activity ?: return@hookMethod
                applyHome(activity)
            }
            hookMethod("com.android.settings.MiuiSettings", classLoader, "onResume") {
                val activity = thisObject as? Activity ?: return@hookMethod
                applyHome(activity)
                PageRandomRefreshHook.requestHome(activity)
            }
            hookMethod("com.android.settings.MiuiSettings", classLoader, "onStop") {
                val activity = thisObject as? Activity ?: return@hookMethod
                stopHome(activity)
            }
        } catch (error: Throwable) {
            logHookError("MiuiSettings", error)
        }
    }

    private fun hookHomeFragment(classLoader: ClassLoader) {
        try {
            hookMethod(
                "com.android.settings.SettingsFragment",
                classLoader,
                "onViewCreated",
                View::class.java,
                Bundle::class.java,
            ) {
                val activity = thisObject!!.callMethod("getActivity")
                if (activity is Activity && activity.javaClass.name == "com.android.settings.MiuiSettings") {
                    applyHome(activity)
                }
            }
        } catch (error: Throwable) {
            logHookError("SettingsFragment", error)
        }
    }

    private fun hookDeviceFragment(classLoader: ClassLoader) {
        val className = "com.android.settings.device.MiuiMyDeviceSettings"
        try {
            hookMethod(
                className, classLoader, "startRuntimeShader", Boolean::class.javaPrimitiveType!!,
                before = {
                    if (shouldSuppressDeviceShader(thisObject)) setResult(null)
                })

            hookMethod(
                className,
                classLoader,
                "onViewCreated",
                View::class.java,
                Bundle::class.java
            ) {
                val a = thisObject!!.callMethod("getActivity")
                if (a is Activity) enterDevice(a)
                applyDevice(thisObject)
            }

            hookMethod(className, classLoader, "setDeviceShaderBackground") {
                applyDevice(thisObject)
            }

            hookMethod(className, classLoader, "onResume") {
                val fragment = thisObject ?: return@hookMethod
                val a = fragment.callMethod("getActivity")
                if (a is Activity) enterDevice(a)
                applyDevice(fragment)
                if (a is Activity) PageRandomRefreshHook.requestDevice(a, fragment)
            }

            hookMethod(className, classLoader, "onStop") {
                stopDevice(thisObject)
            }

            hookMethod(className, classLoader, "onDestroy") {
                val a = thisObject!!.callMethod("getActivity")
                destroyDevice(thisObject)
                if (a is Activity) leaveDevice(a)
            }
        } catch (error: Throwable) {
            logHookError("MiuiMyDeviceSettings", error)
        }
    }

    // 预加载：hook Application.onCreate，进程启动后立即异步解码「我的设备」背景图入缓存，
    // 使用户进入页面时第一帧即可命中缓存同步显示自定义背景，消除黑帧。
    // 仅当用户在模块设置里开启了「背景预加载」开关时生效；视频背景不预加载（需 SurfaceTexture）。
    private fun hookApplicationPreload() {
        try {
            hookMethod(Application::class.java, "onCreate") {
                val app = thisObject as? Application ?: return@hookMethod
                val context = app as Context
                val prefs = HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
                    ?: return@hookMethod
                if (!prefs.getBoolean("device_background_preload", false)) return@hookMethod
                Thread {
                    runCatching {
                        val source =
                            SettingsAppearanceSources.query(context, APPEARANCE_SLOT_DEVICE)
                        if (source.exists && !source.isVideo) {
                            SettingsBackgroundView.preload(context, source)
                        }
                    }.onFailure { error -> logHookError("preload device background", error) }
                }.start()
            }
            HookRuntime.log("[HyperBackground] Installed Application.onCreate preload hook")
        } catch (error: Throwable) {
            logHookError("Application.onCreate preload", error)
        }
    }
}
