package com.ciallo.hyperbackground.hook.targets.contacts

import android.graphics.drawable.Drawable
import android.view.View
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import java.lang.reflect.Method
import java.util.WeakHashMap

/** The SIM picker moves into the sticky action bar. Its native tab children own selection. */
internal object BusinessHallTabs : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
    private const val TYPE = "com.mobile.businesshall.widget.SimContainerView"
    private class State {
        var listening = false
        var active = false
        var original: Drawable? = null
        var nativeEnabled = false
    }
    private val tabs = WeakHashMap<View, State>()
    private lateinit var material: Method
    private lateinit var shadow: Method

    fun install(loader: ClassLoader) {
        try {
            val type = Class.forName(TYPE, false, loader)
            val flag = Boolean::class.javaPrimitiveType!!
            material = type.getMethod("setMaterialEnabled", flag)
            shadow = type.getMethod("setMiShadowEnabled", flag)
            for (method in listOf(material, shadow)) {
                hookMethod(method.declaringClass, method.name, flag, before = {
                    if (!type.isInstance(thisObject) || (thisObject as View).id <= 0) return@hookMethod
                    val state = tabs.getOrPut(thisObject as View) { State() }
                    // The native scroll handler always writes shadow, even when its
                    // material getter reports that the requested state is already set.
                    if (method === shadow) state.nativeEnabled = args[0] == true
                    if (state.active) setResult(null)
                })
            }
            hookMethod(type, "setItems", ArrayList::class.java, after = {
                val view = thisObject as? View ?: return@hookMethod
                if (view.id <= 0 || view.resources.getResourceEntryName(view.id) != "view_number_tab") return@hookMethod
                val state = tabs.getOrPut(view) { State() }
                if (!state.listening) {
                    state.listening = true
                    view.addOnAttachStateChangeListener(this@BusinessHallTabs)
                    view.addOnLayoutChangeListener(this@BusinessHallTabs)
                }
                update(view)
            })
        } catch (error: Throwable) {
            logHookError(TYPE, error)
        }
    }

    fun owns(view: View) = view.javaClass.name == TYPE && tabs[view]?.active == true

    private fun update(view: View) {
        val state = tabs[view] ?: return
        if (!view.isAttachedToWindow || view.height <= 0 || !MaterialHookDomains.card.isActive ||
            !DynamicCardBackgroundHook.palette.forContext(view.context)
                .enabledFor(BackgroundContract.PACKAGE_CONTACTS, ComponentKeys.STANDALONE_CARD)) {
            release(view)
            return
        }
        if (!state.active) {
            StandaloneCardHooks.releaseBoundCard(view)
            val requested = state.nativeEnabled
            val disabled = runCatching {
                material.invoke(view, false)
                shadow.invoke(view, false)
            }.isSuccess
            state.nativeEnabled = requested
            if (!disabled) return
            state.original = view.background
            state.active = true
        }
        CustomCardMaterials.applyCustomCardMaterial(view, view.height / 2f)
    }

    private fun release(view: View) {
        val state = tabs[view] ?: return
        if (!state.active) return
        state.active = false
        CustomCardMaterials.releaseCustomCardMaterial(view)
        view.background = state.original
        state.original = null
        runCatching {
            material.invoke(view, state.nativeEnabled)
            shadow.invoke(view, state.nativeEnabled)
        }
    }

    fun refresh() = tabs.keys.toList().filter { tabs[it]?.listening == true }.forEach(::update)
    fun disable() = tabs.keys.toList().forEach(::release)
    override fun onViewAttachedToWindow(v: View) = update(v)
    override fun onViewDetachedFromWindow(v: View) = release(v)
    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
        if (b - t != ob - ot) update(v)
    }
}
