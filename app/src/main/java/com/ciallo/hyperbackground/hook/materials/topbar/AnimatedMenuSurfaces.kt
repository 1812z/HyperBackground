package com.ciallo.hyperbackground.hook.materials.topbar

import android.animation.ValueAnimator
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** MIUIX animates the actual menu background (and, on some versions, its hardware blend).
 * Never exchange that drawable or write glass parameters on that render node. */
internal class AnimatedMenuSurfaces(
    private val releaseMaterial: (View) -> Unit,
) {
    private data class Contract(val content: Method, val container: Method, val floating: Method)
    private val classes = mutableMapOf<Class<*>, Contract?>()
    private val observed = mutableSetOf<Method>()
    private val leases = WeakHashMap<LinearLayout, WeakReference<Layer>>()
    private val nativeGlass = NativeMenuGlass()

    // Zero layout contribution. The original icon, accessibility target and hit region remain native.
    private class Layer(val owner: LinearLayout, val contract: Contract, val animatorTag: Int) :
        View(owner.context), ValueAnimator.AnimatorUpdateListener {
        private var animator: ValueAnimator? = null
        private var muted: android.graphics.drawable.Drawable? = null
        private var savedAlpha = 255
        private var savedColor: Int? = null
        var liquidMode = false
        private fun muteNativeFill() {
            val drawable = owner.background
            if (drawable !== muted) {
                releaseFill()
                // The module layer paints the resting fill. Never flatten a ripple/selector
                // or remove the drawable that FloatingEffectHelper's animator still owns.
                if (drawable?.javaClass?.name == "miuix.appcompat.internal.graphics.drawable.RoundStateDrawable") {
                    muted = drawable
                    savedAlpha = drawable.alpha
                }
            }
            muted?.let { drawable ->
                if (liquidMode) {
                    // RoundStateDrawable#getAlpha is inherited and always reports 255 on
                    // this MIUIX build. Base fill and interaction overlay are separate colors.
                    // Mute only the base so pressed/hover feedback remains native.
                    runCatching {
                        val color = drawable.javaClass.getMethod("getColor").invoke(drawable) as Int
                        if (color ushr 24 != 0) {
                            savedColor = color
                            drawable.javaClass.getMethod("setColor", Int::class.javaPrimitiveType)
                                .invoke(drawable, color and 0x00FFFFFF)
                        }
                    }
                } else if (drawable.alpha != 0) drawable.alpha = 0
            }
        }
        fun releaseFill() {
            muted?.let { drawable ->
                if (liquidMode) {
                    savedColor?.let { old ->
                        runCatching {
                            val current = drawable.javaClass.getMethod("getColor").invoke(drawable) as Int
                            if (current ushr 24 == 0) drawable.javaClass.getMethod("setColor", Int::class.javaPrimitiveType)
                                .invoke(drawable, old)
                        }
                    }
                } else drawable.alpha = savedAlpha
            }
            savedColor = null
            muted = null
        }
        var target = false
        init {
            isClickable = false
            isFocusable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            clipToOutline = true
            alpha = 0f
        }
        override fun layout(l: Int, t: Int, r: Int, b: Int) {
            super.layout(0, 0, owner.width, owner.height)
        }
        fun sync() {
            muteNativeFill()
            val current = (owner.getTag(animatorTag) as? ValueAnimator)?.takeIf { it.isStarted }
            target = runCatching { contract.floating.invoke(owner) as? Boolean }.getOrNull() ?: false
            if (animator !== current) {
                stop()
                animator = current
                current?.addUpdateListener(this)
            }
            alpha = MenuMotionPolicy.opacity(owner.background != null, target, current?.animatedFraction)
        }
        override fun onAnimationUpdate(animation: ValueAnimator) {
            if (animation === animator && owner.getTag(animatorTag) === animation) {
                alpha = MenuMotionPolicy.opacity(owner.background != null, target, animation.animatedFraction)
            }
        }
        fun stop() { animator?.removeUpdateListener(this); animator = null }
        override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    }

    fun sync(owner: LinearLayout, active: Boolean, config: DynamicMaterialPalette, module: XposedModule, apply: (View) -> Unit): Boolean {
        val liquidMode = config.mode == CARD_BACKGROUND_LIQUID
        fun allowLiquid() = liquidMode && LiquidBackdrops.source(owner, allowHostOverlay = true) != null
        val existing = leases[owner]?.get()
        if (existing != null) {
            if (!active || (liquidMode && !allowLiquid()) || existing.liquidMode != liquidMode ||
                owner.childCount != 2 || owner.getChildAt(0) !== existing ||
                !isIcon(owner.getChildAt(1))) {
                nativeGlass.release(owner)
                release(owner, existing)
            } else if (!liquidMode && nativeGlass.sync(owner, config, active, existing.animatorTag, module)) {
                release(owner, existing)
            } else {
                existing.sync()
                apply(existing)
                if (liquidMode) {
                    if (existing.background is android.graphics.drawable.InsetDrawable)
                        nativeGlass.sync(owner, config, active, existing.animatorTag, module, liquidReady = true)
                    else { nativeGlass.release(owner); release(owner, existing) }
                }
            }
            return true
        }
        if (owner.childCount != 1 || !isIcon(owner.getChildAt(0))) return false
        if (!owner.isAttachedToWindow || owner.width <= 0 || owner.height <= 0 ||
            owner.layoutTransition != null || owner.showDividers != LinearLayout.SHOW_DIVIDER_NONE) return true
        val icon = owner.getChildAt(0)
        val packageName = runCatching { owner.resources.getResourcePackageName(icon.id) }.getOrNull() ?: return true
        val tag = owner.resources.getIdentifier("floating_animator_tag", "id", packageName)
        if (tag == 0) return true
        val type = owner.javaClass
        if (!classes.containsKey(type)) classes[type] = resolve(type, module)
        val contract = classes[type] ?: return true
        if (runCatching { contract.content.invoke(owner) === icon && contract.container.invoke(owner) === owner }
            .getOrDefault(false).not()) return true
        if (!liquidMode && nativeGlass.sync(owner, config, active, tag, module)) return true
        if (liquidMode && !allowLiquid()) { nativeGlass.release(owner); return true }
        if (!active) return true
        val layer = Layer(owner, contract, tag).apply { this.liquidMode = liquidMode }
        // MIUIX rounds the end button into a capsule. Keep the original outline if available.
        val nativeRadius = owner.background?.let {
            runCatching { (it.javaClass.getMethod("getCornerRadius").invoke(it) as Number).toFloat() }.getOrNull()
        }
        layer.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = nativeRadius?.takeIf { it > 0f } ?: (minOf(owner.width, owner.height) * .5f)
        }
        leases[owner] = WeakReference(layer)
        owner.addView(layer, 0, LinearLayout.LayoutParams(0, 0))
        layer.layout(0, 0, owner.width, owner.height)
        layer.sync()
        apply(layer)
        if (liquidMode) {
            if (layer.background is android.graphics.drawable.InsetDrawable)
                nativeGlass.sync(owner, config, active, tag, module, liquidReady = true)
            else release(owner, layer)
        }
        return true
    }

    fun isOwnedLayer(view: View): Boolean = view is Layer

    private fun isIcon(view: View): Boolean = view is ImageView && view.id != View.NO_ID &&
        runCatching { view.resources.getResourceEntryName(view.id) == "action_menu_item_child_icon" }.getOrDefault(false)

    private fun resolve(type: Class<*>, module: XposedModule): Contract? = runCatching {
        val hierarchy = generateSequence<Class<*>>(type) { it.superclass }.takeWhile {
            it != LinearLayout::class.java && !it.name.startsWith("android.")
        }.toList()
        val api = Contract(type.getMethod("getContentView"), type.getMethod("getContainerView"), type.getMethod("isFloating"))
        if (api.floating.returnType != Boolean::class.javaPrimitiveType ||
            !View::class.java.isAssignableFrom(api.content.returnType) ||
            !View::class.java.isAssignableFrom(api.container.returnType)) return null
        val setter = MenuMotionPolicy.floatingSetter(hierarchy.flatMap { it.declaredMethods.toList() }) ?: return null
        val clear = type.getMethod("clearAppearance")
        val restore = type.getMethod("restoreAppearance")
        if (listOf(clear, restore).any { it.declaringClass !in hierarchy || it.returnType != Void.TYPE }) return null
        for (method in listOf(setter, clear, restore)) if (method !in observed) {
            MaterialHookDomains.top.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? LinearLayout)?.let { leases[it]?.get()?.sync() }
                    result
                }
            observed += method
        }
        api
    }.getOrNull()

    private fun release(owner: LinearLayout, layer: Layer) {
        leases.remove(owner)
        layer.stop()
        layer.releaseFill()
        releaseMaterial(layer)
        if (layer.parent === owner) owner.removeView(layer)
    }

    fun clear() {
        leases.mapNotNull { (owner, ref) -> ref.get()?.let { owner to it } }.forEach { (v, layer) -> release(v, layer) }
        leases.clear(); nativeGlass.clear(); classes.clear(); observed.clear()
    }
}
