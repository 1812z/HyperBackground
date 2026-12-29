package com.ciallo.hyperbackground.hook.targets.contacts.dialpad

import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.removeAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.log

/**
 * DialpadLayout is inflated by a ViewStub. The hook applies this underlay before its first draw;
 * the activity refresh path reuses the same session when the page resumes.
 * The native panel supplies the geometry (including 9-patch shadow padding), while the separate
 * layer carries the backdrop/image and tint below the keys. Keep the original background for
 * restoration when the feature is disabled or its configuration changes.
 */
internal object DialpadBackgroundController {
    private val sessionKey = BuildConfig.APPLICATION_ID + ".hook.dialpad.session"
    private val configKey = BuildConfig.APPLICATION_ID + ".hook.dialpad.config"
    private val panelBackgroundKey = BuildConfig.APPLICATION_ID + ".hook.contacts.bg.saved"

    fun refresh(activity: Activity) {
        val id = try {
            activity.resources.getIdentifier("dialer_background_view", "id", activity.packageName)
        } catch (_: Throwable) {
            0
        }
        if (id == 0) return
        var view = activity.findViewById<View>(id)?.parent as? View
        while (view != null) {
            if (isDialpad(view)) {
                apply(view)
                return
            }
            view = view.parent as? View
        }
    }

    /** Verified native hierarchy: panel and keypad are distinct direct siblings. */
    fun isDialpad(view: View): Boolean {
        val root = view as? ViewGroup ?: return false
        if (root.context.packageName != BackgroundContract.PACKAGE_CONTACTS) return false
        fun child(name: String): View? {
            val id = root.resources.getIdentifier(name, "id", root.context.packageName)
            return if (id == 0) null else root.findViewById(id)
        }
        val panel = child("dialer_background_view") ?: return false
        val keys = child("dialpad_container") ?: return false
        val input = child("dialer_input_container") ?: return false
        val keyGrid = child("dialpad_keys_container") ?: return false
        return panel !== keys && panel.parent === root && keys.parent === root &&
            input !== keyGrid && input !== panel && keyGrid !== panel
    }

    fun onInflated(host: ViewGroup) {
        // Contacts pre-inflates on a worker. Attach is on the UI thread, before
        // the first measure, and also works for nested and asynchronous inflation.
        host.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                host.removeOnAttachStateChangeListener(this)
                if (host.getAdditionalInstanceField(sessionKey) == null) apply(host)
            }
            override fun onViewDetachedFromWindow(view: View) = Unit
        })
    }

    fun setAnimating(host: ViewGroup, active: Boolean) {
        (host.getAdditionalInstanceField(sessionKey) as? DialpadLayerSession)?.setAnimating(active)
    }

    fun apply(dialpadView: View?) {
        val dialpad = dialpadView as? ViewGroup ?: return
        if (!isDialpad(dialpad)) return
        try {
            val ctx = dialpad.context
            val enabled = HookRuntime.preferences().getBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, true)
            val opacity = HookRuntime.preferences().getInt(BackgroundContract.CONTACTS_DIALPAD_OPACITY, 60)
            val padAlpha = opacity.coerceIn(0, 100) / 100f
            val mode = HookRuntime.preferences().getInt(
                BackgroundContract.CONTACTS_DIALPAD_BG_MODE, BackgroundContract.CONTACTS_DIALPAD_BG_DEFAULT)

            val bgId = ctx.resources.getIdentifier("dialer_background_view", "id", ctx.packageName)
            val containerId = ctx.resources.getIdentifier("dialpad_container", "id", ctx.packageName)
            val bgView = if (bgId == 0) null else dialpad.findViewById<View>(bgId)
            val container = if (containerId == 0) null else dialpad.findViewById<View>(containerId)
            // The native 9-patch's bounds and padding define the opaque panel inside its shadow.
            val panel = bgView ?: container ?: dialpad
            bgView?.setAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD, true)
            container?.setAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD, true)

            val source = HookBackgroundSource.query(ctx, BackgroundContract.CONTACTS_DIALPAD)
            val custom = enabled && mode == BackgroundContract.CONTACTS_DIALPAD_BG_CUSTOM &&
                source.exists && !source.isVideo()
            val key = "$enabled:$opacity:$mode:${source.cacheKey()}"
            val old = dialpad.getAdditionalInstanceField(sessionKey) as? DialpadLayerSession
            if (old?.matches(dialpad, panel, bgView) == true &&
                dialpad.getAdditionalInstanceField(configKey) == key) {
                old.onHostResume()
                return
            }

            removeMedia(dialpad)
            restorePanelBackground(container)
            container?.alpha = 1f
            if (!enabled) return
            val layer = if (custom) {
                DialpadImageView(ctx, source, padAlpha)
            } else {
                DialpadBackdropView(
                    ctx,
                    bgView?.background ?: container?.background,
                    padAlpha,
                    if (source.blurEnabled) source.blurRadius else 0,
                    // Both full and compact OEM layouts put the panel and keys side by side
                    // in the view tree. Never turn an unknown host or keypad button into a lens.
                    bgView != null && container != null && bgView !== container &&
                        bgView.parent === dialpad && container.parent === dialpad,
                )
            }
            val session = DialpadLayerSession(dialpad, panel, bgView, layer)
            dialpad.setAdditionalInstanceField(sessionKey, session)
            session.attach()
            clearPanelBackground(container)
            dialpad.setAdditionalInstanceField(configKey, key)
        } catch (error: Throwable) {
            log("[HyperBackground] applyDialpadOnInflate failed: $error")
            log(error)
        }
    }

    private fun setBackgroundPreservingPadding(view: View, drawable: Drawable) {
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        val bottom = view.paddingBottom
        view.background = drawable
        view.setPadding(left, top, right, bottom)
    }

    private fun clearPanelBackground(container: View?) {
        if (container == null) return
        try {
            val bg = container.background
            if (bg != null) {
                if (container.getAdditionalInstanceField(panelBackgroundKey) == null) {
                    container.setAdditionalInstanceField(panelBackgroundKey, bg)
                }
                setBackgroundPreservingPadding(container, ColorDrawable(Color.TRANSPARENT))
            }
            container.alpha = 1f
        } catch (_: Throwable) {
        }
    }

    private fun restorePanelBackground(container: View?) {
        if (container == null) return
        try {
            val saved = container.getAdditionalInstanceField(panelBackgroundKey)
            if (saved is Drawable) {
                setBackgroundPreservingPadding(container, saved)
                container.removeAdditionalInstanceField(panelBackgroundKey)
            }
            restoreColorFilter(container.background)
        } catch (_: Throwable) {
        }
    }

    private fun restoreColorFilter(bg: Drawable?) {
        if (bg == null) return
        try {
            bg.mutate().clearColorFilter()
            when (bg) {
                is android.graphics.drawable.StateListDrawable ->
                    for (i in 0 until bg.stateCount) restoreColorFilter(bg.getStateDrawable(i))
                is android.graphics.drawable.LayerDrawable ->
                    for (i in 0 until bg.numberOfLayers) restoreColorFilter(bg.getDrawable(i))
            }
        } catch (_: Throwable) {
        }
    }

    private fun removeMedia(dialpad: ViewGroup) {
        try {
            (dialpad.getAdditionalInstanceField(sessionKey) as? DialpadLayerSession)?.dispose()
            dialpad.removeAdditionalInstanceField(sessionKey)
            dialpad.removeAdditionalInstanceField(configKey)
        } catch (_: Throwable) {
        }
    }
}
