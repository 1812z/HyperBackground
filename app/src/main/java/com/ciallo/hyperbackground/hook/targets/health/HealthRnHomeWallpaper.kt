package com.ciallo.hyperbackground.hook.targets.health

import android.app.Activity
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import android.util.Log
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/** The shipping health home is HealthTabRNFragment, not the similarly named native homepage.
 * Only its full-page shell uses RN's supported color setter; never call ReactViewGroup.setBackground. */
internal object HealthRnHomeWallpaper {
    private const val FRAGMENT = "com.xiaomi.fitness.homepage.HealthTabRNFragment"
    private const val BASE = "com.xiaomi.yrn.controller.ui.YRNCFragment"
    private const val RN_GROUP = "com.facebook.react.views.view.ReactViewGroup"
    private const val RN_SCROLL = "com.facebook.react.views.scroll.ReactScrollView"
    private val PAGE_CHAIN = setOf(RN_GROUP, RN_SCROLL,
        "com.facebook.react.views.swiperefresh.ReactSwipeRefreshLayout")
    private val colors = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private lateinit var setter: Method
    private var lease: Lease? = null
    private var restoring = false

    fun install(loader: ClassLoader) {
        val fragment: Class<*>
        val resume: Method
        val pause: Method
        val destroy: Method
        val getRoot: Method
        val getActivity: Method
        try {
            fragment = Class.forName(FRAGMENT, false, loader)
            val base = Class.forName(BASE, false, loader)
            if (!base.isAssignableFrom(fragment)) return
            resume = base.getDeclaredMethod("onResume")
            pause = base.getDeclaredMethod("onPause")
            destroy = base.getDeclaredMethod("onDestroyView")
            getRoot = base.getMethod("getRootView")
            getActivity = base.getMethod("getActivity")
            val react = Class.forName(RN_GROUP, false, loader)
            if (!ViewGroup::class.java.isAssignableFrom(react) ||
                !ViewGroup::class.java.isAssignableFrom(getRoot.returnType)) return
            setter = react.getDeclaredMethod("setBackgroundColor", Int::class.javaPrimitiveType)
            HealthRnCards.install(react, loader, ::originalColor) { lease?.requestSync() }
        } catch (_: ReflectiveOperationException) { return }

        // Capture only color integers, never RN content or props. A new/unknown fill stays native.
        hookMethod(setter, before = {
            val v = thisObject as? View ?: return@hookMethod
            val color = args[0] as? Int ?: return@hookMethod
            if (restoring) return@hookMethod
            colors[v] = color
            if (lease?.isOwnedPageFill(v, color) == true) args[0] = 0
        })
        hookMethod(resume) {
            val f = thisObject ?: return@hookMethod
            if (f.javaClass != fragment) return@hookMethod
            val a = getActivity.invoke(f) as? Activity ?: return@hookMethod
            val root = getRoot.invoke(f) as? ViewGroup ?: return@hookMethod
            lease?.close()
            if (!eligible(a)) return@hookMethod
            val content = a.findViewById<View>(a.resources.getIdentifier("main_fl_content", "id", a.packageName))
                as? FrameLayout ?: return@hookMethod
            if (content.javaClass != FrameLayout::class.java || !descendant(root, content)) return@hookMethod
            lease = Lease(f, a, root, content).also { it.start() }
        }
        fun release(f: Any?) {
            val current = lease
            if (current != null && current.fragment === f) { lease = null; current.close() }
        }
        hookMethod(pause, before = { release(thisObject) })
        hookMethod(destroy, before = { release(thisObject) })
        Log.i("HyperBackground", "MiFitness RN homepage adapter ready")
    }

    private fun originalColor(view: View): Int {
        // When a page fill is muted, keep the captured original for restoration.
        if (lease?.ownsMutedFill(view) == true) return colors[view] ?: 0
        val actual = HealthRnFillAccess.read(view)
        if (actual != null) {
            colors[view] = actual
            return actual
        }
        return colors[view] ?: 0
    }

