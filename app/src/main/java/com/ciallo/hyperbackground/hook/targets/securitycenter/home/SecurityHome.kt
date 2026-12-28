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
internal object SecurityHome : com.ciallo.hyperbackground.hook.materials.card.CardTargetAdapter {
    fun isHomeClass(name: String?): Boolean = name == "com.miui.securityscan.MainActivity" ||
        name == "com.miui.securityscan.MainEntryActivity"

    fun matches(activity: Activity) = activity.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER &&
        isHomeClass(activity.javaClass.name)

    private fun View.entryName() = runCatching { resources.getResourceEntryName(id) }.getOrNull()

    private fun find(root: View, name: String): View? {
        val key = root.resources.getIdentifier(name, "id", root.context.packageName)
        return if (key != 0) root.findViewById(key) else null
    }

    override fun matchesCard(view: View): Boolean = SecurityHomeCardHook.matches(view)

    private val featureOwners = WeakHashMap<View, Unit>()

    private class VideoMask(val video: View) : () -> Unit {
        override fun invoke() = video.setRenderEffect(null)
    }

    fun bind(root: ViewGroup, previous: (() -> Unit)?, clear: (View) -> Unit): (() -> Unit)? {
        clearBackdrop(root, clear)
        val video = scanVideo(root)
        if (previous is VideoMask && previous.video === video) return previous
        previous?.invoke()
        return video?.takeIf(::maskVideo)?.let(::VideoMask)
    }

    private fun scanVideo(root: ViewGroup): View? {
        val frame = find(root, "content_frame") ?: return null
        val video = find(frame, "video_view") ?: return null
        return video.takeIf {
            it.javaClass.name == "com.miui.securityscan.ui.main.MainVideoView" &&
                it.parent === frame && find(it, "texture_view")?.parent === it
        }
    }

    // Mask the square video and its fallback image together. Score labels are siblings.
    private fun maskVideo(video: View): Boolean {
        val size = video.layoutParams.width
        if (size <= 0 || video.layoutParams.height != size) return false
        return runCatching {
            val shader = android.graphics.RuntimeShader("""
                uniform shader source;
                uniform float size;
                half4 main(float2 p) {
                    float r = length(p / size - float2(0.49, 0.505));
                    return source.eval(p) * (1.0 - smoothstep(0.315, 0.345, r));
                }
            """)
            shader.setFloatUniform("size", size.toFloat())
            video.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "source"))
        }.isSuccess
    }

    override fun ownsDescendant(view: View): Boolean {
        if (view.context.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER) return false
        if (SecurityHomeCardHook.isSplit(view)) return true
        return generateSequence(view.parent as? View) { it.parent as? View }.take(8)
            .any { featureOwners.containsKey(it) }
    }

    override fun release(view: View) { featureOwners.remove(view) }

    /** Verify hp_card_bg_no_shadow_normal's actual two-layer geometry rather than
     * inferring a margin from a view's size, class name, or obfuscated field. */
    override fun featureInsets(view: View, original: Drawable?): Rect? {
        if (view.context.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER ||
            (view.parent as? View)?.entryName() != "card_list" ||
            generateSequence(view.parent as? View) { it.parent as? View }.take(8)
                .none { it.entryName() == "tab_containerview_main" }) return null
        if (matchesCard(view)) {
            val padding = Rect()
            (original as? LayerDrawable)?.let { layers ->
                if (layers.numberOfLayers == 2) layers.getDrawable(0).getPadding(padding)
            }
            return padding
        }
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

    override fun record(view: View, inset: Rect?) {
        if (inset != null) featureOwners[view] = Unit else release(view)
    }

    private fun clearBackdrop(root: ViewGroup, clear: (View) -> Unit) {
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
