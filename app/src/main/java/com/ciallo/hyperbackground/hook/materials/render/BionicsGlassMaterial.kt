package com.ciallo.hyperbackground.hook.materials.render

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal class BionicsGlassApi(
    val renderNode: Field,
    val backgroundMode: Method,
    val viewMode: Method,
    val clearBlend: Method,
    val glassRadius: Method,
    val materialType: Method,
    val setGlass: Method,
    val enhanceFlag: Method,
)


internal object BionicsGlassMaterial {
    /**
     * Full gate the system itself uses before rendering Bionics glass
     * (HyperMaterialUtils.isGlassReady): the hardware property, the background-blur
     * toggle, and the user's material_style choice. Method presence alone is not
     * enough — with the system switch off the setters succeed but render nothing.
     */
    fun isBionicsActive(context: Context): Boolean {
        if (glassApi == null) return false
        val now = SystemClock.elapsedRealtime()
        if (activeCheckedAt != 0L && now - activeCheckedAt < ACTIVE_CHECK_TTL_MS) {
            return bionicsActive
        }
        val resolver = context.contentResolver
        bionicsActive = runCatching {
            bionicMaterialSupported() &&
                Settings.Secure.getInt(resolver, "background_blur_enable", 0) == 1 &&
                Settings.Secure.getInt(resolver, "material_style", -1) == 1
        }.getOrDefault(false)
        activeCheckedAt = now
        return bionicsActive
    }

    /**
     * Apply the same Bionics material parameters directly to a real, attached widget.
     * The caller paints [materialTintColor] into the widget's native rounded background,
     * matching the display-list tint used by [GlassNode] instead of using shader tint
     * channels 11-14, which compose color and alpha differently.
     */
    fun applyToView(view: View, config: SoftGlassParams, density: Float): Boolean =
        applyMaterial(view, config, density)

