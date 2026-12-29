package com.ciallo.hyperbackground.hook.materials.compose

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.hook.targets.hyperisland.IslandCardBackdrop
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** Uses no app permission/status methods, input handlers, accessibility tree or global Canvas hooks. */
internal object MiuixCardPaint {
    fun install(loader: ClassLoader, domain: MaterialHookDomain, pkg: String?) {
        val generation = domain.generation
        VerifiedMethodCache.resolveNames("miuix-card-paint-v6", { domain.isCurrent(generation) },
            { saved -> if (saved == listOf("native-only")) Resolution(null) else MiuixCardPaintAbi.restore(loader,saved)?.let(::Resolution) },
            { MiuixCardPaintAbi.discover(loader) ?: listOf("native-only") }) { resolution ->
            resolution.abi?.let { bind(it,domain,pkg); ComposeOpaqueBackground.install(it,domain,pkg) }
        }
    }

    private data class Resolution(val abi: MiuixCardPaintAbi.Abi?)

    private class Key(value: Any, queue: ReferenceQueue<Any>? = null): WeakReference<Any>(value,queue) {
        private val hash = System.identityHashCode(value)
        override fun hashCode() = hash
        override fun equals(other: Any?) = this === other || other is Key && get() != null && get() === other.get()
    }
    // Modifier elements implement structural equality: WeakHashMap would alias non-card controls.
    private class IdentityTags {
        private val queue = ReferenceQueue<Any>()
        private val map = HashMap<Key, CardTag>()
        fun put(o: Any, r: CardTag) {
            while (true) map.remove(queue.poll() ?: break)
            map[Key(o,queue)] = r
        }
        operator fun get(o: Any) = map[Key(o)]
    }
    private data class CardTag(val radius: Float, val packed: Long, val wallpaper: Pair<Bitmap,Float>?)
    private class Capture(val packed: Long, var consumed: Boolean = false)
    private class PaintNode(val card: CardTag) {
        val radius get() = card.radius
        val original get() = (card.packed ushr 32).toInt()
        var soft: ComposeSoftWallpaper? = null
        var liquid: ComposeLiquidLayer? = null
        var lens: LiquidCardDrawable? = null
        var lastParams: com.ciallo.hyperbackground.appearance.LiquidGlassParams? = null
        val rect = RectF()
        val path = Path()
    }

