package com.ciallo.hyperbackground.hook.materials.compose

import android.view.View
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** A verified page draw node is recorded independently by Compose. Android View.invalidate()
 * alone cannot replace its cached color. Observe readiness only on actual window traversals
 * and call the host library's exact invalidateDraw when that readiness changes. */
internal object ComposePageInvalidation {
    private val windows = WeakHashMap<View, Window>()
    private class Window(
        host: View,
        private val ready: (View) -> Boolean,
            ) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private val host = WeakReference(host)
        private var observer: ViewTreeObserver? = null
        private data class Page(val state: Boolean,val invalidate: (Any)->Unit)
        private val pages = WeakHashMap<Any, Page>()
        private var reports = 0
        fun put(node: Any,state: Boolean,invalidate: (Any)->Unit) { pages[node] = Page(state,invalidate) }
        fun forget(node: Any) { pages.remove(node) }
        override fun onPreDraw(): Boolean {
            val view = host.get() ?: return true
            if (pages.isEmpty()) {
                stop(view, false)
                return true
            }
            if (!view.isAttachedToWindow) return true
            val state = runCatching { ready(view) }.getOrDefault(false)
            for (entry in pages.entries.toList()) {
                if (entry.value.state == state) continue
                val node = entry.key
                val previous = entry.value
                val result = runCatching { previous.invalidate(node) }
                // Do not repeatedly hit a detached node on every frame.
                if (result.isSuccess) pages[node] = previous.copy(state=state) else pages.remove(node)
                if (++reports <= 4) HookRuntime.log("[HyperBackground] MIUIX page backdrop transition ready=$state invalidated=${result.isSuccess}")
            }
            return true
        }
        override fun onViewAttachedToWindow(v: View) {
            val tree = v.viewTreeObserver
            if (observer === tree && tree.isAlive) return
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = tree
            tree.addOnPreDrawListener(this)
        }
        override fun onViewDetachedFromWindow(v: View) { stop(v,false) }
        fun stop(v: View, restore: Boolean) {
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
            observer = null
            if (restore) pages.entries.map { it.key to it.value }.forEach { (node,p) -> runCatching { p.invalidate(node) } }
            pages.clear()
            v.removeOnAttachStateChangeListener(this)
            windows.remove(v)
        }
    }
    fun watch(host: View,node: Any,state: Boolean,ready: (View)->Boolean,invalidate: (Any)->Unit) {
        val window = windows.getOrPut(host) { Window(host,ready).also {
            host.addOnAttachStateChangeListener(it)
            if (host.isAttachedToWindow) it.onViewAttachedToWindow(host)
        } }
        window.put(node,state,invalidate)
    }
    fun forget(node: Any) { windows.values.toList().forEach { it.forget(node) } }
    fun release() { ComposeMainPager.release(); ComposePageWallpapers.release(); windows.keys.toList().forEach { host -> windows[host]?.stop(host,true) } }
}
