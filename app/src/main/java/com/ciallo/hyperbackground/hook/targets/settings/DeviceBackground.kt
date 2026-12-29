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
    val session = fragment?.getAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession ?: return DeviceShader.hidden(fragment)
    return session.media.hasRenderedFrame && !session.media.loadFailed &&
        session.media.isAttachedToWindow && session.media.parent === session.backgroundView.parent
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
            if (old.media.hasRenderedFrame) {
                old.backgroundView.visibility = View.INVISIBLE
                stopOriginalShader(fragment, old.backgroundView)
            }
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
        media.onFirstFrame = {
            if (fragment.getAdditionalInstanceField(DEVICE_SESSION) === session &&
                !media.loadFailed && media.parent === parent && backgroundView.parent === parent) {
                backgroundView.visibility = View.INVISIBLE
                stopOriginalShader(fragment, backgroundView)
            }
        }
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

internal fun destroyDevice(fragment: Any?) {
    if (fragment == null) return
    try {
        val session = fragment.removeAdditionalInstanceField(DEVICE_SESSION) as? DeviceSession
        if (session != null) removeDeviceView(session, true)
    } catch (error: Throwable) {
        log("destroyDevice", error)
    }
}

private fun removeDevice(fragment: Any, session: DeviceSession, restoreBackground: Boolean) {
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

private class DeviceSession(
    val backgroundView: View,
    val originalVisibility: Int,
    val media: BackgroundMediaView,
)

/** The fragment and the inherited wallpaper may arrive in either order. */
internal object DeviceShader {
    private const val KEY = "hyperbackground.settings.deviceShader"
    var start: java.lang.reflect.Method? = null

    private class Binding(val fragment: Any, val effect: View) {
        var media: BackgroundMediaView? = null
        var hidden = false

        fun clear(resume: Boolean) {
            media?.onFirstFrame = null
            media = null
            if (!hidden) return
            hidden = false
            if (effect.visibility != View.INVISIBLE) return
            effect.visibility = View.VISIBLE
            if (resume && effect.isAttachedToWindow) runCatching { start?.invoke(fragment, true) }
        }

        fun attach(next: BackgroundMediaView) {
            media = next
            next.onFirstFrame = {
                if (media === next && !next.loadFailed && next.isAttachedToWindow &&
                    effect.isAttachedToWindow && effect.visibility == View.VISIBLE &&
                    SettingsSurfaceResolver.background(fragment) === effect) {
                    hidden = true
                    effect.visibility = View.INVISIBLE
                    SettingsSurfaceResolver.stopController(fragment)
                }
            }
            if (!next.hasRenderedFrame) next.invalidate()
        }
    }

    private fun Activity.binding() = getAdditionalInstanceField(KEY) as? Binding

    fun bind(fragment: Any?) {
        if (fragment == null) return
        val activity = activityFromFragment(fragment) ?: return
        val effect = SettingsSurfaceResolver.background(fragment) ?: return
        val old = activity.binding()
        if (old?.fragment === fragment && old.effect === effect) return
        old?.clear(false)
        val binding = Binding(fragment, effect)
        activity.setAdditionalInstanceField(KEY, binding)
        (activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession)?.media?.let(binding::attach)
    }

    fun wallpaperChanged(activity: Activity, media: BackgroundMediaView?) {
        val binding = activity.binding() ?: return
        if (media == null) binding.clear(!activity.isFinishing && !activity.isDestroyed)
        else binding.attach(media)
    }

    fun hidden(fragment: Any?): Boolean {
        val binding = activityFromFragment(fragment)?.binding() ?: return false
        return binding.fragment === fragment && binding.hidden
    }

    fun release(fragment: Any?) {
        val activity = activityFromFragment(fragment) ?: return
        val binding = activity.binding() ?: return
        if (binding.fragment !== fragment) return
        activity.removeAdditionalInstanceField(KEY)
        binding.clear(false)
    }
}