    /**
     * Same material, but the palette color travels in the shader tint channels (11-14) and the
     * widget's own fill is muted instead of repainted.
     *
     * Use this for hosts whose background belongs to the system's own material implementation:
     * MIUIX's `SearchViewMaterialImpl` keys its `BackgroundAlphaTarget` on exactly these child
     * backgrounds, animating them to alpha 0 while its glass is on and back to 1 when it is off.
     * Painting a palette color into such a drawable is therefore either swallowed by the zero
     * alpha or left behind as a flat film that replaces the native look - the search
     * box lost its soft glass that way (initial state flat, opened input state still fine).
     * Channel semantics: docs/soft-glass-api.md §5 (11-14 = tint/inner layer).
     *
     * This deliberately does NOT go through [applyMaterial]. That shared path carries beta9's
     * extra constraints - `isAttachedToWindow`/`isHardwareAccelerated` as a hard gate, and
     * [requireAccepted] throwing on any setter that answers `false` before [clearFromView]
     * tears the whole material down again. MIUI's `setMi*` family is not consistent about that
     * return value, and search fragments can inflate their stub before the window is
     * attached, so both constraints turn a healthy apply into a silent no-op or an immediate
     * rollback. beta8 had neither and rendered correctly; the call order below is that version.
     */
    fun applyToView(
        view: View, color: Int, config: SoftGlassParams, density: Float,
        clearBackground: Boolean = true,
    ): Boolean {
        cancelPending(view)
        val api = glassApi ?: return false
        if (!isBionicsActive(view.context)) return false
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated) {
            // beta9 added this gate; beta8 had none. Keep the safety check but never let it
            // swallow the apply - queue it for the moment the host actually becomes drawable.
            val pending = PendingApply()
            pendingApplies.replace(view, pending)
            applyWhenReady(view, color, config, density, clearBackground, READY_RETRIES, pending)
            return false
        }
        return runCatching {
            val external = HyperLightSource.current(config)
            val radius = glassRadii(config, density, external)
            api.backgroundMode.invoke(view, 1)
            api.viewMode.invoke(view, 1)
            api.clearBlend.invoke(view)
            api.materialType.invoke(view, 1)
            HyperLightSource.submit(view, external != null) {
                api.glassRadius.invoke(view, radius.small, radius.large)
                api.setGlass.invoke(view, tintedParams(baseParams(), config, color, external))
            }
            api.enhanceFlag.invoke(view, 8192, 12288)

            // Keep the drawable as the View outline source, but let the shader own the fill.
            setFollowedFill(view, false)
            if (clearBackground) clearBackgroundFill(view)
            HyperLightSource.watch(view, config.syncHyperLight) { changed ->
                applyToView(changed, color, config, density, clearBackground)
            }
            view.invalidate()
            true
        }.getOrDefault(false)
    }

    private class PendingApply(var listener: View.OnAttachStateChangeListener? = null)
    private val pendingApplies = PendingGlassApplies<View, PendingApply>()
    private fun cancelPending(view: View) {
        pendingApplies.remove(view)?.listener?.let(view::removeOnAttachStateChangeListener)
    }

    private data class MutedFill(
        val drawable: java.lang.ref.WeakReference<android.graphics.drawable.Drawable>,
        val color: android.content.res.ColorStateList,
    )
    private val mutedFills = java.util.WeakHashMap<View, List<MutedFill>>()

    /** External material owns the tint; preserve outlines and ripple by muting only local fill colors. */
    private fun setFollowedFill(view: View, followed: Boolean) {
        mutedFills.remove(view)?.forEach { entry ->
            (entry.drawable.get() as? android.graphics.drawable.GradientDrawable)?.setColor(entry.color)
        }
        if (!followed) return
        val fills = mutableListOf<MutedFill>()
        fun visit(drawable: android.graphics.drawable.Drawable?) {
            when (drawable) {
                is android.graphics.drawable.GradientDrawable -> {
                    val color = drawable.color ?: return
                    fills.add(MutedFill(java.lang.ref.WeakReference(drawable), color))
                    drawable.setColor(Color.TRANSPARENT)
                }
                is android.graphics.drawable.LayerDrawable -> {
                    for (i in 0 until drawable.numberOfLayers) {
                        if (drawable.getId(i) != android.R.id.mask) visit(drawable.getDrawable(i))
                    }
                }
            }
        }
        visit(view.background)
        if (fills.isNotEmpty()) mutedFills[view] = fills
    }

    /**
     * Deferred variant of [applyToView] for hosts that are still being inflated. Waits for the
     * window attach and hardware acceleration separately, then hands over to [applyToView],
     * which will take the real path because both preconditions now hold - no recursion.
     */
    private fun applyWhenReady(
        view: View,
        color: Int,
        config: SoftGlassParams,
        density: Float,
        clearBackground: Boolean,
        attemptsLeft: Int,
        pending: PendingApply,
    ) {
        if (!pendingApplies.isCurrent(view, pending)) return
        if (attemptsLeft <= 0) { cancelPending(view); return }
        runCatching {
            if (!view.isAttachedToWindow) {
                val listener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        pending.listener = null
                        if (pendingApplies.isCurrent(v, pending)) v.post { applyWhenReady(v, color, config, density, clearBackground, attemptsLeft - 1, pending) }
                    }

                    override fun onViewDetachedFromWindow(v: View) = Unit
                }
                pending.listener = listener
                view.addOnAttachStateChangeListener(listener)
            } else if (!view.isHardwareAccelerated) {
                view.post { applyWhenReady(view, color, config, density, clearBackground, attemptsLeft - 1, pending) }
            } else {
                applyToView(view, color, config, density, clearBackground)
            }
        }
    }

    private fun applyMaterial(
        view: View,
        config: SoftGlassParams,
        density: Float,
    ): Boolean {
        cancelPending(view)
        val api = glassApi ?: return false
        if (!view.isAttachedToWindow || !view.isHardwareAccelerated || !isBionicsActive(view.context)) return false
        return runCatching {
            val external = HyperLightSource.current(config)
            val radius = glassRadii(config, density, external)
            requireAccepted(api.backgroundMode, view, 1)
            requireAccepted(api.viewMode, view, 1)
            requireAccepted(api.clearBlend, view)
            requireAccepted(api.materialType, view, 1)
            HyperLightSource.submit(view, external != null) {
                requireAccepted(api.glassRadius, view, radius.small, radius.large)
                requireAccepted(api.setGlass, view, followedShader(baseParams(), config, external))
            }
            requireAccepted(api.enhanceFlag, view, 8192, 12288)
            setFollowedFill(view, external != null)
            HyperLightSource.watch(view, config.syncHyperLight) { changed ->
                applyMaterial(changed, config, density)
            }
            view.invalidate()
            true
        }.onFailure {
            // A setter can fail after earlier calls succeeded. Always undo the partial state
            // before the caller swaps in its transparent fallback.
            clearFromView(view)
        }.getOrDefault(false)
    }

    /**
     * Keep the drawable as the View outline source, but let the shader own the fill. Only the
     * shader-tinted overload uses this: carriers of the card path deliberately paint their own
     * fill (display list or native rounded background) and must keep it.
     */
    private fun clearBackgroundFill(view: View) {
        val background = view.background?.mutate() ?: return
        background.setTint(Color.TRANSPARENT)
        if (background !== view.background) view.background = background
    }

    /** Clear only the native material state; the caller owns/restores the background. */
    fun clearFromView(view: View) {
        cancelPending(view)
        setFollowedFill(view, false)
        HyperLightSource.watch(view, false)
        val api = glassApi ?: return
        runCatching { api.materialType.invoke(view, 0) }
        runCatching { api.glassRadius.invoke(view, 0, 0) }
        runCatching { api.enhanceFlag.invoke(view, 0, 12288) }
        runCatching { api.clearBlend.invoke(view) }
        runCatching { api.viewMode.invoke(view, 0) }
        runCatching { api.backgroundMode.invoke(view, 0) }
        view.invalidate()
    }

    private fun requireAccepted(method: Method, target: View, vararg args: Any) {
        check(method.invoke(target, *args) != false) { "${method.name} rejected the material" }
    }

    private fun bionicMaterialSupported(): Boolean = runCatching {
        val get = Class.forName("android.os.SystemProperties")
            .getMethod("get", String::class.java, String::class.java)
        get.invoke(null, "persist.sys.bionic_material_supported", "false") == "true"
    }.getOrDefault(false)

    private const val ACTIVE_CHECK_TTL_MS = 3000L

    /**
     * Frames/attaches [applyWhenReady] may spend waiting for a host to become drawable before
     * giving up. 8 covers "inflated but not attached yet" plus a few dropped frames.
     */
    private const val READY_RETRIES = 8
    @Volatile private var bionicsActive = false
    @Volatile private var activeCheckedAt = 0L

    internal val glassApi: BionicsGlassApi? by lazy {
        val intType = Int::class.javaPrimitiveType!!
        runCatching {
            BionicsGlassApi(
                View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true },
                View::class.java.getMethod("setMiBackgroundBlurMode", intType),
                View::class.java.getMethod("setMiViewBlurMode", intType),
                View::class.java.getMethod("clearMiBackgroundBlendColor"),
                View::class.java.getMethod("setMiGlassBlurRadius", intType, intType),
                View::class.java.getMethod("setMiViewMaterialType", intType),
                View::class.java.getMethod("setMiGlass", FloatArray::class.java),
                View::class.java.getMethod("setMiBackgroundBlurEnhanceFlag", intType, intType),
            )
        }.getOrNull()
    }

    /** HyperIsland's expanded-island token baseline; the host process has no token to clone. */
    internal fun baseParams(): FloatArray = floatArrayOf(
        0f, 2f, .5f, .8f, .15f, 2.4f, .3f, .2f, 0f, 0f, 0f,
        .06f, .06f, .06f, .6f, .15f, .4f, 1.36f, 1f, 72f, 3.8f,
        80f, 1000f, 1.2f, .6f, -.4f, .6f, -.8f, 1.8f, 1.2f, 1f,
        1.1764706f, 3f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
    )

    /**
     * Channels 11-14 carry the palette tint (RGB + alpha, 0..1) for hosts that must keep their
     * native background - the shader owns the fill there instead of a drawable. 15/16 stay
     * cleared so Xiaomi's fixed white inner layer cannot wash the tint out.
     */
    internal fun tintedParams(source: FloatArray, config: SoftGlassParams, color: Int, external: HyperLightSnapshot?): FloatArray =
        followedShader(source, config, external).apply {
            if (external != null) return@apply
            val tint = materialTintColor(color, config)
            this[11] = (tint ushr 16 and 0xFF) / 255f
            this[12] = (tint ushr 8 and 0xFF) / 255f
            this[13] = (tint and 0xFF) / 255f
            this[14] = (tint ushr 24 and 0xFF) / 255f
        }

    fun materialTintColor(color: Int, config: SoftGlassParams): Int {
        val blend = config.blendColorArgb ?: color
        val sourceAlpha = blend ushr 24 and 0xFF
        val alpha = (sourceAlpha / 255f * (1f + config.transparency.toFloat() / 100f))
            .coerceIn(0f, 1f)
        return (blend and 0x00FFFFFF) or ((alpha * 255f).roundToInt() shl 24)
    }
}