    private fun eligible(a: Activity) = a.packageName == HealthHomePolicy.PACKAGE &&
        HealthHomePolicy.ownsHome(a.javaClass.name, a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) &&
        !a.isDestroyed && !a.isFinishing && globalWallpaperAllowedFor(a.packageName)

    private fun descendant(v: View, host: ViewGroup): Boolean {
        var parent = v.parent
        while (parent is View) {
            if (parent === host) return true
            parent = parent.parent
        }
        return false
    }

    private fun callColor(view: View, color: Int) {
        restoring = true
        try { setter.invoke(view, color) } catch (_: ReflectiveOperationException) {
            Log.w("HyperBackground", "MiFitness RN page fill unavailable")
        } finally { restoring = false }
    }

    private class Lease(val fragment: Any, val activity: Activity, val root: ViewGroup, val host: FrameLayout) {
        private var media: BackgroundMediaView? = null
        private val firstFrameGate = HealthFirstFrameGate<BackgroundMediaView>()
        private val pages = linkedMapOf<View, Boolean>()
        private var nativeColor: ColorDrawable? = null
        private var lastShellSummary: Pair<Int, Int>? = null
        private val source = HookBackgroundSource.query(activity, BackgroundContract.GLOBAL)
        private val nativeRootWriter = root.javaClass.name == "com.xiaomi.yrn.controller.ui.YRNCRootView"
            && root.javaClass.getMethod("setBackground", Drawable::class.java).declaringClass == View::class.java
        private val draw = ViewTreeObserver.OnPreDrawListener {
            sync()
            true
        }

        fun requestSync() { host.invalidate() }

        fun start() {
            PageRandomRefreshHook.requestGlobal(activity)
            if (!source.exists) return
            host.viewTreeObserver.addOnPreDrawListener(draw)
            sync()
        }

        // Follow only a unique full-viewport child chain through native containers/ReactRootView.
        // Stop at the first RN page ViewGroup, never inspect or modify its interior cards.
        private fun fullPage(): View? {
            var node: View = root
            repeat(8) {
                if (node.javaClass.name == RN_GROUP) return node
                val group = node as? ViewGroup ?: return null
                if (group.width <= 0 || group.height <= 0) return null
                var next: View? = null
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    if (child !is ViewGroup || !child.isShown || child.isClickable ||
                        !HealthHomePolicy.fillsViewport(group.width, group.height, child.width, child.height)) continue
                    if (next != null) return null
                    next = child
                }
                node = next ?: return null
            }
            return null
        }

        // APK's HealthHome has a neutral TabViewContainer and a ScrollView with one
        // inner page View colored #F6F7F9 (day) or #000000 (night). Its cards are below
        // that content View. Follow only one large child chain and stop at that View.
        private fun contentFill(first: View, outer: MutableMap<View, Boolean>): View? {
            var node = first
            var scroll: ViewGroup? = null
            repeat(9) {
                val group = node as? ViewGroup ?: return null
                if (group.javaClass.name == RN_SCROLL) {
                    scroll = group
                    return@repeat
                }
                if (scroll != null) return@repeat
                if (group.javaClass.name !in PAGE_CHAIN) return null
                // Runtime dump confirms four full-page RN ViewGroups before the swipe/scroll.
                // Only the verified #FFFFFF/#000000 page tint is muted on that unique shell.
                if (group.javaClass.name == RN_GROUP &&
                    HealthHomePolicy.fillsViewport(root.width, root.height, group.width, group.height) &&
                    HealthHomePolicy.isHealthOuterColor(originalColor(group))) outer[group] = false
                val candidates = (0 until group.childCount).asSequence()
                    .map(group::getChildAt)
                    .filter { it is ViewGroup && it.isShown && it.javaClass.name in PAGE_CHAIN &&
                        HealthHomePolicy.isScrollBranch(root.width, root.height, it.width, it.height) }
                    .toList()
                node = candidates.singleOrNull() ?: return null
            }
            val scroller = scroll ?: return null
            if (scroller.childCount != 1) return null
            var content = scroller.getChildAt(0)
            repeat(3) {
                if (content.javaClass.name != RN_GROUP || !content.isShown ||
                    !HealthHomePolicy.isScrollContent(scroller.width, scroller.height, content.width, content.height)) return null
                if (HealthHomePolicy.isHealthContentColor(originalColor(content))) return content
                val group = content as? ViewGroup ?: return null
                // The RN renderer can insert a single transparent content wrapper.
                // Never enter a container with several children (actual health cards).
                if (group.childCount != 1) return null
                content = group.getChildAt(0)
            }
            return null
        }

