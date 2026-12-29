package com.ciallo.hyperbackground.hook.targets.settings

import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource

import com.ciallo.hyperbackground.hook.background.layer.GLOBAL_SESSION
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.hook.background.applyGlobal
import com.ciallo.hyperbackground.hook.background.layer.DEVICE_ACTIVE
import com.ciallo.hyperbackground.hook.background.layer.DEVICE_SESSION
import com.ciallo.hyperbackground.hook.background.log
import com.ciallo.hyperbackground.hook.background.removeGlobal
import com.ciallo.hyperbackground.hook.runtime.bridge.callMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.removeAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

internal fun enterDevice(activity: Activity?) {
    if (activity == null) return
    activity.setAdditionalInstanceField(DEVICE_ACTIVE, true)
    removeGlobal(activity)
}

internal fun leaveDevice(activity: Activity?) {
    if (activity == null) return
    if (activity.getAdditionalInstanceField(DEVICE_ACTIVE) != true) return
    activity.removeAdditionalInstanceField(DEVICE_ACTIVE)
    try {
        val decor = activity.window?.decorView
        if (decor != null && !activity.isFinishing) decor.post { applyGlobal(activity) }
    } catch (_: Throwable) {
    }
}

internal fun shouldSuppressDeviceShader(fragment: Any?): Boolean {
    return DeviceShader.hidden(fragment)
}

