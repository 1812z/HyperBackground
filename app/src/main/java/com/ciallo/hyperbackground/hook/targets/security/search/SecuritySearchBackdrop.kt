package com.ciallo.hyperbackground.hook.targets.security.search

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import com.ciallo.hyperbackground.appearance.KEY_APP_COMPONENT_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_APP_SCOPE_DISABLED
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_GLOBAL_WALLPAPER
import com.ciallo.hyperbackground.appearance.KEY_COMPONENT_LAYOUT_CLEANUP
import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_PREFERENCES
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.layer.GLOBAL_SESSION
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layoutCleanupAllowedFor
import com.ciallo.hyperbackground.hook.background.surface.findActivity
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import org.luckypray.dexkit.DexKitBridge
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

internal object SecuritySearchBackdrop {
    private const val PANEL = "miuix.appcompat.internal.app.widget.SearchActionModeView"
    private class Tracked(view: View) {
        val mask = WeakReference(view)
        val paint = SearchMaskLease<Drawable>()
        var session: WeakReference<LayerSession>? = null
        fun restore() {
            mask.get()?.let { view -> paint.restore(view.background) { view.background = it } }
            session = null
        }
    }
    // Accessed only on the UI thread. A pending inflation must not retain a dead Activity.
    private val masks = WeakHashMap<Activity, Tracked>()
    private val handler = Handler(Looper.getMainLooper())
    private val policyChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_COMPONENT_LAYOUT_CLEANUP || key == KEY_COMPONENT_GLOBAL_WALLPAPER ||
            key == KEY_APP_SCOPE_DISABLED || key == KEY_APP_COMPONENT_DISABLED) {
            handler.post { masks.keys.toList().forEach(::sync) }
        }
    }

    fun install(loader: ClassLoader) {
        runCatching {
            val type = Class.forName(PANEL, false, loader)
            val method = resolveGetter(type, loader) ?: return
            hookMethod(method) {
                val mask = result as? FrameLayout ?: return@hookMethod
                val owner = thisObject as? View ?: return@hookMethod
                val activity = findActivity(owner.context) ?: return@hookMethod
                if (activity.javaClass.name != SearchMaskPolicy.APP_MANAGER ||
                    activity.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER ||
                    mask.javaClass != FrameLayout::class.java || !isSearchMask(activity, mask)) return@hookMethod
                val old = masks[activity]
                if (old?.mask?.get() !== mask) {
                    old?.restore()
                    masks[activity] = Tracked(mask)
                }
                // getDimView inflates the clickable frame before DimViewAnimationProcessor starts.
                // Alter only its solid backing paint, not the frame, children, click listener or alpha.
                sync(activity)
            }
            HookRuntime.remotePreferences(SETTINGS_APPEARANCE_PREFERENCES)
                ?.registerOnSharedPreferenceChangeListener(policyChanged)
        }.onFailure { HookRuntime.log("[HyperBackground] app manager search backdrop unavailable: ${it.javaClass.simpleName}") }
    }

    private fun resolveGetter(type: Class<*>, loader: ClassLoader): Method? {
        type.declaredMethods.singleOrNull { it.name == "getDimView" && it.parameterCount == 0 &&
            !Modifier.isStatic(it.modifiers) && it.returnType == View::class.java }?.let { return it }
        // On renamed getters accept a single View-returning method that inflates a ViewStub and
        // looks up an existing child. The returned view is independently checked by resource ID.
        System.loadLibrary("dexkit")
        DexKitBridge.create(loader, false).use { bridge ->
            return bridge.getClassData(type)?.methods?.filter { method ->
                method.returnTypeName == "android.view.View" && method.paramTypeNames.isEmpty() &&
                    method.invokes.any { it.className == "android.view.ViewStub" && it.name == "inflate" } &&
                    method.invokes.any { it.name == "findViewById" && it.className.startsWith("android.view.") }
            }?.singleOrNull()?.getMethodInstance(loader)?.takeUnless { Modifier.isStatic(it.modifiers) }
        }
    }

    private fun isSearchMask(activity: Activity, mask: View): Boolean {
        val parent = mask.parent as? ViewGroup ?: return false
        val lp = mask.layoutParams ?: return false
        return mask.rootView === activity.window?.peekDecorView() &&
            lp.width == ViewGroup.LayoutParams.MATCH_PARENT && lp.height == ViewGroup.LayoutParams.MATCH_PARENT &&
            mask.isClickable && idName(mask) == "search_mask" &&
            (parent.javaClass.name == "miuix.appcompat.internal.app.widget.ActionBarOverlayLayout" ||
                idName(parent) == "action_bar_overlay_layout")
    }

    private fun idName(view: View): String? = runCatching {
        if (view.id <= 0) null else view.resources.getResourceEntryName(view.id)
    }.getOrNull()

    fun onReady(activity: Activity, session: LayerSession) {
        if (masks.containsKey(activity) && activity.getAdditionalInstanceField(GLOBAL_SESSION) === session) sync(activity)
    }

    fun onRemoved(activity: Activity, session: LayerSession) {
        masks[activity]?.takeIf { it.session?.get() === session }?.restore()
    }

    private fun sync(activity: Activity) {
        val state = masks[activity] ?: return
        val mask = state.mask.get() ?: run { masks.remove(activity); return }
        val session = activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession
        val flags = activity.window?.attributes?.flags ?: return state.restore()
        if (activity.isFinishing || activity.isDestroyed || !isSearchMask(activity, mask) ||
            !SearchMaskPolicy.eligible(activity.javaClass.name, idName(mask).orEmpty(),
                flags and WindowManager.LayoutParams.FLAG_SECURE != 0,
                session != null && session.media.isReady && !session.media.isDisposed && session.media.parent != null,
                layoutCleanupAllowedFor(activity.packageName))) return state.restore()
        if (session == null) return
        if (state.session?.get() !== session) state.restore()
        state.session = WeakReference(session)
        state.paint.clear(mask.background, ::isPlainMaterial) { mask.background = it }
    }

    private fun isPlainMaterial(drawable: Drawable): Boolean {
        if (drawable.alpha != 255 || drawable.isStateful || drawable.colorFilter != null) return false
        val color = when (drawable) {
            is ColorDrawable -> drawable.color
            is GradientDrawable -> if (drawable.shape == GradientDrawable.RECTANGLE && drawable.colors == null &&
                drawable.cornerRadii == null && drawable.cornerRadius == 0f) drawable.color?.defaultColor else null
            else -> null
        }
        return SearchMaskPolicy.plainSearchColor(color)
    }
}
