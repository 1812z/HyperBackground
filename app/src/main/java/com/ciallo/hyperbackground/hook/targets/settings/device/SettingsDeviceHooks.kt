package com.ciallo.hyperbackground.hook.targets.settings.device

import com.ciallo.hyperbackground.appearance.DEVICE_PROFILE_PREFERENCES
import com.ciallo.hyperbackground.appearance.DeviceProfileSettings
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
import com.ciallo.hyperbackground.appearance.toDeviceProfileSettings
import com.ciallo.hyperbackground.hook.targets.settings.appearance.SettingsAppearanceApplier
import com.ciallo.hyperbackground.hook.targets.settings.appearance.SettingsAppearanceSources

import com.ciallo.hyperbackground.hook.targets.settings.SettingsSurfaceResolver
import com.ciallo.hyperbackground.hook.targets.settings.DeviceHookPolicy
import android.content.SharedPreferences
import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.Log
import android.view.View
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/** Hooks only Settings' presentation models; no system property is written. */
internal class SettingsDeviceHooks(private val module: XposedModule) {
    fun onPackageLoaded(param: PackageLoadedParam) {
        if (!param.isFirstPackage || param.packageName != SETTINGS_PACKAGE) return
        val appearancePreferences = module.getRemotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
        SettingsAppearanceSources.initialize(appearancePreferences)
        val preferences = module.getRemotePreferences(DEVICE_PROFILE_PREFERENCES)
        runCatching {
            val loader = param.defaultClassLoader
            installAppearanceHooks(loader)
            DeviceHookPolicy.whenEnabled(preferences, { it.getBoolean("profile_enabled", false) }) {
                installCardBindingHook(loader, preferences)
                installDirectDetailHooks(loader, preferences)
            }
            DeviceHookPolicy.whenEnabled(appearancePreferences, DeviceHookPolicy::appearance) {
                installDeviceAppearanceHooks(loader)
            }
            DeviceHookPolicy.whenEnabled(appearancePreferences, DeviceHookPolicy::logo) {
                installPersistentLogoHooks()
                installLogoResourceHooks()
            }
        }.onFailure { error ->
            module.log(Log.ERROR, TAG, "Could not install Settings device-profile hooks", error)
        }
    }

    private fun installPersistentTextColorHooks() {
        runCatching {
            listOf(
                TextView::class.java.getMethod("setTextColor", Int::class.javaPrimitiveType),
                TextView::class.java.getMethod("setTextColor", ColorStateList::class.java),
            ).forEachIndexed { index, method ->
                module.hook(method)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-appearance:text-color-$index")
                .intercept { chain ->
                    val view = chain.thisObject as? TextView
                        ?: return@intercept chain.proceed()
                    val isStateList = method.parameterTypes[0] == ColorStateList::class.java
                    val original = chain.getArg(0)
                    val replacement = SettingsAppearanceApplier.overrideTextColor(view, original, isStateList)
                    if (replacement === original) chain.proceed()
                    else chain.proceedWith(chain.thisObject, arrayOf(replacement))
                }
            }
            module.log(Log.INFO, TAG, "Installed persistent Settings text-color hooks")
        }.onFailure { error ->
            module.log(Log.WARN, TAG, "Could not hook Settings text colors", error)
        }
    }

    private fun installPersistentLogoHooks() {
        runCatching {
            module.hook(ImageView::class.java.getMethod("setImageDrawable", Drawable::class.java))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-appearance:logo-drawable")
                .intercept { chain ->
                    val view = chain.thisObject as? ImageView
                    val replacement = view?.let(SettingsAppearanceApplier::logoReplacement)
                    if (replacement != null) chain.proceedWith(arrayOf(replacement)) else chain.proceed()
                }
            module.hook(ImageView::class.java.getMethod("setImageResource", Int::class.javaPrimitiveType))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-appearance:logo-resource")
                .intercept { chain ->
                    val view = chain.thisObject as? ImageView
                    val replacement = view?.let(SettingsAppearanceApplier::logoReplacement)
                    if (replacement == null) chain.proceed() else {
                        SettingsAppearanceApplier.applyLogoDrawable(view, replacement)
                        null
                    }
                }
            module.log(Log.INFO, TAG, "Installed persistent Settings logo replacement hooks")
        }.onFailure { error -> module.log(Log.WARN, TAG, "Could not hook Settings logo setters", error) }
    }