    private fun bind(a: MiuixCardPaintAbi.Abi, domain: MaterialHookDomain, pkg: String?) {
        val module = HookRuntime.module()
        val elements = IdentityTags()
        val nodes = WeakHashMap<Any, PaintNode>()
        val capture = ThreadLocal<Capture?>()
        val diagnostics = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        fun mark(stage: String) {
            if (pkg == "com.lidesheng.hyperlyric" && diagnostics.add(stage))
                HookRuntime.log("[HyperBackground] MIUIX card draw stage=$stage")
        }
        val elementTypes = a.pairs.map { it.create.declaringClass }
        val extendedCapture = a.coordinatorParent != null
        val captureFields = a.lambda.declaringClass.declaredFields.filter {
            // Preserve the v5 verified route: both 1-hop and 2-hop R8 may
            // erase captures to Object. Type equality wrongly disabled KSU.
            !Modifier.isStatic(it.modifiers) && it.type.isAssignableFrom(a.color.declaringClass)
        }.onEach { it.isAccessible = true }
        if (captureFields.isEmpty()) {
            HookRuntime.log("[HyperBackground] MIUIX card capture fields unavailable")
            return
        }
        val nativeInvalidation = if (extendedCapture) ComposeCardInvalidator(a,domain) else null
        val modifierType = a.paint.returnType
        val combineFields = WeakHashMap<Class<*>,List<Field>>()
        fun findElement(root: Any?, stop: Any?, depth: Int): Any? {
            if (root == null || root === stop || depth > 12) return null
            if (root.javaClass in elementTypes) return root
            val children = combineFields.getOrPut(root.javaClass) {
                root.javaClass.declaredFields.filter { it.type == modifierType && !Modifier.isStatic(it.modifiers) }
                    .takeIf { it.size == 2 }.orEmpty().onEach { it.isAccessible = true }
            }
            return children.mapNotNull { findElement(it.get(root),stop,depth+1) }.singleOrNull()
        }

        a.body?.takeIf { extendedCapture }?.let { body ->
            domain.hook(module,body).intercept { chain ->
                val previous = capture.get()
                val expected = runCatching { a.color.getLong(chain.getArg(1)) }.getOrNull()
                capture.set(expected?.let(::Capture))
                if (expected != null) mark("card-body")
                try { chain.proceed() } finally {
                    if (previous == null) capture.remove() else capture.set(previous)
                }
            }
        }
        domain.hook(module,a.lambda).intercept { chain ->
            val previous = capture.get()
            // R8 may merge many unrelated lambdas into this class. A genuine Card body captures
            // CardColors and subsequently calls our proved fill factory with the same packed value.
            val expected = runCatching {
                captureFields.asSequence().mapNotNull { it.get(chain.thisObject) }
                    .singleOrNull(a.color.declaringClass::isInstance)?.let(a.color::getLong)
            }.getOrNull()
            capture.set(expected?.let { value ->
                if (extendedCapture) previous?.takeIf { it.packed == value } ?: Capture(value)
                else Capture(value)
            })
            if (expected != null) mark("card-lambda")
            try { chain.proceed() } finally {
                if (previous == null) capture.remove() else capture.set(previous)
            }
        }
        fun installFill(method: java.lang.reflect.Method, delegate: Boolean) {
            domain.hook(module,method).intercept { chain ->
            val packed = chain.getArg(1) as? Long
            val r = chain.getArg(2) as? Float
            val result = chain.proceed()
            val captured = capture.get()
            val sameRadius = !delegate || r != null && (3..5).all { chain.getArg(it) == r }
            if (packed != null && r != null && r.isFinite() && r > 0 && sameRadius &&
                captured?.packed == packed && !captured.consumed &&
                (extendedCapture || packed.toInt() == 0)) {
                if (extendedCapture) captured.consumed = true // One wrapper/delegate pair.
                else capture.remove() // Original v5 direct-route behavior.
                mark(if (delegate) "card-fill-delegate" else "card-fill")
                if (packed.toInt() != 0) mark("fill-non-srgb")
                val wallpaper = if (pkg == "io.github.hyperisland") IslandCardBackdrop.currentR8Wallpaper() else null
                if ((pkg != "io.github.hyperisland" || IslandCardBackdrop.isR8Resolved()) &&
                    !IslandCardBackdrop.isNativeR8Card() &&
                    (isNeutralOpaqueSrgb(packed) || (wallpaper != null && packed == 0L))) {
                    runCatching {
                        val element = findElement(result,chain.getArg(0),0)
                        if (element == null) mark("fill-element-unresolved")
                        else { elements.put(element,CardTag(r,packed,wallpaper)); mark("fill-element-tagged") }
                    }.onFailure { mark("fill-element-error") }
                } else mark("fill-policy-excluded")
            }
            result
            }
        }
        installFill(a.paint,false)
        a.paintDelegate?.takeIf { extendedCapture }?.let { installFill(it,true) }

        a.pairs.forEach { pair ->
            domain.hook(module,pair.create).intercept { chain ->
                val n = chain.proceed()
                if (n != null) elements[chain.thisObject!!]?.let {
                    nodes[n] = PaintNode(it); mark("node-created")
                }
                n
            }
            domain.hook(module,pair.update).intercept { chain ->
                val n = chain.getArg(0)
                val r = elements[chain.thisObject!!]
                if (n != null) {
                    if (r == null) nodes.remove(n)?.liquid?.abandon()
                    else if (nodes[n]?.card != r) {
                        nodes.put(n,PaintNode(r))?.liquid?.abandon()
                        mark("node-updated")
                    }
                }
                chain.proceed()
            }
            domain.hook(module,pair.draw).intercept { chain ->
                val n = chain.thisObject ?: return@intercept chain.proceed()
                val tag = nodes[n] ?: return@intercept chain.proceed()
                val scope = chain.getArg(0) ?: return@intercept chain.proceed()
                mark("tagged-draw")
                val applied = runCatching {
                    val view = a.host.get(a.layout.invoke(null,n)) as? View ?: run {
                        mark("draw-host-unavailable"); return@runCatching false
                    }
                    val p = DynamicCardBackgroundHook.palette.forContext(view.context)
                    if (!p.enabledFor(pkg,ComponentKeys.MIUIX_COMPOSE) || !view.isAttachedToWindow ||
                        !view.isHardwareAccelerated) {
                        mark("draw-policy-or-hardware-excluded")
                        return@runCatching false
                    }
                    val params = a.params.get(a.canvasScope.get(scope))
                    val wrapper = a.canvas.get(params)
                    if (!a.native.declaringClass.isInstance(wrapper)) return@runCatching false
                    val canvas = a.native.get(wrapper) as Canvas
                    if (!canvas.isHardwareAccelerated) return@runCatching false
                    val size = a.size.getLong(params)
                    val w = Float.fromBits((size ushr 32).toInt()); val h = Float.fromBits(size.toInt())
                    if (!w.isFinite() || !h.isFinite() || w < 1 || h < 1) return@runCatching false
                    val density = view.resources.displayMetrics.density
                    val r = minOf(tag.radius * density, w/2, h/2)
                    if (p.mode == CARD_BACKGROUND_LIQUID || p.mode == CARD_BACKGROUND_SOFT_GLASS) {
                        val direct = tag.card.wallpaper?.first?.takeUnless { it.isRecycled }
                        val reader: (Any) -> Long = { node ->
                            val coordinator = a.coordinatorFor(node) ?: error("Detached coordinate")
                            fun point(x: Float, y: Float): Long =
                                a.localToWindow.invoke(coordinator, (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xffffffffL)) as Long
                            fun px(o: Long) = Float.fromBits((o ushr 32).toInt())
                            fun py(o: Long) = Float.fromBits(o.toInt())
                            val start = point(0f,0f); val axisX = point(32f,0f); val axisY = point(0f,32f)
                            check(px(start).isFinite() && py(start).isFinite() &&
                                kotlin.math.abs(px(axisX)-px(start)-32f) < .05f &&
                                kotlin.math.abs(py(axisX)-py(start)) < .05f &&
                                kotlin.math.abs(px(axisY)-px(start)) < .05f &&
                                kotlin.math.abs(py(axisY)-py(start)-32f) < .05f) { "Non-translation layout" }
                            start
                        }
                        reader(n)
                        mark("draw-coordinate-verified")
                        val epoch = domain.generation
                        val layer = tag.liquid ?: ComposeLiquidLayer(view,direct,
                            enabled = {
                                domain.isCurrent(epoch) && DynamicCardBackgroundHook.palette.forContext(view.context).let {
                                    it.enabledFor(pkg,ComponentKeys.MIUIX_COMPOSE) &&
                                        (it.mode == CARD_BACKGROUND_LIQUID || it.mode == CARD_BACKGROUND_SOFT_GLASS)
                                }
                            },
                            paint = { target,x,y,width,height ->
                                val now = DynamicCardBackgroundHook.palette.forContext(view.context)
                                val isDark = !now.darkFollowsLight && view.resources.configuration.uiMode and
                                    Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                                val radius = minOf(tag.radius*density,width/2f,height/2f)
                                if (now.mode == CARD_BACKGROUND_SOFT_GLASS) {
                                    val frame = ComposeLiquidWindow.registeredFrame(view)
                                    if (frame == null) target.drawColor(tag.original)
                                    else {
                                        val soft = tag.soft ?: ComposeSoftWallpaper().also { tag.soft = it }
                                        val cfg = if (isDark) now.darkGlass else now.lightGlass
                                        val frost = if (isDark) now.darkFrost else now.lightFrost
                                        soft.draw(target,frame,x,y,width,height,radius,density,frost,cfg,tag.original)
                                    }
                                    return@ComposeLiquidLayer
                                }
                                val cfg = if (isDark) now.darkLiquidGlass else now.lightLiquidGlass
                                val lens = tag.lens?.takeIf { tag.lastParams == cfg } ?:
                                    LiquidCardDrawable(view,cfg,radius,domain,observeHost=false,
                                        composeWallpaper=direct,wallpaperBrightness=tag.card.wallpaper?.second ?: 1f,
                                        fullBackdrop=true).also {
                                            tag.lens = it; tag.lastParams = cfg
                                        }
                                lens.updateCornerRadius(radius)
                                val saved = target.save()
                                try {
                                    target.translate(-x.toFloat(),-y.toFloat())
                                    lens.setBounds(x,y,x+width,y+height)
                                    lens.draw(target)
                                } finally { target.restoreToCount(saved) }
                            },
                            originalColor = tag.original,
                            sourceReplaced = { tag.lens = null; tag.soft = null },
                            requiresSource = true,
                            appearance = { DynamicCardBackgroundHook.palette.forContext(view.context) },
                            externalAppearance = {
                                val now = DynamicCardBackgroundHook.palette.forContext(view.context)
                                if (now.mode != CARD_BACKGROUND_SOFT_GLASS) null
                                else HyperLightSource.current(if (!now.darkFollowsLight && view.resources.configuration.uiMode and
                                    Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) now.darkGlass else now.lightGlass)
                            },
                            followsHyperLight = {
                                val now = DynamicCardBackgroundHook.palette.forContext(view.context)
                                now.mode == CARD_BACKGROUND_SOFT_GLASS && (if (!now.darkFollowsLight && view.resources.configuration.uiMode and
                                    Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) now.darkGlass else now.lightGlass).syncHyperLight
                            },
                            invalidatePendingNode = nativeInvalidation?.let { verified ->
                                { target ->
                                    verified.request(target).also { ok ->
                                        if (ok == true) mark("source-ready-node-invalidated")
                                        else if (ok == false) mark("source-ready-node-not-attached")
                                    }
                                }
                            }).also { tag.liquid = it }
                        layer.placed(n,reader)
                        tag.rect.set(0f,0f,w,h); tag.path.rewind(); tag.path.addRoundRect(tag.rect,r,r,Path.Direction.CW)
                        val saved = canvas.save()
                        return@runCatching try {
                            canvas.clipPath(tag.path)
                            layer.draw(canvas,w.toInt(),h.toInt()).also { ok ->
                                if (ok) mark("material-painted") else mark("draw-source-unavailable")
                            }
                        } finally { canvas.restoreToCount(saved) }
                    }
                    false
                }.onFailure { error -> mark("draw-exception-${error.javaClass.simpleName}") }.getOrDefault(false)
                if (!applied) chain.proceed() else {
                    // Draw exactly the native text/icons/children. Never retry original content after an exception.
                    try { ComposeOpaqueBackground.withCard(tag.original, scope, a) { a.content.invoke(scope) } }
                    catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
                    null
                }
            }
        }
        HookRuntime.log("[HyperBackground] MIUIX semantic card paint installed")
    }

    internal fun isNeutralOpaqueSrgb(packed: Long): Boolean {
        if (packed.toInt() != 0) return false
        val c = (packed ushr 32).toInt()
        val r = c ushr 16 and 255; val g = c ushr 8 and 255; val b = c and 255
        return (c ushr 24) >= 240 && maxOf(r,g,b) - minOf(r,g,b) <= 42
    }
}
