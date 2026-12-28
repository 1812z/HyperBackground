package com.ciallo.hyperbackground.hook.targets.calendar

import android.animation.ValueAnimator
import android.view.View
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import io.github.libxposed.api.XposedInterface.ExceptionMode
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Modifier

/** Verify the two OEM update callbacks by behavior and exact signatures. On Xiaomi
 * 18.0.2.5 both read the animator value (g→h or h→g), update the shared vertical
 * position and compensate the native week grid's translation. Names are obfuscated. */
internal object CalendarNativeTransition {
    fun install(loader: ClassLoader) {
        val type = runCatching { loader.loadClass(CalendarSchema.MONTH_MOTION) }.getOrNull() ?: return
        runCatching {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val data = bridge.getClassData(type) ?: return@use
                val animatorName = ValueAnimator::class.java.name
                fun identify(parameters: List<String>) = data.methods.filter { method ->
                    method.returnTypeName == "void" && method.paramTypeNames == parameters &&
                        method.invokes.any { it.className == animatorName && it.name == "getAnimatedValue" } &&
                        method.invokes.any { it.name == "getTranslationY" } &&
                        method.invokes.any { it.name == "setTranslationY" }
                }.singleOrNull()?.getMethodInstance(loader)
                    ?.takeIf { Modifier.isStatic(it.modifiers) && Modifier.isPrivate(it.modifiers) }
                val toWeek = identify(listOf(type.name, animatorName)) ?: return@use
                val toMonth = identify(listOf(type.name, "float", animatorName)) ?: return@use
                for ((method, direction) in listOf(toWeek to true, toMonth to false)) {
                    MaterialHookDomains.card.hook(HookRuntime.module(), method)
                        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept { chain ->
                            val result = chain.proceed()
                            val native = chain.getArg(0) as? View
                            val animator = chain.getArg(if (direction) 1 else 2) as? ValueAnimator
                            if (native != null && animator != null) CalendarHooks.nativeTransition(native, animator, direction)
                            result
                        }
                }
                HookRuntime.log("[HyperBackground] Calendar month/week native animator verified")
            }
        }.onFailure { HookRuntime.log("[HyperBackground] Calendar transition geometry unavailable") }
    }
}
