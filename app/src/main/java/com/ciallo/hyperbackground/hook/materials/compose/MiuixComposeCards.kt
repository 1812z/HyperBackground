package com.ciallo.hyperbackground.hook.materials.compose

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.materials.render.*
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.targets.hyperisland.IslandCardBackdrop
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/** Use the target's Compose ABI. Module-side Modifier and Composer are different JVM types. */
internal object MiuixComposeCards {
    private fun selected(p: DynamicMaterialPalette, pkg: String?) =
        p.enabledFor(pkg, ComponentKeys.MIUIX_COMPOSE) &&
            (p.mode == CARD_BACKGROUND_LIQUID || p.mode == CARD_BACKGROUND_SOFT_GLASS)

    fun enabled(p: DynamicMaterialPalette, pkg: String?) =
        selected(p, pkg) || selected(p.forNight(true), pkg)

    private val hosts = WeakHashMap<View, WindowSamplingLease>()
    private val detach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            hosts.remove(v)?.release()
            v.removeOnAttachStateChangeListener(this)
        }
    }

    fun release() {
        ComposeLiquidWindow.release()
        ComposePageInvalidation.release()
        hosts.keys.toList().forEach { detach.onViewDetachedFromWindow(it) }
    }

    internal fun sampling(host: View): Boolean {
        if (hosts.containsKey(host)) return true
        hosts[host] = WindowSamplingLease.acquire(host) ?: return false
        host.addOnAttachStateChangeListener(detach)
        return true
    }

    fun install(loader: ClassLoader, domain: MaterialHookDomain, pkg: String?) {
        val owner = runCatching { loader.loadClass("top.yukonga.miuix.kmp.basic.CardKt") }.getOrNull()
            ?: return installShrunk(loader, domain, pkg)
        val api = runCatching { ComposeApi(loader, owner) }.getOrElse {
            HookRuntime.log("[HyperBackground] MIUIX Compose ABI unavailable: ${it.javaClass.simpleName}")
            installShrunk(loader, domain, pkg)
            return
        }
        val token = domain.generation
        val wallpaperReader = IslandCardBackdrop.wallpaperReader(pkg, loader)
        // Hook the content lambda, not the restartable composable. The restart scope
        // must retain the original Modifier and CardColors, never our draw modifier.
        domain.hook(HookRuntime.module(), api.cardBody).intercept { chain ->
            val replacement = runCatching {
                val view = api.view(chain.getArg(4)!!) ?: return@runCatching null
                val palette = DynamicCardBackgroundHook.palette.forContext(view.context)
                if (!selected(palette, pkg) || !view.isHardwareAccelerated) return@runCatching null
                val colors = chain.getArg(1) ?: return@runCatching null
                val original = api.argb(colors)
                val radius = (chain.getArg(2) as Float) * view.resources.displayMetrics.density
                if (!radius.isFinite() || radius <= 0f) return@runCatching null
                val wallpaper = if (palette.mode == CARD_BACKGROUND_LIQUID && wallpaperReader != null) {
                    val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                    runCatching { wallpaperReader(chain.getArg(4)!!, night) }.getOrNull()
                } else null
                val surface = Surface(view, palette, radius, original, domain, token, wallpaper)
                if (!surface.supported()) return@runCatching null
                val modifier = api.decorate(chain.getArg(0)!!, surface)
                chain.args.toTypedArray().also {
                    it[0] = modifier
                    it[1] = api.transparent(colors)
                }
            }.getOrNull()
            if (replacement == null) chain.proceed() else chain.proceed(replacement)
        }
        IslandCardBackdrop.install(pkg, loader, domain, api::view) { view ->
            val p = DynamicCardBackgroundHook.palette.forContext(view.context)
            selected(p, pkg) && view.isHardwareAccelerated &&
                (p.mode == CARD_BACKGROUND_LIQUID || (BionicsGlassMaterial.isBionicsActive(view.context) &&
                    BionicsGlassMaterial.glassApi != null && sampling(view)))
        }
    }

    private fun installShrunk(loader: ClassLoader, domain: MaterialHookDomain, pkg: String?) {
        IslandCardBackdrop.installR8(pkg, loader, domain)
        MiuixCardPaint.install(loader, domain, pkg)
    }

    private class Surface(
        val host: View, val palette: DynamicMaterialPalette, val radius: Float,
        val original: Int, val domain: MaterialHookDomain, val token: Long,
        val wallpaper: Pair<android.graphics.Bitmap, Float>?,
    ) {
        private val dark = !palette.darkFollowsLight &&
            host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        private val config = if (dark) palette.darkGlass else palette.lightGlass
        private val frost = if (dark) palette.darkFrost else palette.lightFrost
        private val rect = RectF()
        private val path = Path()
        private var node: GlassNode? = null
        private var lens: LiquidCardDrawable? = null
        private val live by lazy(LazyThreadSafetyMode.NONE) {
            ComposeLiquidLayer(host, wallpaper?.first,
                enabled = { !failed && domain.isCurrent(token) &&
                    selected(DynamicCardBackgroundHook.palette.forContext(host.context), host.context.packageName) },
                paint = { target, x, y, w, h -> paintMaterial(target, w.toFloat(), h.toFloat(), x, y) },
                originalColor = original, sourceReplaced = { lens = null })
        }
        private var failed = false
        val liquid = palette.mode == CARD_BACKGROUND_LIQUID

        fun supported() = liquid || (BionicsGlassMaterial.isBionicsActive(host.context) &&
            BionicsGlassMaterial.glassApi != null && sampling(host))

        fun position(coordinates: Any, offset: (Any) -> Long) = live.placed(coordinates, offset)

        fun draw(canvas: Canvas, size: Long) {
            val w = Float.fromBits((size shr 32).toInt())
            val h = Float.fromBits(size.toInt())
            if (!w.isFinite() || !h.isFinite() || w <= 0 || h <= 0) return
            if (liquid && canvas.isHardwareAccelerated && !failed && domain.isCurrent(token)) {
                try { live.draw(canvas, w.toInt(), h.toInt()) }
                catch (_: RuntimeException) { failed = true; canvas.drawColor(original) }
            } else paintMaterial(canvas, w, h, 0, 0)
        }

        private fun paintMaterial(canvas: Canvas, w: Float, h: Float, x: Int, y: Int) {
            val r = minOf(radius, w / 2, h / 2)
            rect.set(0f, 0f, w, h)
            path.rewind()
            path.addRoundRect(rect, r, r, Path.Direction.CW)
            val checkpoint = canvas.save()
            try {
                canvas.clipPath(path)
                if (failed || !domain.isCurrent(token) || !canvas.isHardwareAccelerated ||
                    !selected(DynamicCardBackgroundHook.palette.forContext(host.context), host.context.packageName)) {
                    canvas.drawColor(original)
                    return
                }
                if (liquid) {
                    val params = if (dark) palette.darkLiquidGlass else palette.lightLiquidGlass
                    val drawable = lens ?: LiquidCardDrawable(host, params, r, domain, observeHost = false,
                        composeWallpaper = wallpaper?.first, wallpaperBrightness = wallpaper?.second ?: 1f)
                        .also { lens = it }
                    if (wallpaper == null && params.baseColorArgb ushr 24 == 0 &&
                        com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops.source(host) == null) {
                        canvas.drawColor(frost)
                    }
                    canvas.translate(-x.toFloat(), -y.toFloat())
                    drawable.updateCornerRadius(r)
                    drawable.setBounds(x, y, x + w.toInt(), y + h.toInt())
                    drawable.draw(canvas)
                } else {
                    val glass = node ?: GlassNode(host.context, checkNotNull(BionicsGlassMaterial.glassApi))
                        .also { node = it }
                    glass.draw(canvas, rect, path, config, host.resources.displayMetrics.density,
                        BionicsGlassMaterial.materialTintColor(frost, config), r, true, true)
                }
            } catch (_: Throwable) {
                failed = true
                canvas.drawColor(original)
            } finally {
                canvas.restoreToCount(checkpoint)
            }
        }
    }

    private class ComposeApi(private val loader: ClassLoader, owner: Class<*>) {
        private fun type(name: String) = loader.loadClass(name)
        private val modifier = type("androidx.compose.ui.Modifier")
        private val colors = type("top.yukonga.miuix.kmp.basic.CardColors")
        private val composer = type("androidx.compose.runtime.Composer")
        private val function = type("kotlin.jvm.functions.Function1")
        private val unit = type("kotlin.Unit").getField("INSTANCE").get(null)
        private val localView = type("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt")
            .getMethod("getLocalView").invoke(null)
        private val consume = composer.getMethod("consume", type("androidx.compose.runtime.CompositionLocal"))
        fun view(c: Any): View? = consume.invoke(c, localView) as? View
        val cardBody = owner.declaredMethods.single {
            it.name.startsWith("BasicCard_") && it.name.contains("\$lambda") &&
                java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                it.parameterTypes.contentEquals(arrayOf(modifier, colors, Float::class.javaPrimitiveType,
                    type("kotlin.jvm.functions.Function2"), composer, Int::class.javaPrimitiveType))
        }
        private val fill = colors.methods.single { it.name.startsWith("getColor-") && it.parameterCount == 0 }
        private val text = colors.methods.single { it.name.startsWith("getContentColor-") && it.parameterCount == 0 }
        private val copy = colors.methods.single { it.name.startsWith("copy-") && it.parameterCount == 2 }
        private val androidColor = type("androidx.compose.ui.graphics.ColorKt").methods.single {
            it.name.startsWith("toArgb-") && it.parameterCount == 1
        }
        fun argb(value: Any) = androidColor.invoke(null, fill.invoke(value)) as Int
        fun transparent(value: Any): Any = copy.invoke(value, 0L, text.invoke(value))

        private val behind = type("androidx.compose.ui.draw.DrawModifierKt").getMethod("drawBehind", modifier, function)
        private val positioned = type("androidx.compose.ui.layout.OnGloballyPositionedModifierKt")
            .getMethod("onGloballyPositioned", modifier, function)
        private val offset = type("androidx.compose.ui.layout.LayoutCoordinatesKt")
            .getMethod("positionInWindow", type("androidx.compose.ui.layout.LayoutCoordinates"))
        private val scope = type("androidx.compose.ui.graphics.drawscope.DrawScope")
        private val size = scope.methods.single { it.name.startsWith("getSize-") && it.parameterCount == 0 }
        private val context = scope.getMethod("getDrawContext")
        private val canvas = context.returnType.getMethod("getCanvas")
        private val native = type("androidx.compose.ui.graphics.AndroidCanvas_androidKt")
            .getMethod("getNativeCanvas", canvas.returnType)

        private fun callback(block: (Any) -> Unit): Any = Proxy.newProxyInstance(loader, arrayOf(function)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> { block(args!![0]); unit }
                "equals" -> proxy === args!![0]
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "MIUIX card draw"
                else -> null
            }
        }

        fun decorate(base: Any, surface: Surface): Any {
            val start = if (!surface.liquid) base else positioned.invoke(null, base, callback {
                surface.position(it) { coordinates -> offset.invoke(null, coordinates) as Long }
            })
            return behind.invoke(null, start, callback {
                val target = native.invoke(null, canvas.invoke(context.invoke(it))) as Canvas
                surface.draw(target, size.invoke(it) as Long)
            })
        }
    }
}