internal fun applyDevice(fragment: Any?) {
    if (fragment == null) return
    try {
        val context = contextFromFragment(fragment) ?: return
        val activity = activityFromFragment(fragment)
        val source = HookBackgroundSource.query(context, BackgroundContract.DEVICE)
        val old = fragment.getAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession
        if (!source.exists) {
            if (old != null) removeDevice(fragment, old, true)
            if (activity != null) applyFontMode(activity)
            return
        }
        if (old != null && !old.media.loadFailed && old.media.sourceKey() == source.cacheKey()
            && old.media.parent != null && old.media.parent === old.backgroundView.parent
            && SettingsSurfaceResolver.background(fragment) === old.backgroundView
        ) {
            DeviceShader.bindDedicated(fragment, old)
            old.media.onHostResume()
            if (activity != null) applyFontMode(activity)
            return
        }
        val rememberedVisibility = old?.originalVisibility ?: Int.MIN_VALUE
        val field = SettingsSurfaceResolver.background(fragment)
        if (field !is View) return
        val backgroundView: View = field
        if (backgroundView.parent !is ViewGroup) return
        val parent = backgroundView.parent as ViewGroup
        val media = BackgroundMediaView(context, source)
        if (old != null) removeDevice(fragment, old, false)
        if (rememberedVisibility != Int.MIN_VALUE) {
            backgroundView.visibility = rememberedVisibility
        }
        var index = parent.indexOfChild(backgroundView)
        if (index < 0) index = 0
        try {
            parent.addView(media, index + 1, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } catch (e: Throwable) {
            media.dispose()
            backgroundView.visibility =
                if (rememberedVisibility != Int.MIN_VALUE) rememberedVisibility else View.VISIBLE
            throw e
        }
        val session = DeviceSession(
            backgroundView,
            if (rememberedVisibility != Int.MIN_VALUE) rememberedVisibility else backgroundView.visibility,
            media)
        fragment.setAdditionalInstanceField(DEVICE_SESSION, session)
        DeviceShader.bindDedicated(fragment, session)
        if (activity != null) applyFontMode(activity)
    } catch (error: Throwable) {
        log("applyDevice", error)
    }
}

internal fun stopDevice(fragment: Any?) {
    if (fragment == null) return
    try {
        val s = fragment.getAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession
        if (s != null) s.media.onHostStop()
    } catch (error: Throwable) {
        log("stopDevice", error)
    }
}

internal fun destroyDevice(fragment: Any?, resumeNative: Boolean = false) {
    if (fragment == null) return
    try {
        DeviceShader.releaseDedicated(fragment, resumeNative)
        val session = fragment.removeAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession
        if (session != null) removeDeviceView(session, true)
    } catch (error: Throwable) {
        log("destroyDevice", error)
    }
}

private fun removeDevice(fragment: Any, session: DeviceSession, restoreBackground: Boolean) {
    DeviceShader.releaseDedicated(fragment, resumeNative = true)
    fragment.removeAdditionalInstanceField(DEVICE_SESSION)
    removeDeviceView(session, restoreBackground)
}

private fun removeDeviceView(session: DeviceSession, restoreBackground: Boolean) {
    val parent = session.media.parent as? ViewGroup
    if (parent != null) parent.removeView(session.media)
    session.media.dispose()
    if (restoreBackground) session.backgroundView.visibility = session.originalVisibility
}

private fun stopOriginalShader(fragment: Any?, backgroundView: View) {
    fragment?.let(SettingsSurfaceResolver::stopController)
    try {
        backgroundView.setRenderEffect(null)
    } catch (_: Throwable) {
    }
}

private fun contextFromFragment(fragment: Any?): Context? {
    val context = fragment?.callMethod("getContext")
    if (context is Context) return context
    val activity = fragment?.callMethod("getActivity")
    return if (activity is Context) activity else null
}

private fun activityFromFragment(fragment: Any?): Activity? {
    return try {
        fragment?.callMethod("getActivity") as? Activity
    } catch (_: Throwable) {
        null
    }
}

internal class DeviceSession(
    val backgroundView: View,
    val originalVisibility: Int,
    val media: BackgroundMediaView,
)

/** The fragment and the inherited wallpaper may arrive in either order. */
internal object DeviceShader {
    private const val KEY = "hyperbackground.settings.deviceShader"
    var start: java.lang.reflect.Method? = null

    private class Binding(val activity: Activity, val fragment: Any, val effect: View, val dedicated: Boolean) :
        View.OnAttachStateChangeListener, android.view.ViewTreeObserver.OnGlobalLayoutListener {
        private var media: BackgroundMediaView? = null
        private var firstFrame: (() -> Unit)? = null
        private var tree: android.view.ViewTreeObserver? = null
        private var hidden = false
        private var closed = false
        private var detached: View? = null

        private fun ownsBinding() = !closed && activity.binding() === this
        private fun currentEffect() = ownsBinding() && !activity.isFinishing && !activity.isDestroyed &&
            activityFromFragment(fragment) === activity &&
            SettingsSurfaceResolver.background(fragment) === effect

        private fun sameWindow(view: View): Boolean {
            val decor = activity.window?.decorView ?: return false
            return view !== detached && view.isAttachedToWindow && decor.windowToken != null &&
                view.windowToken == decor.windowToken && view.rootView === decor.rootView
        }

        private fun currentRoot(): View? =
            runCatching { fragment.callMethod("getView") as? View }.getOrNull()

        private fun currentMedia(next: BackgroundMediaView): Boolean =
            if (dedicated) {
                val session = fragment.getAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession
                session != null && session.media === next && session.backgroundView === effect &&
                    next.parent != null && next.parent === effect.parent
            } else (activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession)?.media === next

        private fun isReady(next: BackgroundMediaView): Boolean =
            DeviceShaderReadiness.canHide(
                currentEffect() && media === next && currentMedia(next),
                next.hasRenderedFrame && !next.loadFailed,
                sameWindow(next) && next.isShown,
                sameWindow(effect),
                currentRoot()?.let { sameWindow(it) && it.isShown } == true,
            )

        private fun restore(resume: Boolean) {
            if (!hidden) return
            hidden = false
            if (effect.visibility != View.INVISIBLE) return
            effect.visibility = View.VISIBLE
            if (resume && currentEffect() && sameWindow(effect) &&
                currentRoot()?.let { sameWindow(it) && it.isShown } == true) {
                runCatching { start?.invoke(fragment, true) }
            }
        }

        fun reconcile(): Boolean {
            val next = media
            if (next == null || !isReady(next)) {
                restore(true)
                return false
            }
            if (hidden && effect.visibility == View.GONE) hidden = false
            // A native GONE/INVISIBLE view does not belong to us. Claim only a visible effect.
            if (effect.visibility == View.VISIBLE && effect.isShown) {
                hidden = true
                effect.visibility = View.INVISIBLE
                stopOriginalShader(fragment, effect)
                com.ciallo.hyperbackground.hook.runtime.HookRuntime.log(
                    "[HyperBackground] settings device glow suppressed after ready+attach"
                )
            }
            return hidden && effect.visibility == View.INVISIBLE
        }

        private fun observeLayout() {
            if (closed || media == null || !effect.isAttachedToWindow) return
            val observer = effect.viewTreeObserver
            if (!observer.isAlive || tree === observer) return
            stopObservingLayout()
            tree = observer
            observer.addOnGlobalLayoutListener(this)
        }

        private fun stopObservingLayout() {
            tree?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            tree = null
        }

        private fun clearMedia(resume: Boolean) {
            val previous = media
            if (previous != null) {
                if (previous.onFirstFrame === firstFrame) previous.onFirstFrame = null
                previous.removeOnAttachStateChangeListener(this)
            }
            media = null
            firstFrame = null
            stopObservingLayout()
            restore(resume)
        }

        fun setMedia(next: BackgroundMediaView?, resume: Boolean = true) {
            if (closed) return
            if (media !== next) {
                clearMedia(resume)
                if (next != null) {
                    media = next
                    next.addOnAttachStateChangeListener(this)
                    val callback = {
                        if (ownsBinding() && media === next) reconcile()
                        Unit
                    }
                    firstFrame = callback
                    // Setting the callback can synchronously deliver an already committed frame.
                    next.onFirstFrame = callback
                    if (!next.hasRenderedFrame) next.invalidate()
                }
            }
            observeLayout()
            reconcile()
        }

        fun open() {
            effect.addOnAttachStateChangeListener(this)
        }

        fun close(resume: Boolean = false) {
            if (closed) return
            clearMedia(resume)
            closed = true
            effect.removeOnAttachStateChangeListener(this)
        }

        override fun onViewAttachedToWindow(v: View) {
            if (closed || (v !== effect && v !== media)) return
            if (detached === v) detached = null
            observeLayout()
            reconcile()
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (closed || (v !== effect && v !== media)) return
            // Android can still expose the old attach info during this callback.
            detached = v
            if (v === effect) stopObservingLayout()
            restore(v !== effect)
        }

        override fun onGlobalLayout() {
            // Event-driven, only while this exact effect has a current wallpaper candidate.
            // No hierarchy scan or frame polling; handles the fragment root attaching last.
            reconcile()
        }
    }

    private fun Activity.binding() = getAdditionalInstanceField(KEY) as? Binding

    fun bind(fragment: Any?) {
        if (fragment == null) return
        val activity = activityFromFragment(fragment) ?: return
        val effect = SettingsSurfaceResolver.background(fragment) ?: return
        val old = activity.binding()
        val next = (activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession)?.media
        if (old?.fragment === fragment && old.effect === effect && !old.dedicated) {
            old.setMedia(next)
            return
        }
        old?.close()
        val binding = Binding(activity, fragment, effect, dedicated = false)
        activity.setAdditionalInstanceField(KEY, binding)
        binding.open()
        binding.setMedia(next)
    }

    fun bindDedicated(fragment: Any, session: DeviceSession) {
        val activity = activityFromFragment(fragment) ?: return
        val old = activity.binding()
        if (old?.fragment === fragment && old.effect === session.backgroundView && old.dedicated) {
            old.setMedia(session.media)
            return
        }
        old?.close()
        val binding = Binding(activity, fragment, session.backgroundView, dedicated = true)
        activity.setAdditionalInstanceField(KEY, binding)
        binding.open()
        binding.setMedia(session.media)
    }

    fun wallpaperChanged(activity: Activity, media: BackgroundMediaView?) {
        activity.binding()?.takeUnless { it.dedicated }?.setMedia(media)
    }

    fun releaseDedicated(fragment: Any?, resumeNative: Boolean = false) {
        val binding = activityFromFragment(fragment)?.binding() ?: return
        if (binding.fragment === fragment && binding.dedicated) release(fragment, resumeNative)
    }

    fun releaseInherited(fragment: Any?) {
        val binding = activityFromFragment(fragment)?.binding() ?: return
        if (binding.fragment === fragment && !binding.dedicated) release(fragment, resumeNative = true)
    }

    fun hidden(fragment: Any?): Boolean {
        val binding = activityFromFragment(fragment)?.binding() ?: return false
        return binding.fragment === fragment && binding.reconcile()
    }

    fun release(fragment: Any?, resumeNative: Boolean = false) {
        val activity = activityFromFragment(fragment) ?: return
        val binding = activity.binding() ?: return
        if (binding.fragment !== fragment) return
        binding.close(resumeNative)
        activity.removeAdditionalInstanceField(KEY)
    }
}