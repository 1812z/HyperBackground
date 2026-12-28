package com.ciallo.hyperbackground.hook.targets.settings

import com.ciallo.hyperbackground.hook.runtime.HookRuntime

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.runtime.bridge.callMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

/**
 * Keeps Settings' search overlays transparent so the home wallpaper remains visible.
 *
 * Search-box material is handled by DynamicSearchMaterialHook. These two masks are page
 * overlays owned by Settings itself and must stay independent from the search component switch:
 * otherwise typing a query makes the opaque loading/mask layer cover the hooked wallpaper.
 */
internal object SettingsSearchMaskOverride {
    fun install(classLoader: ClassLoader) {
        SettingsSurfaceResolver.home(classLoader) { owner ->
            SettingsSurfaceResolver.search(owner, classLoader, { inflate ->
                hookMethod(inflate) {
                    (result as? View)?.let(::clearLoadingMask)
                    clearFragmentMasks(thisObject)
                }
            }, { toggle -> hookMethod(toggle) { clearFragmentMasks(thisObject) } })
        }
    }

    private fun clearFragmentMasks(fragment: Any?) {
        if (fragment == null) return
        runCatching { fragment.callMethod("getView") as? View }
            .getOrNull()
            ?.let(::clearLoadingMask)

        val activity = runCatching { fragment.callMethod("getActivity") as? Activity }
            .getOrNull() ?: return
        val id = activity.resources.getIdentifier("search_mask", "id", activity.packageName)
        if (id != 0) activity.window?.findViewById<View>(id)?.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun clearLoadingMask(root: View) {
        val id = root.resources.getIdentifier("search_loading", "id", root.context.packageName)
        if (id != 0) root.findViewById<View>(id)?.setBackgroundColor(Color.TRANSPARENT)
    }
}
