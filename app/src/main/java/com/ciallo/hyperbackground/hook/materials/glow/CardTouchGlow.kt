package com.ciallo.hyperbackground.hook.materials.glow

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Observes the original dispatch result; never replaces a host listener or consumes input. */
internal object CardTouchGlow {
    private val domain = MaterialHookDomain()
    private val hooks = HashSet<Method>()
    private val methods = WeakHashMap<View, Method>()
    private val targets = WeakHashMap<View, GlowSurface>()

    fun bind(view: View, config: SoftGlassParams, owner: Any? = null, radius: Float = 0f): GlowSurface? {
        val old = targets[view]
        if (!config.touchGlow || config.touchGlowIntensity <= 0 || !MaterialHookDomains.card.isActive) {
            if (old?.owner === owner) unbind(view, owner)
            return null
        }
        if (old != null && old.owner === owner) {
            old.corner = radius
            old.configure(config.touchGlowSize, config.touchGlowIntensity)
            return old
        }
        if (old != null) unbind(view, old.owner)
        val surface = GlowSurface(view, owner, owner != null, radius).apply {
            configure(config.touchGlowSize, config.touchGlowIntensity)
        }
        targets[view] = surface
        view.addOnAttachStateChangeListener(surface)
        if (view.isAttachedToWindow) attached(view, surface)
        return surface
    }

    fun attached(view: View, surface: GlowSurface) {
        if (!MaterialHookDomains.card.isActive || targets[view] !== surface) return
        val method = runCatching { view.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java) }
            .getOrNull() ?: return
        methods[view] = method
        domain.enable {}
        if (!hooks.add(method)) return
        runCatching {
            domain.hook(DynamicCardBackgroundHook.module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val target = chain.thisObject as? View
                    val surface = if (Looper.myLooper() == Looper.getMainLooper() &&
                        target != null && methods[target] == method) targets[target] else null
                    val event = if (surface != null) chain.getArg(0) as? MotionEvent else null
                    val down = event?.actionMasked == MotionEvent.ACTION_DOWN
                    if (target != null && event != null) runCatching { surface?.event(target, event) }
                    // A rejected DOWN gets no UP/CANCEL. Never leave that host lit.
                    var handled = false
                    try {
                        chain.proceed().also { handled = it == true }
                    } finally {
                        if (down && !handled) runCatching { surface?.stop() }
                    }
                }
        }.onFailure { hooks.remove(method) }
    }
    fun detach(view: View) {
        methods.remove(view)
        if (methods.isEmpty()) domain.disable { hooks.clear() }
    }

    fun unbind(view: View, owner: Any? = null) {
        val surface = targets[view] ?: return
        if (surface.owner !== owner) return
        targets.remove(view); view.removeOnAttachStateChangeListener(surface)
        surface.stop(); detach(view)
    }
    fun clear() {
        targets.toMap().forEach { (v, s) -> unbind(v, s.owner) }
        methods.clear()
        domain.disable { hooks.clear() }
    }
}