        fun ownsMutedFill(v: View) = pages.containsKey(v)

        fun isOwnedPageFill(v: View, color: Int) = media?.hasRenderedFrame == true &&
            root.isShown && root.isAttachedToWindow && eligible(activity) &&
            when (pages[v]) {
                true -> HealthHomePolicy.isHealthContentColor(color)
                false -> HealthHomePolicy.isHealthOuterColor(color)
                null -> false
            }

        private fun sync() {
            if (!eligible(activity) || !root.isShown || !root.isAttachedToWindow) {
                clear()
                return
            }
            if (media == null) {
                val layer = BackgroundMediaView(activity, source)
                media = layer
                // FirstFrameCallback intentionally does not start a frame transaction
                // unless onFirstFrame is registered. Without this, hasRenderedFrame
                // never changes and both page opacity and card hooks stay disabled.
                layer.onFirstFrame = firstFrameGate.bind(layer) {
                    if (media === layer && !layer.isDisposed) {
                        Log.i("HyperBackground", "MiFitness wallpaper first frame committed")
                        sync()
                        host.invalidate()
                    }
                }
                host.addView(layer, 0, FrameLayout.LayoutParams(-1, -1))
                Log.i("HyperBackground", "MiFitness native wallpaper layer bound")
            }
            if (media?.hasRenderedFrame != true) return
            val selected = linkedMapOf<View, Boolean>()
            fullPage()?.let { first ->
                if (HealthHomePolicy.isHealthOuterColor(originalColor(first))) selected[first] = false
                contentFill(first, selected)?.let { selected[it] = true }
            }
            val summary = selected.values.count { !it } to selected.values.count { it }
            if (summary != lastShellSummary) {
                lastShellSummary = summary
                Log.i("HyperBackground", "MiFitness RN shell outer=${summary.first} content=${summary.second}")
            }
            // Reconcile before draw: only removed surfaces are restored. The original
            // page stays transparent while asynchronous scroll content is replaced.
            for (v in pages.keys.toList()) {
                if (v !in selected) {
                    pages.remove(v)
                    colors[v]?.let { callColor(v, it) }
                }
            }
            if (selected.isEmpty()) {
                HealthRnCards.clear()
                restoreNativeRoot()
                return
            }
            if (nativeRootWriter && nativeColor == null) {
                (root.background as? ColorDrawable)?.takeIf { HealthHomePolicy.isNeutralOpaque(it.color) }?.let {
                    nativeColor = it
                    root.background = null
                }
            }
            HealthRnCards.reconcile(selected.entries.firstOrNull { it.value }?.key)
            for ((v, content) in selected) {
                if (pages.put(v, content) != content) {
                    callColor(v, 0)
                    Log.i("HyperBackground", if (content)
                        "MiFitness verified RN scroll content fill adapted"
                    else "MiFitness verified RN full-page fill adapted")
                }
            }
        }

        private fun restoreNativeRoot() {
            nativeColor?.let { if (root.background == null) root.background = it }
            nativeColor = null
        }

        private fun restorePage() {
            for (v in pages.keys.toList()) {
                pages.remove(v)
                colors[v]?.let { callColor(v, it) }
            }
            restoreNativeRoot()
        }
        private fun clear() {
            firstFrameGate.clear()
            lastShellSummary = null
            HealthRnCards.clear()
            restorePage()
            media?.let { host.removeView(it); it.dispose() }
            media = null
        }

        fun close() {
            host.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(draw)
            clear()
        }
    }
}