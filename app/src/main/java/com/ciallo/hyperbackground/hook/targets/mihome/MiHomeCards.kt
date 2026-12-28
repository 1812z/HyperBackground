package com.ciallo.hyperbackground.hook.targets.mihome

import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import android.app.Activity
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.webkit.WebView
import android.widget.ImageView
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import com.ciallo.hyperbackground.hook.materials.render.GlassNode
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * The verified native DeviceMainPage uses HyperCardView with a private round-rect
 * Drawable (one fill paint plus a separate stroke). Never replace its background,
 * change CardView's material/state, or route plugin/React views into this adapter.
 */
internal object MiHomeCards {
    private const val PAGE = "com.xiaomi.smarthome.newui.DeviceMainPage"
    private const val CARD = "miuix.cardview.HyperCardView"
    private val domain = MaterialHookDomain()
    private val nativeGlass = MiHomeNativeGlass()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private lateinit var api: CardApi
    private var installed = false
    private var palette = DynamicMaterialPalette()
    private var owner: Activity? = null
    private var image: ImageView? = null
    private var root: View? = null
    private var decor: View? = null
    private var visible = false
    private var loggedDraw = false
    private val styled = WeakHashMap<View, GlassNode>()
    private val observed = WeakHashMap<View, Unit>()
    private val detachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) { release(view) }
    }
    private val outline = Outline()
    private val bounds = Rect()
    private val rect = RectF()
    private val path = Path()

    private class CardApi(
        val page: Class<*>, val card: Class<*>, val pageGetter: Method, val viewGetter: Method,
        val draw: Method, val background: Method, var paint: Field?,
        val color: Method, val applied: Method, val enabled: Method,
    )

    private val refreshConfig = Runnable {
        palette = runCatching { DynamicMaterialPalette.read(HookRuntime.preferences()) }.getOrDefault(palette)
        nativeGlass.invalidateAttempts()
        reconcileHook()
        invalidateKnown()
    }
    private val preferencesListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        main.removeCallbacks(refreshConfig)
        main.post(refreshConfig)
    }
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        reconcilePage()
        true
    }
    private val layout = ViewTreeObserver.OnGlobalLayoutListener {
        if (root?.isAttachedToWindow != true) resolvePage()
    }

    fun install(home: Class<*>, loader: ClassLoader) {
        // Fail closed if a newer build changes the card drawing contract. Resolve the
        // obfuscated drawable by return type, not its current _m_j.* class name.
        api = runCatching {
            val page = Class.forName(PAGE, false, loader)
            val card = Class.forName(CARD, false, loader)
            check(ViewGroup::class.java.isAssignableFrom(card))
            val pageGetter = home.getMethod("getClientAllPage")
            check(pageGetter.returnType.isAssignableFrom(page))
            val viewGetter = page.getMethod("getView")
            check(View::class.java.isAssignableFrom(viewGetter.returnType))
            val backgroundGetter = card.getDeclaredMethod("getHyperBackground")
            val background = backgroundGetter.returnType
            check(Drawable::class.java.isAssignableFrom(background))
            val backgroundDraw = background.getDeclaredMethod("draw", Canvas::class.java)
            check(backgroundDraw.returnType == Void.TYPE && Modifier.isFinal(backgroundDraw.modifiers))
            val draw = card.getDeclaredMethod("draw", Canvas::class.java)
            check(draw.returnType == Void.TYPE)
            backgroundGetter.isAccessible = true
            val color = card.getMethod("getCardBackgroundColor")
            val applied = card.getMethod("isApplyBlur")
            val enabled = card.getMethod("isEnableBlur")
            check(color.returnType == ColorStateList::class.java &&
                applied.returnType == Boolean::class.javaPrimitiveType &&
                enabled.returnType == Boolean::class.javaPrimitiveType)
            CardApi(page, card, pageGetter, viewGetter, draw, backgroundGetter, null, color, applied, enabled)
        }.onFailure { HookRuntime.log("Mi Home card renderer contract unavailable", it) }.getOrNull() ?: return
        installed = true
        val background = api.background.returnType
        VerifiedMethodCache.resolveNames("mi-home-fill-v1", { true }, { names ->
            val paints = background.declaredFields.filter {
                it.type == Paint::class.java && !Modifier.isStatic(it.modifiers)
            }
            paints.singleOrNull { Modifier.isFinal(it.modifiers) }?.takeIf {
                paints.size == 2 && names == listOf(background.name, it.name)
            }
        }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val draw = bridge.getClassData(background)?.methods?.singleOrNull {
                    it.name == "draw" && it.paramTypeNames == listOf(Canvas::class.java.name)
                } ?: return@use null
                val fill = draw.usingFields.map { it.field }.distinctBy { it.descriptor }
                    .filter { it.className == background.name && it.typeName == Paint::class.java.name }
                    .map { it.getFieldInstance(loader) }
                    .singleOrNull { Modifier.isFinal(it.modifiers) && !Modifier.isStatic(it.modifiers) }
                    ?: return@use null
                listOf(background.name, fill.name)
            }
        }) {
            it.isAccessible = true
            api.paint = it
            invalidateKnown()
        }
        palette = runCatching { DynamicMaterialPalette.read(HookRuntime.preferences()) }.getOrDefault(palette)
        HookRuntime.preferences().registerOnSharedPreferenceChangeListener(preferencesListener)
        nativeGlass.resolve(api.card, loader) {
            nativeGlass.install(domain, ::nativeSelection)
            invalidateKnown()
        }
    }

    fun bind(activity: Activity, backdrop: ImageView) {
        if (!installed || !MiHomePolicy.isHome(activity.javaClass.name)) return
        if (owner === activity && image === backdrop) return
        unbind()
        val view = activity.window.peekDecorView() ?: return
        owner = activity
        image = backdrop
        decor = view
        view.viewTreeObserver.addOnPreDrawListener(preDraw)
        view.viewTreeObserver.addOnGlobalLayoutListener(layout)
        resolvePage()
        reconcilePage()
    }

    fun unbind() {
        decor?.viewTreeObserver?.takeIf { it.isAlive }?.let {
            it.removeOnPreDrawListener(preDraw)
            it.removeOnGlobalLayoutListener(layout)
        }
        visible = false
        releaseSurfaces()
        domain.disable {}
        observed.clear()
        owner = null
        image = null
        root = null
        decor = null
    }

    private fun resolvePage() {
        val activity = owner ?: return
        val previous = root
        root = runCatching {
            val page = api.pageGetter.invoke(activity)
            if (page?.javaClass !== api.page) null else api.viewGetter.invoke(page) as? View
        }.getOrNull()
        if (root !== previous) {
            releaseSurfaces()
            visible = false
        }
    }

    private fun reconcilePage() {
        val activity = owner ?: return
        val next = !activity.isFinishing && !activity.isDestroyed &&
            (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) == 0 &&
            image?.isShown == true && root?.isShown == true && root?.isAttachedToWindow == true
        if (next == visible) return
        visible = next
        reconcileHook()
        if (next) invalidateKnown() else releaseSurfaces()
    }

    private fun enabled(view: View): Boolean = palette.forContext(view.context).let {
        it.enabledFor(MiHomePolicy.PACKAGE, ComponentKeys.STANDALONE_CARD) &&
            it.mode == CARD_BACKGROUND_SOFT_GLASS
    }

    private fun reconcileHook() {
        val page = root
        if (!visible || page == null || !enabled(page)) {
            releaseSurfaces()
            domain.disable {}
            return
        }
        if (domain.isActive) {
            nativeGlass.install(domain, ::nativeSelection)
            return
        }
        runCatching {
            domain.enable {
                nativeGlass.install(domain, ::nativeSelection)
                domain.hook(HookRuntime.module(), api.draw).intercept { chain ->
                    val card = chain.thisObject as? View
                    val canvas = chain.args.firstOrNull() as? Canvas
                    if (canvas == null || card == null || !visible ||
                        !isOwnedCard(card) || !enabled(card)) return@intercept chain.proceed()
                    val drawable = runCatching { api.background.invoke(card) as? Drawable }.getOrNull()
                    if (drawable == null || card.background !== drawable) return@intercept chain.proceed()
                    val paint = runCatching { api.paint?.get(drawable) as? Paint }.getOrNull()
                    val nativeColor = runCatching {
                        (api.color.invoke(card) as? ColorStateList)?.let {
                            it.getColorForState(card.drawableState, it.defaultColor)
                        }
                    }.getOrNull()
                    val nativeBlur = runCatching {
                        api.enabled.invoke(card) == true && api.applied.invoke(card) == true
                    }.getOrDefault(false)
                    if (nativeBlur) {
                        releaseOverlay(card)
                        nativeGlass.ensure(card)
                        return@intercept chain.proceed()
                    }
                    nativeGlass.release(card)
                    if (paint == null || nativeColor == null ||
                        !MiHomePolicy.acceptNeutralFill(paint.color, nativeColor, nativeBlur) ||
                        paint.colorFilter != null || paint.shader != null || !canvas.isHardwareAccelerated) {
                        release(card)
                        return@intercept chain.proceed()
                    }
                    val originalAlpha = paint.alpha
                    if (!drawGlass(card, drawable, canvas)) {
                        release(card)
                        return@intercept chain.proceed()
                    }
                    if (!loggedDraw) {
                        loggedDraw = true
                        HookRuntime.log("Mi Home homepage card glass drawn; nativeBlur=" + nativeBlur)
                    }
                    // Suppress only this native fill for this draw. Native stroke,
                    // foreground, accessibility and interaction remain unchanged.
                    paint.alpha = 0
                    try { chain.proceed() } finally { paint.alpha = originalAlpha }
                }
            }
        }.onFailure {
            domain.disable {}
            HookRuntime.log("Mi Home native card adapter unavailable", it)
        }
    }

    private fun isOwnedCard(card: View): Boolean {
        if (card.javaClass !== api.card || !card.isShown ||
            card.rootView !== decor || !card.isAttachedToWindow) return false
        val page = root ?: return false
        var ancestor = card.parent
        while (ancestor is View) {
            if (ancestor === page) return true
            // Never traverse a foreign web or React hierarchy.
            if (ancestor is WebView || ancestor.javaClass.name.startsWith("com.facebook.react.")) return false
            ancestor = ancestor.parent
        }
        return false
    }

    private fun nativeSelection(card: View): MiHomeNativeGlass.Selection? = runCatching {
        if (!visible || !isOwnedCard(card) || !enabled(card) ||
            api.enabled.invoke(card) != true || api.applied.invoke(card) != true) return null
        val drawable = api.background.invoke(card) as? Drawable ?: return null
        if (card.background !== drawable) return null
        val paint = api.paint?.get(drawable) as? Paint ?: return null
        // Only the OEM native blur callback's hidden fill, never arbitrary transparent views.
        if (paint.alpha > 5 || paint.shader != null || paint.colorFilter != null) return null
        val color = api.color.invoke(card) as? ColorStateList ?: return null
        if (!MiHomePolicy.isNeutralFill(color.getColorForState(card.drawableState, color.defaultColor))) return null
        val colors = palette.forContext(card.context)
        val dark = !colors.darkFollowsLight &&
            card.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        MiHomeNativeGlass.Selection(if (dark) colors.darkFrost else colors.lightFrost,
            if (dark) colors.darkGlass else colors.lightGlass)
    }.getOrNull()

    private fun drawGlass(card: View, drawable: Drawable, canvas: Canvas): Boolean = runCatching {
        val glassApi = BionicsGlassMaterial.glassApi ?: return false
        if (!DynamicSoftGlassDrawable.isBionicsActive(card.context)) return false
        outline.setEmpty()
        drawable.getOutline(outline)
        if (!outline.getRect(bounds) || bounds.isEmpty || outline.radius < 0f) return false
        rect.set(bounds)
        val radius = outline.radius.coerceAtMost(minOf(rect.width(), rect.height()) * .5f)
        path.rewind()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val colors = palette.forContext(card.context)
        val dark = !colors.darkFollowsLight &&
            card.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
        val config = if (dark) colors.darkGlass else colors.lightGlass
        val tint = DynamicSoftGlassDrawable.materialTintColor(if (dark) colors.darkFrost else colors.lightFrost, config)
        val node = styled.getOrPut(card) {
            card.addOnAttachStateChangeListener(detachListener)
            GlassNode(card.context, glassApi)
        }
        node.draw(canvas, rect, path, config, card.resources.displayMetrics.density, tint, radius, true, true)
        observed[card] = Unit
        HyperLightSource.watch(card, config.syncHyperLight) { it.invalidate() }
        true
    }.getOrDefault(false)

    private fun release(card: View) {
        nativeGlass.release(card)
        releaseOverlay(card)
    }

    private fun releaseOverlay(card: View) {
        styled.remove(card)?.let {
            card.removeOnAttachStateChangeListener(detachListener)
            it.clear()
            HyperLightSource.watch(card, false)
        }
    }

    private fun releaseSurfaces() {
        nativeGlass.releaseAll()
        styled.keys.toList().forEach { card -> release(card); card.invalidate() }
    }

    /** Only on page/config changes, find verified native cards in this one fragment;
     * never scan every frame or process the rest of the application's view tree. */
    private fun invalidateKnown() {
        observed.keys.toList().forEach(View::invalidate)
        val page = root ?: return
        if (!visible) return
        val queue = ArrayDeque<View>()
        queue.add(page)
        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            if (v.javaClass === api.card) {
                v.invalidate()
                continue
            }
            if (v is WebView || v.javaClass.name.startsWith("com.facebook.react.")) continue
            if (v is ViewGroup) for (i in 0 until v.childCount) v.getChildAt(i)?.let(queue::addLast)
        }
    }
}
