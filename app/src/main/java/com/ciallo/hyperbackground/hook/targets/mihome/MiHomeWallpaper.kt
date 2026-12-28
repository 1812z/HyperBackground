package com.ciallo.hyperbackground.hook.targets.mihome

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import java.lang.reflect.Field
import java.lang.ref.WeakReference
import org.luckypray.dexkit.DexKitBridge

/** Mi Home saves the original ImageView drawable and its RN plugin rejects setBackground.
 * Never delegate this package to generic layout/material hooks. Unknown homes remain native. */
internal object MiHomeWallpaper {
    private var current = WeakReference<Activity>(null)
    private var backdrop: Field? = null
    private var layer: HomeLayer? = null
    private var pending: View.OnLayoutChangeListener? = null
    private var pendingRoot: View? = null

    fun install(loader: ClassLoader) {
        val home = runCatching { Class.forName(MiHomePolicy.HOME, false, loader) }.getOrNull() ?: return
        MiHomeCards.install(home, loader)
        val shape = VerifiedMethodShape(home, Void.TYPE, arrayOf(Bundle::class.java), ImageView::class.java)
        // Only hook methods actually declared by the home class, never its Activity superclass.
        val resume = runCatching { home.getDeclaredMethod("onResume") }.getOrNull() ?: return
        val stop = runCatching { home.getDeclaredMethod("onStop") }.getOrNull() ?: return
        val destroy = runCatching { home.getDeclaredMethod("onDestroy") }.getOrNull() ?: return
        hookMethod(resume) {
            val a = thisObject as? Activity ?: return@hookMethod
            if (!MiHomePolicy.isHome(a.javaClass.name)) return@hookMethod
            if (current.get() !== a) { release(); MiHomeCards.unbind() }
            current = WeakReference(a)
            refresh(a)
            if (eligible(a)) PageRandomRefreshHook.requestGlobal(a)
        }
        fun stopOwner(instance: Any?) {
            if (current.get() === instance) {
                release()
                MiHomeCards.unbind()
                current.clear()
            }
        }
        hookMethod(stop, before = { stopOwner(thisObject) })
        hookMethod(destroy, before = { stopOwner(thisObject) })
        VerifiedMethodCache.resolve("mi-home-wallpaper-v1", home, loader, shape, { true }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val owner = bridge.getClassData(home) ?: return@use null
                val save = owner.methods.singleOrNull { it.name == "onSaveInstanceState" &&
                    it.returnTypeName == "void" && it.paramTypeNames == listOf("android.os.Bundle") } ?: return@use null
                if (save.invokes.none { it.name == "getDrawable" && it.className == "android.widget.ImageView" } ||
                    save.invokes.none { it.name == "mutate" && it.className == "android.graphics.drawable.Drawable" }) return@use null
                val field = save.usingFields.map { it.field }.distinctBy { it.descriptor }
                    .singleOrNull { it.className == home.name && it.typeName == ImageView::class.java.name } ?: return@use null
                VerifiedMembers(save.getMethodInstance(loader), field.getFieldInstance(loader))
            }
        }) { member ->
            backdrop = member.field
            current.get()?.let(::refresh)
        }
    }

    private fun eligible(a: Activity): Boolean = !a.isDestroyed && !a.isFinishing &&
        (a.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) == 0 &&
        globalWallpaperAllowedFor(a.packageName)

    private fun refresh(a: Activity) {
        if (backdrop == null || current.get() !== a) return
        runCatching { (backdrop?.get(a) as? ImageView)?.let { MiHomeCards.bind(a, it) } }
        if (!eligible(a)) return
        val source = HookBackgroundSource.query(a, BackgroundContract.GLOBAL)
        if (!source.exists) { release(); return }
        fun bind(): Boolean {
            if (current.get() !== a || !eligible(a)) return false
            val target = runCatching { backdrop?.get(a) as? ImageView }.getOrNull() ?: return false
            val parent = target.parent as? ViewGroup ?: return false
            val params: ViewGroup.LayoutParams = when (val p = target.layoutParams) {
                is FrameLayout.LayoutParams -> if (parent is FrameLayout) FrameLayout.LayoutParams(p) else return false
                is RelativeLayout.LayoutParams -> if (parent is RelativeLayout) RelativeLayout.LayoutParams(p) else return false
                else -> return false
            }
            if (target.id == View.NO_ID || target.isClickable || target.width <= 0 || target.height <= 0) return false
            if (layer?.matches(target, source.cacheKey()) == true) return true
            release()
            val media = BackgroundMediaView(a, source)
            // Above the OEM image but below all controls. Never set its drawable/background,
            // layout params or alpha. Invisible/other tabs still use the app's original draw tree.
            val lease = HomeLayer(target, parent, media)
            try {
                parent.addView(media, parent.indexOfChild(target) + 1, params)
                lease.start()
                layer = lease
            } catch (_: RuntimeException) {
                lease.close()
            }
            return true
        }
        if (bind() || pending != null) return
        val root = a.window.peekDecorView() ?: return
        val listener = View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> if (bind()) clearPending() }
        pending = listener; pendingRoot = root
        root.addOnLayoutChangeListener(listener)
        root.postDelayed({ if (pending === listener) { bind(); clearPending() } }, 1200)
    }

    private fun clearPending() {
        pending?.let { pendingRoot?.removeOnLayoutChangeListener(it) }
        pendingRoot = null; pending = null
    }
    private fun release() { clearPending(); layer?.close(); layer = null }

    private class HomeLayer(
        private val image: ImageView, private val parent: ViewGroup, private val media: BackgroundMediaView,
    ) {
        private val opacity = media.alpha
        fun matches(target: ImageView, key: String) = target === image && media.sourceKey() == key
        private val sync = ViewTreeObserver.OnPreDrawListener {
            val attached = image.parent === parent && media.parent === parent
            val vis = if (attached) image.visibility else View.GONE
            if (media.visibility != vis) media.visibility = vis
            val alpha = opacity * image.alpha
            if (media.alpha != alpha) media.alpha = alpha
            true
        }
        fun start() {
            media.visibility = image.visibility
            media.alpha = opacity * image.alpha
            parent.viewTreeObserver.addOnPreDrawListener(sync)
        }
        fun close() {
            val observer = parent.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(sync)
            (media.parent as? ViewGroup)?.removeView(media)
            media.dispose()
        }
    }
}