    private fun installLogoResourceHooks() {
        runCatching {
            module.hook(View::class.java.getMethod("setBackgroundResource", Int::class.javaPrimitiveType))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-appearance:logo-background-resource")
                .intercept { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    val resourceId = chain.getArg(0) as? Int ?: return@intercept chain.proceed()
                    val replacement = SettingsAppearanceApplier.logoResourceReplacement(
                        view.context,
                        view.resources,
                        resourceId,
                    )
                    if (replacement == null) {
                        chain.proceed()
                    } else {
                        Log.i(TAG, "Replaced Settings logo background resource id=0x${resourceId.toString(16)}")
                        view.background = replacement
                        null
                    }
                }

            listOf(
                Resources::class.java.getMethod("getDrawable", Int::class.javaPrimitiveType),
                Resources::class.java.getMethod("getDrawable", Int::class.javaPrimitiveType, android.content.res.Resources.Theme::class.java),
                Resources::class.java.getMethod("getDrawableForDensity", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
                Resources::class.java.getMethod("getDrawableForDensity", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, android.content.res.Resources.Theme::class.java),
            ).forEachIndexed { index, method ->
                module.hook(method)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("settings-appearance:logo-resources-$index")
                    .intercept { chain ->
                        val resources = chain.thisObject as? Resources
                            ?: return@intercept chain.proceed()
                        val resourceId = chain.getArg(0) as? Int
                            ?: return@intercept chain.proceed()
                        val replacement = SettingsAppearanceApplier.logoResourceReplacement(resources, resourceId)
                        replacement ?: chain.proceed()
                    }
            }

            module.hook(Context::class.java.getMethod("getDrawable", Int::class.javaPrimitiveType))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-appearance:logo-context-drawable")
                .intercept { chain ->
                    val context = chain.thisObject as? Context
                        ?: return@intercept chain.proceed()
                    val resourceId = chain.getArg(0) as? Int
                        ?: return@intercept chain.proceed()
                    SettingsAppearanceApplier.logoResourceReplacement(context, context.resources, resourceId)
                        ?: chain.proceed()
                }
            module.log(Log.INFO, TAG, "Installed Settings logo resource replacement hooks")
        }.onFailure { error -> module.log(Log.WARN, TAG, "Could not hook Settings logo resource access", error) }
    }

    private fun installAppearanceHooks(classLoader: ClassLoader) {
        installActivityAppearanceHooks(classLoader, listOf(MIUI_SETTINGS))
        runCatching {
            val home = classLoader.loadClass(MIUI_SETTINGS)
            hookLifecycle(home, "home", after = { target ->
                (target as? Activity)?.let(SettingsAppearanceApplier::applyHome)
            }, stop = { target -> (target as? Activity)?.let(SettingsAppearanceApplier::stop) }, destroy = { target ->
                (target as? Activity)?.let(SettingsAppearanceApplier::destroy)
            })
        }.onFailure { error -> module.log(Log.WARN, TAG, "Could not hook Settings home appearance", error) }

        SettingsSurfaceResolver.home(classLoader) { settingsFragment ->
            settingsFragment.declaredMethods.firstOrNull {
                it.name == "onViewCreated" && it.parameterCount == 2
            }?.let { method ->
                module.hook(method)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("settings-appearance:home-fragment-view")
                    .intercept { chain ->
                        val result = chain.proceed()
                        val activity = fragmentActivity(chain.thisObject)
                        if (activity?.javaClass?.name == MIUI_SETTINGS) {
                            SettingsAppearanceApplier.applyHome(activity)
                        }
                        result
                    }
            }
        }

    }

    private fun installDeviceAppearanceHooks(classLoader: ClassLoader) {
        installActivityAppearanceHooks(classLoader, listOf(SUB_SETTINGS, MY_DEVICE_INFO_ACTIVITY))
        SettingsSurfaceResolver.device(classLoader) { device ->
            SettingsSurfaceResolver.shaders(device, classLoader, { method ->
                module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:device-shader")
                    .intercept { chain ->
                        if (SettingsAppearanceApplier.shouldSuppressDeviceShader(chain.thisObject)) null else chain.proceed()
                    }
            }, { method ->
                module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:device-background")
                    .intercept { chain ->
                        val result = chain.proceed()
                        SettingsAppearanceApplier.applyDevice(chain.thisObject)
                        result
                    }
            })
            val onViewCreated = device.declaredMethods.firstOrNull { it.name == "onViewCreated" && it.parameterCount == 2 }
            if (onViewCreated != null) {
                module.hook(onViewCreated)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("settings-appearance:device-view")
                    .intercept { chain ->
                        val result = chain.proceed()
                        SettingsAppearanceApplier.applyDevice(chain.thisObject)
                        SettingsAppearanceApplier.applyLogo(chain.thisObject)
                        result
                    }
            }
            hookLifecycle(device, "device", after = { target ->
                SettingsAppearanceApplier.applyDevice(target)
                SettingsAppearanceApplier.applyLogo(target)
            }, stop = { target -> SettingsAppearanceApplier.stopDevice(target) }, destroy = { target ->
                SettingsAppearanceApplier.destroyDevice(target)
                SettingsAppearanceApplier.destroyLogo(target)
            })
        }
    }

    private fun installActivityAppearanceHooks(classLoader: ClassLoader, activityTypes: List<String>) {
        activityTypes.forEach { className ->
            runCatching {
                val type = classLoader.loadClass(className)
                allMethods(type).filter { method ->
                    method.name == "onCreate" && method.parameterCount == 1 ||
                        method.name == "onResume" && method.parameterCount == 0 ||
                        method.name == "onStop" && method.parameterCount == 0 ||
                        method.name == "onDestroy" && method.parameterCount == 0
                }.forEach { method ->
                    module.hook(method)
                        .setExceptionMode(ExceptionMode.PROTECTIVE)
                        .setId("settings-appearance:activity-${className.substringAfterLast('.')}-${method.name}")
                        .intercept { chain ->
                            val result = chain.proceed()
                            val activity = chain.thisObject as? Activity
                            if (activity?.javaClass?.name == className) {
                                when (method.name) {
                                "onCreate", "onResume" -> scheduleAppearance(activity, className)
                                    "onStop" -> if (className == MIUI_SETTINGS) {
                                        SettingsAppearanceApplier.stop(activity)
                                    } else {
                                        SettingsAppearanceApplier.stopDevice(activity)
                                    }
                                    "onDestroy" -> if (className == MIUI_SETTINGS) {
                                        SettingsAppearanceApplier.destroy(activity)
                                    } else {
                                        SettingsAppearanceApplier.destroyDevice(activity)
                                        SettingsAppearanceApplier.destroyLogo(activity)
                                    }
                                }
                            }
                            result
                        }
                }
            }.onFailure { error ->
                module.log(Log.WARN, TAG, "Could not hook Settings activity $className", error)
            }
        }
    }

    private fun scheduleAppearance(activity: Activity, className: String) {
        val decor = activity.window?.decorView ?: return
        val apply = {
            if (className == MIUI_SETTINGS) {
                SettingsAppearanceApplier.applyHome(activity)
            }
        }
        decor.post(apply)
        decor.postDelayed(apply, 300L)
    }

    private fun allMethods(type: Class<*>): List<java.lang.reflect.Method> {
        val methods = mutableListOf<java.lang.reflect.Method>()
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            methods += current.declaredMethods
            current = current.superclass
        }
        return methods.distinctBy { method ->
            "${method.name}(${method.parameterTypes.joinToString { it.name }})"
        }
    }

