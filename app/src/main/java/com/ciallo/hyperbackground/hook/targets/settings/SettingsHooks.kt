package com.ciallo.hyperbackground.hook.targets.settings

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.media.BackgroundImageLoader
import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource
import com.ciallo.hyperbackground.hook.background.config.openFile
import android.content.res.AssetFileDescriptor
import android.graphics.ImageDecoder
import java.util.concurrent.Callable
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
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
        SettingsSurfaceResolver.home(classLoader) { owner ->
            hookHomeFragment(owner)
            com.ciallo.hyperbackground.hook.targets.settings.home.SettingsHomeGridHook.fragment(owner, classLoader)
        }
        DeviceHookPolicy.whenEnabled(HookRuntime.preferences(), DeviceHookPolicy::needsShaderHooks) {
            SettingsSurfaceResolver.device(classLoader) { owner ->
                SettingsSurfaceResolver.resolveController(owner, classLoader)
                hookDeviceFragment(owner, classLoader)
            }
        }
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

    private fun hookHomeFragment(owner: Class<*>) {
        try {
            hookMethod(
                owner,
                "onViewCreated",
                View::class.java,
                Bundle::class.java,
            ) {
                val activity = thisObject!!.callMethod("getActivity")
                if (activity is Activity && activity.javaClass.name == "com.android.settings.MiuiSettings") {
                    val root = args.getOrNull(0) as? View
                    if (root != null) com.ciallo.hyperbackground.hook.targets.settings.home.SettingsHomeGridHook.onViewCreated(thisObject!!, root)
                    applyHome(activity)
                }
            }
        } catch (error: Throwable) {
            logHookError("SettingsFragment", error)
        }
    }

    private fun hookDeviceFragment(owner: Class<*>, classLoader: ClassLoader) {
        try {
            SettingsSurfaceResolver.shaders(owner, classLoader, { method ->
                DeviceShader.start = method.apply { isAccessible = true }
                hookMethod(method, before = { if (shouldSuppressDeviceShader(thisObject)) setResult(null) })
            }, { method ->
                hookMethod(method) {
                    if (DeviceHookPolicy.background(HookRuntime.preferences())) applyDevice(thisObject)
                    else DeviceShader.bind(thisObject)
                }
            })

            hookMethod(
                owner,
                "onViewCreated",
                View::class.java,
                Bundle::class.java
            ) {
                val a = thisObject!!.callMethod("getActivity")
                if (!DeviceHookPolicy.background(HookRuntime.preferences())) {
                    destroyDevice(thisObject, resumeNative = true)
                    if (a is Activity) leaveDevice(a)
                    DeviceShader.bind(thisObject)
                    return@hookMethod
                }
                DeviceShader.releaseInherited(thisObject)
                if (a is Activity) enterDevice(a)
                applyDevice(thisObject)
            }


            hookMethod(owner, "onResume") {
                val fragment = thisObject ?: return@hookMethod
                val a = fragment.callMethod("getActivity")
                if (!DeviceHookPolicy.background(HookRuntime.preferences())) {
                    destroyDevice(thisObject, resumeNative = true)
                    if (a is Activity) leaveDevice(a)
                    DeviceShader.bind(thisObject)
                    return@hookMethod
                }
                DeviceShader.releaseInherited(thisObject)
                if (a is Activity) enterDevice(a)
                applyDevice(fragment)
                if (a is Activity) PageRandomRefreshHook.requestDevice(a, fragment)
            }

            hookMethod(owner, "onStop") {
                stopDevice(thisObject)
            }

            hookMethod(owner, "onDestroyView") { DeviceShader.release(thisObject) }
            hookMethod(owner, "onDestroy") {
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
                com.ciallo.hyperbackground.hook.targets.settings.appearance.SettingsAppearanceApplier.rememberContext(app)
                val context = app as Context
                val prefs = HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
                    ?: return@hookMethod
                if (!DeviceHookPolicy.background(prefs) || !prefs.getBoolean("device_background_preload", false)) return@hookMethod
                Thread {
                    runCatching {
                        val source = HookBackgroundSource.query(context, BackgroundContract.DEVICE)
                        if (source.exists && !source.isVideo() && !source.mime.equals("image/gif", true)) {
                            BackgroundImageLoader.load(context.resources, source.imageCacheKey(), source.zoom, {
                                ImageDecoder.createSource(Callable {
                                    AssetFileDescriptor(source.openFile(), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
                                })
                            }) { result -> result.exceptionOrNull()?.let { logHookError("preload device background", it) } }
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
