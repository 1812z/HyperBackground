package com.ciallo.hyperbackground.hook.background.layer

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.layoutCleanupAllowedFor
import com.ciallo.hyperbackground.hook.background.surface.findActivity
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.getObjectField
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import java.util.WeakHashMap

/** The ranking header and content may be created after the wallpaper is ready. */
internal object FragmentPageFills {
    private val targets = WeakHashMap<View, Int>()

    fun install(pkg: String?, loader: ClassLoader) {
        if (pkg != BackgroundContract.PACKAGE_SECURITY_CENTER) return
        try {
            hookMethod(
                "com.miui.networkassistant.ui.fragment.TrafficSortedFragment", loader,
                "onCreateView2", LayoutInflater::class.java, ViewGroup::class.java, Bundle::class.java,
                after = {
                    fun field(name: String) = runCatching { thisObject?.getObjectField(name) as? View }.getOrNull()
                    register(field("mContentView"), "view_root", "na_background_color")
                    register(field("mHeaderView"), "layout_show", "na_background_color")
                })
        } catch (error: Throwable) {
            logHookError("FragmentPageFills/$pkg", error)
        }
    }

    private fun register(root: View?, name: String, fill: String) {
        if (root == null) return
        val activity = findActivity(root.context) ?: return
        val res = root.resources
        val id = res.getIdentifier(name, "id", activity.packageName)
        val color = res.getIdentifier(fill, "color", activity.packageName)
        if (id == 0 || color == 0) return
        val view = root.findViewById<View>(id) ?: return
        targets[view] = color
        val session = activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession ?: return
        if (session.media.isReady && !session.media.isDisposed) apply(view, color, session)
    }

    fun onReady(activity: Activity, session: LayerSession) {
        targets.forEach { (view, color) ->
            if (findActivity(view.context) === activity) apply(view, color, session)
        }
    }

    private fun apply(view: View, color: Int, session: LayerSession) {
        if (!layoutCleanupAllowedFor(view.context.packageName)) return
        val native = view.background as? ColorDrawable ?: return
        if (native.color == view.context.getColor(color)) session.clearFragmentFill(view, native)
    }
}