    private fun hookLifecycle(
        type: Class<*>,
        idPrefix: String,
        after: (Any) -> Unit,
        stop: (Any) -> Unit,
        destroy: (Any) -> Unit,
    ) {
        allMethods(type).filter { it.name == "onCreate" && it.parameterCount == 1 }.forEach { method ->
            module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:$idPrefix-create").intercept { chain ->
                val result = chain.proceed(); if (chain.thisObject.javaClass == type) after(chain.thisObject); result
            }
        }
        allMethods(type).filter { it.name == "onResume" && it.parameterCount == 0 }.forEach { method ->
            module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:$idPrefix-resume").intercept { chain ->
                val result = chain.proceed(); if (chain.thisObject.javaClass == type) after(chain.thisObject); result
            }
        }
        allMethods(type).filter { it.name == "onStop" && it.parameterCount == 0 }.forEach { method ->
            module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:$idPrefix-stop").intercept { chain ->
                val result = chain.proceed(); if (chain.thisObject.javaClass == type) stop(chain.thisObject); result
            }
        }
        allMethods(type).filter { it.name == "onDestroy" && it.parameterCount == 0 }.forEach { method ->
            module.hook(method).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-appearance:$idPrefix-destroy").intercept { chain ->
                val result = chain.proceed(); if (chain.thisObject.javaClass == type) destroy(chain.thisObject); result
            }
        }
    }

    private fun fragmentActivity(fragment: Any): Activity? = runCatching {
        fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
    }.getOrNull()

    private fun installCardBindingHook(classLoader: ClassLoader, preferences: SharedPreferences) {
        DeviceProfileBinding.install(classLoader) { binding ->
            module.hook(binding.setRows).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-device-profile:data-list").intercept { chain ->
                    val p = preferences.toDeviceProfileSettings()
                    if (p.enabled) (chain.getArg(0) as? Array<*>)?.forEach { card ->
                        applyModel(binding, chain.thisObject, card, p)
                    }
                    chain.proceed()
                }
            module.hook(binding.bind).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("settings-device-profile:bind-card").intercept { chain ->
                    val p = preferences.toDeviceProfileSettings()
                    if (p.enabled) {
                        val index = chain.getArg(1) as? Int ?: -1
                        applyModel(binding, chain.thisObject, (binding.rows.get(chain.thisObject) as? Array<*>)?.getOrNull(index), p)
                    }
                    chain.proceed()
                }
        }
    }

    private fun installDirectDetailHooks(classLoader: ClassLoader, preferences: SharedPreferences) {
        SettingsSurfaceResolver.owner("settings-device-detail-v1", classLoader, arrayOf("setting_About_phone_device"), { owner ->
            runCatching { owner.getMethod("getView").returnType == View::class.java &&
                Activity::class.java.isAssignableFrom(owner.getMethod("getActivity").returnType) }.getOrDefault(false)
        }) { owner ->
            SettingsSurfaceResolver.member("settings-device-memory-v1", owner, classLoader, Void.TYPE, emptyArray(), { m ->
                "device_internal_memory" in m.usingStrings && m.invokes.any { it.name == "findViewById" } &&
                    m.invokes.any { it.name == "setOnClickListener" }
            }) { init ->
                module.hook(init).setExceptionMode(ExceptionMode.PROTECTIVE).setId("settings-device-profile:detail-memory")
                    .intercept { chain ->
                        val result = chain.proceed()
                        val p = preferences.toDeviceProfileSettings()
                        if (p.enabled && p.storage.isNotBlank()) runCatching {
                            val root = chain.thisObject.javaClass.getMethod("getView").invoke(chain.thisObject) as? View
                            if (root != null) {
                                val r = root.resources
                                val memory = r.getIdentifier("memory", "id", SETTINGS_PACKAGE)
                                val value = r.getIdentifier("card_value", "id", SETTINGS_PACKAGE)
                                if (memory != 0 && value != 0) root.findViewById<View>(memory)
                                    ?.findViewById<TextView>(value)?.text = p.storage
                            }
                        }
                        result
                    }
            }
        }
    }

    private fun applyModel(binding: DeviceProfileBinding, adapter: Any, card: Any?, profile: DeviceProfileSettings) {
        if (card == null || !binding.index.declaringClass.isInstance(card)) return
        val index = binding.index.getInt(card)
        val key = binding.key.get(card) as? String ?: ""
        val title = binding.title.get(card) as? String ?: ""
        overrideValue(binding.kind.getInt(adapter), index, key, title, profile)?.let { binding.value.set(card, it) }
        if (index == CAMERA_INDEX) {
            if (profile.cameraRear.isNotBlank()) binding.rear.set(card, profile.cameraRear)
            if (profile.cameraFront.isNotBlank()) binding.front.set(card, profile.cameraFront)
        }
    }

    private fun overrideValue(type: Int, index: Int, key: String, title: String, profile: DeviceProfileSettings): String? =
        if (type == 0 || type == 2) valueFor(index, key, title, profile) else valueForDetail(key, title, profile)

    private fun valueFor(index: Int, key: String, title: String, profile: DeviceProfileSettings): String? = when (index) {
        CPU_INDEX -> profile.processor.takeIf(String::isNotBlank)
        BATTERY_INDEX -> profile.battery.takeIf(String::isNotBlank)
        CAMERA_INDEX -> profile.camera.takeIf(String::isNotBlank)
        SCREEN_INDEX -> profile.screenSize.takeIf(String::isNotBlank)
        RESOLUTION_INDEX -> profile.resolution.takeIf(String::isNotBlank)
        RAM_INDEX -> profile.ram.takeIf(String::isNotBlank)
        MODEL_INDEX -> profile.model.takeIf(String::isNotBlank)
        else -> valueForDetail(key, title, profile)
    }

    private fun valueForDetail(key: String, title: String, profile: DeviceProfileSettings): String? {
        if (key == "cpu_item") return profile.processor.takeIf(String::isNotBlank)
        if (key == "miui_version") return profile.osVersion.takeIf(String::isNotBlank)
        if (key == "firmware_version") return profile.androidVersion.takeIf(String::isNotBlank)
        if (key == "kernel_version") return profile.kernel.takeIf(String::isNotBlank)
        if (key == "device_internal_memory") return profile.storage.takeIf(String::isNotBlank)
        val label = title.lowercase()
        return when {
            "model" in label || "型号" in title -> profile.model.takeIf(String::isNotBlank)
            "baseband" in label || "基带" in title -> profile.baseband.takeIf(String::isNotBlank)
            "hardware" in label || "硬件" in title -> profile.hardware.takeIf(String::isNotBlank)
            "memory" in label || "内存" in title -> profile.ram.takeIf(String::isNotBlank)
            else -> null
        }
    }

    private companion object {
        const val TAG = "HyperChangerSettings"
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val MIUI_SETTINGS = "com.android.settings.MiuiSettings"
        const val SUB_SETTINGS = "com.android.settings.SubSettings"
        const val MY_DEVICE_INFO_ACTIVITY = "com.android.settings.Settings\$MyDeviceInfoActivity"
        const val CPU_INDEX = 0
        const val BATTERY_INDEX = 1
        const val CAMERA_INDEX = 2
        const val SCREEN_INDEX = 3
        const val RESOLUTION_INDEX = 4
        const val RAM_INDEX = 5
        const val MODEL_INDEX = 6
    }
}
