package com.ciallo.hyperbackground.hook.materials.liquid

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** Installed only for an attached refracting surface with its touch option enabled. */
internal object LiquidTouchObserver {
    private val domain = MaterialHookDomain()
    private val hooks = mutableSetOf<Method>()
    private class Binding(val method: Method) {
        val lenses = mutableListOf<WeakReference<LiquidCardDrawable>>()
    }
    private val bindings = WeakHashMap<View, Binding>()
    private data class RecyclerRegistration(val listener: Any, val remove: Method)
    private val recycler = WeakHashMap<LiquidCardDrawable, RecyclerRegistration>()

    // RecyclerView's public observation interface receives events without intercepting them.
    // No hook on platform-wide View/ViewGroup.dispatchTouchEvent is necessary.
    private fun bindRecycler(view: View, lens: LiquidCardDrawable): Boolean = runCatching {
        val loader = view.javaClass.classLoader
        val type = loader.loadClass("androidx.recyclerview.widget.RecyclerView")
        if (!type.isInstance(view)) return false
        val contract = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$OnItemTouchListener")
        val add = type.getMethod("addOnItemTouchListener", contract)
        val remove = type.getMethod("removeOnItemTouchListener", contract)
        val ref = WeakReference(lens)
        val proxy = Proxy.newProxyInstance(loader, arrayOf(contract)) { self, method, args ->
            when (method.name) {
                "equals" -> self === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(self)
                "toString" -> "LiquidTouchObserver"
                "onRequestDisallowInterceptTouchEvent" -> { if (args?.firstOrNull() == true) ref.get()?.cancelTouch(); null }
                else -> {
                    (args?.lastOrNull() as? MotionEvent)?.let { ref.get()?.touch(it) }
                    if (method.returnType == Boolean::class.javaPrimitiveType) false else null
                }
            }
        }
        add.invoke(view, proxy)
        recycler[lens] = RecyclerRegistration(proxy, remove)
        true
    }.getOrDefault(false)

    fun bind(view: View, lens: LiquidCardDrawable): Boolean {
        if (!MaterialHookDomains.card.isActive || !view.isAttachedToWindow) return false
        if (recycler.containsKey(lens) || bindRecycler(view, lens)) return true
        val binding = bindings[view] ?: run {
            val method = runCatching { view.javaClass.getMethod("dispatchTouchEvent", MotionEvent::class.java) }.getOrNull()?.takeIf { it.declaringClass.classLoader != null && !it.declaringClass.name.startsWith("android.") } ?: return false
            domain.enable {}
            if (hooks.add(method)) {
                try {
                    domain.hook(DynamicCardBackgroundHook.module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val target = chain.thisObject as? View
                            val list = if (Looper.myLooper() === Looper.getMainLooper() && target != null)
                                bindings[target]?.takeIf { it.method == method }?.lenses else null
                            val event = if (list != null) chain.getArg(0) as? MotionEvent else null
                            val down = event?.actionMasked == MotionEvent.ACTION_DOWN
                            if (event != null) list?.forEach { runCatching { it.get()?.touch(event) } }
                            var accepted = false
                            try { chain.proceed().also { accepted = it == true } }
                            finally { if (down && !accepted) list?.forEach { it.get()?.cancelTouch() } }
                        }
                } catch (_: Exception) { hooks.remove(method); if (hooks.isEmpty()) domain.disable {}; return false }
            }
            Binding(method).also { bindings[view] = it }
        }
        binding.lenses.removeAll { it.get() == null || it.get() === lens }
        binding.lenses.add(WeakReference(lens))
        return true
    }
    fun release(view: View, lens: LiquidCardDrawable) {
        recycler.remove(lens)?.let { runCatching { it.remove.invoke(view, it.listener) } }
        bindings[view]?.let { entry ->
            entry.lenses.removeAll { it.get() == null || it.get() === lens }
            if (entry.lenses.isEmpty()) bindings.remove(view)
        }
        if (bindings.isEmpty() && hooks.isNotEmpty()) domain.disable { hooks.clear() }
    }
    fun clear() {
        bindings.clear()
        domain.disable { hooks.clear() }
    }
}
