package com.ciallo.hyperbackground.hook.targets.settings

import android.app.Activity
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method

/** Look up fragment owners from what the page does, not its MIUI class or build number. */
internal object SettingsSurfaceResolver {
    private val bool = Boolean::class.javaPrimitiveType!!
    private val bundle = Bundle::class.java
    private val noArgs = emptyArray<Class<*>>()
    private val inflates = arrayOf<Class<*>>(LayoutInflater::class.java, ViewGroup::class.java, bundle)
    private fun host(type: Class<*>) = runCatching {
        Activity::class.java.isAssignableFrom(type.getMethod("getActivity").returnType) &&
            type.getMethod("getView").returnType == View::class.java &&
            type.getDeclaredMethod("onViewCreated", View::class.java, bundle).returnType == Void.TYPE
    }.getOrDefault(false)

    fun home(loader: ClassLoader, receive: (Class<*>) -> Unit) {
        owner("settings-search-owner-v1", loader, arrayOf("initSearchHistoryView: getActivity() is null"), ::host, receive)
    }

    fun device(loader: ClassLoader, receive: (Class<*>) -> Unit) {
        owner("settings-device-owner-v1", loader, arrayOf("miui_init_btn_list_gap_locked", "miui_init_btn_list_gap"),
            { host(it) && runCatching { it.getDeclaredMethod("onSaveInstanceState", bundle) }.isSuccess }, receive)
    }

    internal fun owner(key: String, loader: ClassLoader, exact: Array<String>, shape: (Class<*>) -> Boolean,
                       receive: (Class<*>) -> Unit) {
        VerifiedMethodCache.resolveOwner(key, loader, { true }, shape, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { b ->
                b.findMethod(FindMethod.create().searchPackages("com.android.settings").matcher { usingEqStrings(*exact) })
                    .map { it.className }.distinct().singleOrNull()?.let { Class.forName(it, false, loader) }
            }
        }, receive)
    }

    internal fun member(key: String, owner: Class<*>, loader: ClassLoader, returns: Class<*>, params: Array<Class<*>>,
                        match: (MethodData) -> Boolean, receive: (Method) -> Unit) {
        val shape = VerifiedMethodShape(owner, returns, params)
        VerifiedMethodCache.resolve(key, owner, loader, shape, { true }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { b ->
                b.getClassData(owner)?.methods?.singleOrNull { m -> m.returnTypeName == returns.name &&
                    m.paramTypeNames == params.map { it.name } && match(m) }
                    ?.getMethodInstance(loader)?.let { VerifiedMembers(it, null) }
            }
        }) { receive(it.method) }
    }

    fun search(owner: Class<*>, loader: ClassLoader, inflate: (Method) -> Unit, toggle: (Method) -> Unit) {
        member("settings-search-inflate-v1", owner, loader, View::class.java, inflates, { m ->
            m.invokes.any { it.className == "android.view.LayoutInflater" && it.name == "inflate" } &&
                m.invokes.any { it.className == "android.view.View" && it.name == "findViewById" } &&
                m.invokes.any { it.className == "android.view.ViewTreeObserver" && it.name == "addOnTouchModeChangeListener" }
        }, inflate)
        member("settings-search-toggle-v1", owner, loader, Void.TYPE, arrayOf(bool), { m ->
            m.invokes.any { it.className == "android.view.Window" && it.name == "findViewById" } &&
                m.invokes.any { it.className == "android.view.View" && it.name == "setVisibility" } &&
                m.invokes.any { it.className == "android.util.Log" && it.name == "e" }
        }, toggle)
    }

    fun shaders(owner: Class<*>, loader: ClassLoader, start: (Method) -> Unit, setup: (Method) -> Unit) {
        member("settings-device-shader-start-v1", owner, loader, Void.TYPE, arrayOf(bool), { m ->
            m.invokes.any { it.className == "android.view.View" && it.name == "post" } &&
                m.invokes.any { it.className == "android.view.View" && it.name == "setBackground" } &&
                m.invokes.any { it.className == "android.content.res.Resources" && it.name == "getDrawable" }
        }, start)
        member("settings-device-shader-setup-v1", owner, loader, Void.TYPE, noArgs, { m ->
            m.invokes.any { it.className == "android.view.LayoutInflater" && it.name == "inflate" } &&
                m.invokes.any { it.name == "addView" && it.paramTypeNames == listOf("android.view.View", "int") } &&
                m.invokes.any { it.className == owner.name && it.paramTypeNames == listOf("boolean") &&
                    it.invokes.any { call -> call.className == "android.view.View" && call.name == "post" } }
        }, setup)
    }

    @Volatile private var stopBinding: Pair<java.lang.reflect.Field, Method>? = null

    fun resolveController(fragment: Class<*>, loader: ClassLoader) {
        val onStop = runCatching { fragment.getDeclaredMethod("onStop") }.getOrNull() ?: return
        fun field(type: Class<*>) = fragment.declaredFields.singleOrNull { it.type === type &&
            !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        VerifiedMethodCache.resolveOwner("settings-device-effect-controller-v1", loader, { true }, { type ->
            field(type) != null && type.declaredConstructors.any { it.parameterTypes.contentEquals(arrayOf(View::class.java)) }
        }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { b ->
                val stop = b.getMethodData(onStop) ?: return@use null
                val reads = stop.usingFields.filter { it.field.className == fragment.name }.map { it.field.typeName }.toSet()
                stop.invokes.filter { it.className in reads && it.paramTypeNames.isEmpty() && it.returnTypeName == "void" }
                    .map { it.className }.distinct().singleOrNull()?.let { Class.forName(it, false, loader) }
            }
        }) { controller ->
            val shape = VerifiedMethodShape(controller, Void.TYPE, noArgs)
            VerifiedMethodCache.resolve("settings-device-effect-stop-v1", controller, loader, shape, { true }, {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { b ->
                    b.getMethodData(onStop)?.invokes?.singleOrNull { it.className == controller.name &&
                        it.paramTypeNames.isEmpty() && it.returnTypeName == "void" }?.getMethodInstance(loader)
                        ?.let { VerifiedMembers(it, null) }
                }
            }) { result -> field(controller)?.let { f -> f.isAccessible = true; stopBinding = f to result.method } }
        }
    }

    fun stopController(fragment: Any) {
        val (field, stop) = stopBinding ?: return
        if (field.declaringClass.isInstance(fragment)) runCatching { field.get(fragment)?.let { stop.invoke(it) } }
    }

    /** Lookup in activity decor as the OEM does. The shader's view need not be a fragment child. */
    fun background(fragment: Any): View? = runCatching {
        val activity = fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity ?: return null
        val id = activity.resources.getIdentifier("bgEffectView", "id", activity.packageName)
        if (id != 0) activity.findViewById<View>(id) else null
    }.getOrNull()
}
