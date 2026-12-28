package com.ciallo.hyperbackground.hook.targets.mihome

import android.content.Context
import android.os.Looper
import android.view.View
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.render.glassRadii
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import org.luckypray.dexkit.DexKitBridge

/** Same OEM card RenderNode; never add a second glass surface or replace its native drawable. */
internal class MiHomeNativeGlass {
    data class Selection(val color: Int, val params: SoftGlassParams)
    private data class Renderer(val helper: Field, val view: Field, val render: Method, val arrays: List<Field>)
    private var renderer: Renderer? = null
    private var epoch = -1L
    private var domain: MaterialHookDomain? = null
    private var select: ((View) -> Selection?)? = null
    private val leases = WeakHashMap<View, WeakReference<Any>>()
    private val attempted = WeakHashMap<View, Unit>()
    private var restoring = false
    private var loggedApplied = false
    private var loggedRejected = false
    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { release(v) }
    }

    fun resolve(card: Class<*>, loader: ClassLoader, onReady: () -> Unit) {
        // The obfuscated helper is the CardView-owned class with one View,
        // one Context and two blend arrays. No obfuscated names are persisted in code.
        val helper = runCatching {
            card.declaredFields.single { candidate ->
                !Modifier.isStatic(candidate.modifiers) && runCatching {
                    val fields = candidate.type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
                    fields.count { it.type == View::class.java } == 1 &&
                        fields.count { it.type == IntArray::class.java } == 2 &&
                        fields.count { it.type == Context::class.java } == 1
                }.getOrDefault(false)
            }.apply { isAccessible = true }
        }.onFailure { HookRuntime.log("Mi Home native blur helper unresolved", it) }.getOrNull() ?: return
        val type = helper.type
        val arrays = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) && it.type == IntArray::class.java }
            .onEach { it.isAccessible = true }
        val shape = VerifiedMethodShape(type, Void.TYPE, emptyArray(), View::class.java)
        VerifiedMethodCache.resolve("mi-home-native-blur-v1", type, loader, shape, { true }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val owner = bridge.getClassData(type) ?: return@use null
                val data = owner.methods.singleOrNull { method ->
                    method.returnTypeName == "void" && method.paramTypeNames.isEmpty() &&
                        method.usingFields.map { it.field }.distinctBy { it.descriptor }.let { fields ->
                            fields.count { it.className == type.name && it.typeName == "int[]" } == 2 &&
                                fields.count { it.className == type.name && it.typeName == View::class.java.name } == 1
                        } && method.invokes.any {
                            it.paramTypeNames == listOf(View::class.java.name, "int[]", "int[]")
                        } && method.invokes.any {
                            it.paramTypeNames == listOf("int", View::class.java.name)
                        } && method.invokes.any { it.paramTypeNames == listOf("boolean") }
                } ?: return@use null
                val host = data.usingFields.map { it.field }.distinctBy { it.descriptor }
                    .single { it.className == type.name && it.typeName == View::class.java.name }
                VerifiedMembers(data.getMethodInstance(loader), host.getFieldInstance(loader))
            }
        }) { verified ->
            renderer = Renderer(helper, verified.field ?: return@resolve, verified.method, arrays)
            HookRuntime.log("Mi Home native card blur renderer verified")
            onReady()
        }
    }

    fun install(owner: MaterialHookDomain, selection: (View) -> Selection?) {
        val api = renderer ?: return
        if (!owner.isActive || epoch == owner.generation) return
        domain = owner
        select = selection
        val token = owner.generation
        runCatching {
            owner.hook(HookRuntime.module(), api.render).intercept { chain ->
                val helper = chain.thisObject
                val card = runCatching { api.view.get(helper) as? View }.getOrNull()
                if (restoring || helper == null || card == null ||
                    Looper.myLooper() != Looper.getMainLooper()) return@intercept chain.proceed()
                // A state change is first rendered by the OEM; clear our previous
                // parameters before that write, then apply only if still neutral.
                if (leases.containsKey(card)) clearLease(card, replay = false)
                val result = chain.proceed()
                if (owner.isCurrent(token)) runCatching { applyAfterNative(api, helper, card) }
                    .onFailure { HookRuntime.log("Mi Home native card render failed", it) }
                result
            }
            epoch = token
        }.onFailure { HookRuntime.log("Mi Home native blur hook unavailable", it) }
    }

    /** Existing cards may have completed native binding before this hook is installed. */
    fun ensure(card: View) {
        val api = renderer ?: return
        if (restoring || domain?.isCurrent(epoch) != true) return
        if (select?.invoke(card) == null) {
            clearLease(card, replay = true)
            return
        }
        if (attempted.containsKey(card)) return
        attempted[card] = Unit
        val helper = runCatching { api.helper.get(card) }.getOrNull() ?: return
        runCatching { api.render.invoke(helper) }
            .onFailure { HookRuntime.log("Mi Home native blur replay unavailable", it) }
    }

    fun invalidateAttempts() { attempted.clear() }

    private fun applyAfterNative(api: Renderer, helper: Any, card: View) {
        val choice = select?.invoke(card) ?: return
        val arrays = api.arrays.map { it.get(helper) as? IntArray }
        if (!MiHomePolicy.isNeutralBlendPair(arrays[0], arrays[1])) {
            if (!loggedRejected) {
                loggedRejected = true
                HookRuntime.log("Mi Home card preserved native colored or unknown blend")
            }
            return
        }
        if (!BionicsGlassMaterial.isBionicsActive(card.context) ||
            !card.isAttachedToWindow || !card.isHardwareAccelerated) return
        val glass = BionicsGlassMaterial.glassApi ?: return
        val external = HyperLightSource.current(choice.params)
        val radius = glassRadii(choice.params, card.resources.displayMetrics.density, external)
        try {
            // Native permission/blur gate has already run. Keep its retained
            // token and original state; only replace GPU rendering parameters.
            required(glass.backgroundMode, card, 1)
            required(glass.viewMode, card, 1)
            required(glass.clearBlend, card)
            required(glass.materialType, card, 1)
            HyperLightSource.submit(card, external != null) {
                required(glass.glassRadius, card, radius.small, radius.large)
                required(glass.setGlass, card, BionicsGlassMaterial.tintedParams(
                    BionicsGlassMaterial.baseParams(), choice.params, choice.color, external))
            }
            required(glass.enhanceFlag, card, 8192, 12288)
            leases[card] = WeakReference(helper)
            attempted[card] = Unit
            card.addOnAttachStateChangeListener(detach)
            HyperLightSource.watch(card, choice.params.syncHyperLight) { changed ->
                attempted.remove(changed)
                ensure(changed)
            }
            card.invalidate()
            if (!loggedApplied) {
                loggedApplied = true
                HookRuntime.log("Mi Home native card Bionics material applied")
            }
        } catch (error: Throwable) {
            // Undo a partial setter failure and replay the untouched OEM token.
            leases[card] = WeakReference(helper)
            clearLease(card, replay = true)
            HookRuntime.log("Mi Home native Bionics material rejected; restored OEM", error)
        }
    }

    private fun required(method: Method, card: View, vararg args: Any) {
        check(method.invoke(card, *args) != false) { "Native glass setter rejected" }
    }

    private fun clearLease(card: View, replay: Boolean) {
        val old = leases.remove(card) ?: return
        card.removeOnAttachStateChangeListener(detach)
        HyperLightSource.watch(card, false)
        runCatching { BionicsGlassMaterial.clearFromView(card) }
            .onFailure { HookRuntime.log("Mi Home native Bionics cleanup failed", it) }
        if (replay) {
            val helper = old.get()
            val native = renderer
            if (helper != null && native != null) {
                restoring = true
                try { native.render.invoke(helper) }
                catch (error: Throwable) { HookRuntime.log("Mi Home native blur restore unavailable", error) }
                finally { restoring = false }
            }
        }
        card.invalidate()
    }

    fun release(card: View) {
        attempted.remove(card)
        clearLease(card, replay = true)
    }

    fun releaseAll() {
        leases.keys.toList().forEach(::release)
        attempted.clear()
    }
}
