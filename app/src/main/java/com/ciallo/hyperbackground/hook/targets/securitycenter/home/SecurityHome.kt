package com.ciallo.hyperbackground.hook.targets.securitycenter.home

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import java.util.WeakHashMap
import com.ciallo.hyperbackground.background.config.BackgroundContract

/** Public manifest entry and the page hierarchy proven by native XML. No private method matching. */
internal object SecurityHome {
    fun isHomeClass(name: String?): Boolean = name == "com.miui.securityscan.MainActivity" ||
        name == "com.miui.securityscan.MainEntryActivity"

    fun matches(activity: Activity) = activity.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER &&
        isHomeClass(activity.javaClass.name)

    private fun View.entryName() = runCatching { resources.getResourceEntryName(id) }.getOrNull()

    private fun find(root: View, name: String): View? {
        val key = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (key != 0) root.findViewById(key) else null
    }

    private val featureOwners = WeakHashMap<View, Unit>()

    fun ownsDescendant(view: View): Boolean {
        if (view.context.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER) return false
        return generateSequence(view.parent as? View) { it.parent as? View }.take(8)
            .any { featureOwners.containsKey(it) }
    }

    fun release(view: View) { featureOwners.remove(view) }

    /** Verify hp_card_bg_no_shadow_normal's actual two-layer geometry rather than
     * inferring a margin from a view's size, class name, or obfuscated field. */
    fun featureInsets(view: View, original: Drawable?): Rect? {
        if (view.context.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER ||
            (view.parent as? View)?.entryName() != "card_list" ||
            generateSequence(view.parent as? View) { it.parent as? View }.take(8)
                .none { it.entryName() == "tab_containerview_main" }) return null
        val layers = original as? LayerDrawable ?: return null
        if (layers.numberOfLayers != 2 || layers.paddingMode != LayerDrawable.PADDING_MODE_NEST) return null
        val spacer = layers.getDrawable(0) as? GradientDrawable ?: return null
        val plate = layers.getDrawable(1) as? GradientDrawable ?: return null
        if (spacer.color?.defaultColor != android.graphics.Color.TRANSPARENT || plate.cornerRadius <= 0f) return null
        val inset = Rect()
        if (!spacer.getPadding(inset) || inset.top <= 0 || inset.top != inset.bottom ||
            inset.left != 0 || inset.right != 0) return null
        val expected = view.resources.getIdentifier("hp_card_layout_line_height_half", "dimen", view.context.packageName)
        if (expected == 0 || inset.top != view.resources.getDimensionPixelSize(expected)) return null
        return inset
    }

    fun record(view: View, inset: Rect?) {
        if (inset != null) featureOwners[view] = Unit else release(view)
    }

    fun clearBackdrop(root: ViewGroup, clear: (View) -> Unit) {
        val list = find(root, "card_list") as? ViewGroup ?: return
        val spring = list.parent as? ViewGroup ?: return
        val body = spring.parent as? ViewGroup ?: return
        val page = body.parent as? ViewGroup ?: return
        if (spring.entryName() != "main_refresh_root" || body.entryName() != "ll_main_refresh_root" ||
            find(page, "rl_main_title")?.parent !== page) return
        val tab = find(root, "tab_containerview_main") as? ViewGroup ?: return
        if (page.parent !== tab) return
        // No traversal into scan animation, feature content, warnings, or result views.
        listOf(root, tab, page, body, spring, list).distinct().forEach(clear)
    }
}
