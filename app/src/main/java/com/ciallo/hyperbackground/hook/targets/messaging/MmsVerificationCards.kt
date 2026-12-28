package com.ciallo.hyperbackground.hook.targets.messaging

import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import android.content.res.Resources
import android.content.res.Configuration
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks.withStandaloneWrite
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import android.graphics.drawable.Drawable
import android.graphics.Canvas
import android.graphics.RectF
import android.view.LayoutInflater
import io.github.libxposed.api.XposedInterface.ExceptionMode
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** verification_codes_list_item has one native VerificationCodeListItem root and two
 * direct regions (msg_info_layout, bubble). Content and its native interactions stay untouched.
 * A material lease is attached to the enclosing item, never the sender/code TextViews. */
internal object MmsVerificationCards {
    const val PACKAGE = "com.android.mms"
    private val items = WeakHashMap<View, WeakReference<Item>>()
    private val verifiedTypes = HashSet<Class<*>>()
    private val listDrawLeases = WeakHashMap<View, Boolean>()
    private var parentDrawHook = false
    private val ids = WeakHashMap<Resources, Ids>()
    private class Ids(private val r: Resources) {
        val layout = r.getIdentifier("verification_codes_list_item", "layout", PACKAGE)
        val info = r.getIdentifier("msg_info_layout", "id", PACKAGE)
        val body = r.getIdentifier("message_body_list", "id", PACKAGE)
        val bodyStub = r.getIdentifier("message_body_list_stub", "id", PACKAGE)
        val bubble = r.getIdentifier("bubble", "id", PACKAGE)
        val radius = r.getIdentifier("bubble_corner_radius", "dimen", PACKAGE)
        val nativeBottomPadding = r.getIdentifier("bookmark_list_item_padding_v", "dimen", PACKAGE)
            .takeIf { it != 0 }?.let(r::getDimensionPixelSize) ?: 0
        // Match the native MIUIX group inset (12dp) and a six-dp inter-card gap.
        private fun size(name: String, fallbackDp: Float): Int {
            val resource = r.getIdentifier(name, "dimen", PACKAGE)
            return if (resource != 0) r.getDimensionPixelSize(resource)
            else (fallbackDp * r.displayMetrics.density + .5f).toInt()
        }
        val start = size("miuix_recyclerview_card_group_margin_start", 12f)
        val end = size("miuix_recyclerview_card_group_margin_end", 12f)
        val top = size("miuix_recyclerview_card_group_margin_top", 6f) / 2
        val bottom = size("miuix_recyclerview_card_group_margin_bottom", 6f) / 2
    }

    fun install(loader: ClassLoader) {
        // The native RecyclerView draws its decorations before dispatching children.
        // Paint the plate in that same list canvas, using the actual transformed row's bounds.
        val recycler = runCatching { loader.loadClass("androidx.recyclerview.widget.RecyclerView") }.getOrNull()
        val onDraw = runCatching { recycler?.getDeclaredMethod("onDraw",Canvas::class.java) }.getOrNull()
        if (onDraw != null) {
            parentDrawHook = runCatching {
                MaterialHookDomains.card.hook(HookRuntime.module(),onDraw)
                    .setExceptionMode(ExceptionMode.PROTECTIVE).setId("mms-verification-card-list-draw")
                    .intercept { chain ->
                        val result = chain.proceed()
                        val list = chain.thisObject as? ViewGroup
                        val canvas = chain.getArg(0) as? Canvas
                        if (list != null && canvas != null && listDrawLeases.containsKey(list)) {
                            for (i in 0 until list.childCount) {
                                val child = list.getChildAt(i)
                                items[child]?.get()?.drawInList(canvas)
                            }
                        }
                        result
                    }
                true
            }.getOrDefault(false)
        }

        // Stable resource identity survives obfuscated row/model class names. Only enroll
        // the actual root of this XML after normal inflation and verify its child regions.
        val inflate = LayoutInflater::class.java.getDeclaredMethod("inflate",Int::class.javaPrimitiveType,
            ViewGroup::class.java,Boolean::class.javaPrimitiveType)
        MaterialHookDomains.card.hook(HookRuntime.module(),inflate)
            .setExceptionMode(ExceptionMode.PROTECTIVE).setId("mms-verification-layout")
            .intercept { chain ->
                val inflater = chain.thisObject as? LayoutInflater
                val id = inflater?.context?.resources?.let { ids.getOrPut(it) { Ids(it) } }
                if (inflater == null || inflater.context.packageName != PACKAGE || id == null ||
                    id.layout == 0 || chain.getArg(0) != id.layout) return@intercept chain.proceed()
                val parent = chain.getArg(1) as? ViewGroup
                val previous = parent?.childCount ?: 0
                val result = chain.proceed()
                val row = if (chain.getArg(2) == true && parent != null)
                    parent.takeIf { it.childCount == previous + 1 }?.getChildAt(previous) else result as? View
                if (row != null && verifiedStructure(row,id)) {
                    registerType(row.javaClass)
                    enroll(row)
                }
                result
            }
        // On hot enabling, verify already inflated roots by the same native child hierarchy.
        // Never resolve a private row class or inspect its message model.
        fun scan(v: View) {
            val id = ids.getOrPut(v.resources) { Ids(v.resources) }
            if (verifiedStructure(v, id)) {
                registerType(v.javaClass)
                enroll(v)
                return
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) scan(v.getChildAt(i))
        }
        FrameworkLifecycleHooks.activeDecorViews().forEach { if (it.context.packageName == PACKAGE) scan(it) }
    }

    private fun registerType(type: Class<*>) {
        if (!verifiedTypes.add(type)) return
        val loader = type.classLoader ?: return
        val token = MaterialHookDomains.card.generation
        fun matches(method: java.lang.reflect.Method) =
            !java.lang.reflect.Modifier.isStatic(method.modifiers) && !method.isBridge &&
            method.returnType == Void.TYPE && method.parameterCount == 3 &&
            !method.parameterTypes[0].isPrimitive &&
            method.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
            method.parameterTypes[2] == Boolean::class.javaPrimitiveType
        VerifiedMethodCache.resolveNames("mms-verification-bind-v1",
            { MaterialHookDomains.card.isCurrent(token) },
            { names -> type.declaredMethods.singleOrNull(::matches)?.takeIf {
                names == listOf(type.name, it.name, it.parameterTypes[0].name)
            } },
            {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { bridge ->
                    val bind = bridge.getClassData(type)?.methods?.filter {
                        it.returnTypeName == "void" && it.paramTypeNames.size == 3 &&
                            it.paramTypeNames.drop(1) == listOf("boolean", "boolean") && !it.name.startsWith("<")
                    }?.map { it.getMethodInstance(loader) }?.singleOrNull(::matches) ?: return@use null
                    listOf(type.name, bind.name, bind.parameterTypes[0].name)
                }
            }, ::installBind)
    }

    private fun installBind(bind: java.lang.reflect.Method) {
        runCatching {
            MaterialHookDomains.card.hook(HookRuntime.module(),bind)
                .setExceptionMode(ExceptionMode.PROTECTIVE).setId("mms-verification-bind")
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let { runCatching { enroll(it) } }
                    result
                }
        }
    }

    private fun verifiedStructure(v: View,id: Ids): Boolean {
        if (v !is android.widget.RelativeLayout || id.info == 0 || id.bubble == 0 ||
            id.body == 0 || id.bodyStub == 0 || id.radius == 0) return false
        return v.findViewById<View>(id.info)?.parent === v &&
            v.findViewById<View>(id.bubble)?.parent === v &&
            (v.findViewById<View>(id.body)?.parent === v || v.findViewById<View>(id.bodyStub)?.parent === v)
    }

    private fun enroll(v: View) {
        if (v.javaClass !in verifiedTypes) return
        val id = ids.getOrPut(v.resources) { Ids(v.resources) }
        if (!verifiedStructure(v,id)) return
        val item = items[v]?.get() ?: Item(v,v.resources.getDimension(id.radius),id).also {
            items[v] = WeakReference(it)
            v.addOnAttachStateChangeListener(it)
        }
        item.apply()
    }

    fun owns(v: View): Boolean = items[v]?.get()?.active == true
    fun refresh() = items.values.mapNotNull { it.get() }.forEach { it.apply() }
    fun disable() {
        items.values.mapNotNull { it.get() }.forEach {
            it.view.removeOnAttachStateChangeListener(it)
            it.restore()
        }
        items.clear()
        listDrawLeases.toMap().forEach { (list,original) ->
            if (original && !list.willNotDraw()) list.setWillNotDraw(true)
            list.invalidate()
        }
        listDrawLeases.clear()
        parentDrawHook = false
        verifiedTypes.clear()
        ids.clear()
    }

    private class Item(val view: View, val radius: Float, val ids: Ids) : View.OnAttachStateChangeListener {
        var active = false
            private set
        private var original: Drawable? = null
        private var applied: Drawable? = null
        private var geometry: Geometry? = null
        private var glass: MmsVerificationGlassDrawable? = null

        /** Material and native blur must share actual View bounds. Moving the precise
         * RecyclerView row's edges, rather than wrapping just its Drawable, also clips
         * the soft glass correctly. Keep the native 12dp content padding separate
         * from the outer gap, so the title retains its original breathing room. */
        private class Geometry(
            val params: ViewGroup.MarginLayoutParams,
            val relative: Boolean,
            val start: Int, val top: Int, val end: Int, val bottom: Int,
            val newStart: Int, val newTop: Int, val newEnd: Int, val newBottom: Int,
            val paddingTop: Int, val paddingBottom: Int,
            val newPaddingTop: Int, val newPaddingBottom: Int,
        ) {
            fun writeMargins(startValue: Int, topValue: Int, endValue: Int, bottomValue: Int) {
                if (relative) {
                    params.marginStart = startValue
                    params.marginEnd = endValue
                } else {
                    params.leftMargin = startValue
                    params.rightMargin = endValue
                }
                params.topMargin = topValue
                params.bottomMargin = bottomValue
            }
            fun install(view: View) {
                writeMargins(newStart,newTop,newEnd,newBottom)
                view.layoutParams = params
                ensurePadding(view)
            }
            fun ensurePadding(view: View) {
                if (view.paddingTop != newPaddingTop || view.paddingBottom != newPaddingBottom)
                    view.setPaddingRelative(view.paddingStart,newPaddingTop,view.paddingEnd,newPaddingBottom)
            }
            fun restore(view: View) {
                if (view.layoutParams === params) {
                    val currentStart = if (relative) params.marginStart else params.leftMargin
                    val currentEnd = if (relative) params.marginEnd else params.rightMargin
                    // An OEM layout update takes precedence over our previous lease.
                    writeMargins(
                        if (currentStart == newStart) start else currentStart,
                        if (params.topMargin == newTop) top else params.topMargin,
                        if (currentEnd == newEnd) end else currentEnd,
                        if (params.bottomMargin == newBottom) bottom else params.bottomMargin)
                    view.layoutParams = params
                }
                view.setPaddingRelative(view.paddingStart,
                    if (view.paddingTop == newPaddingTop) paddingTop else view.paddingTop,
                    view.paddingEnd,
                    if (view.paddingBottom == newPaddingBottom) paddingBottom else view.paddingBottom)
            }
        }

        private fun installGeometry(): Boolean {
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return false
            // Only the verified direct RecyclerView item. Never alter a nested content group.
            val parent = view.parent as? ViewGroup ?: return false
            if (parent.id != android.R.id.list ||
                !generateSequence(parent.javaClass as Class<*>?) { it.superclass }
                    .any { it.name == "androidx.recyclerview.widget.RecyclerView" }) return false
            val previous = geometry
            if (previous != null && previous.params === params) return true
            previous?.restore(view)
            val relative = params.isMarginRelative
            val start = if (relative) params.marginStart else params.leftMargin
            val end = if (relative) params.marginEnd else params.rightMargin
            val newStart = maxOf(start, ids.start)
            val newEnd = maxOf(end, ids.end)
            val balanced = VerificationCardSpacing.redistribute(view.paddingTop, view.paddingBottom,
                ids.nativeBottomPadding)
            val upper = VerificationCardSpacing.axis(params.topMargin, balanced.top, ids.top)
            val lower = VerificationCardSpacing.axis(params.bottomMargin, balanced.bottom, ids.bottom)
            geometry = Geometry(params,relative,start,params.topMargin,end,params.bottomMargin,
                newStart,upper.margin,newEnd,lower.margin,view.paddingTop,view.paddingBottom,
                upper.padding,lower.padding).also { it.install(view) }
            return true
        }

        fun apply() {
            if (!view.isAttachedToWindow || !MaterialHookDomains.card.isActive ||
                !DynamicCardBackgroundHook.palette.forContext(view.context)
                    .enabledFor(PACKAGE, ComponentKeys.STANDALONE_CARD)) {
                restore()
                return
            }
            if (active && view.background !== applied) {
                // The recycler rebound the native root, possibly for selection/edit mode.
                val native = view.background
                restore()
                view.background = native
            }
            if (!active) {
                // This verified XML has no native root fill. Unknown selectors remain native.
                if (view.background != null) return
                original = view.background
            }
            if (!installGeometry()) {
                restore()
                return
            }
            active = true
            val colors = DynamicCardBackgroundHook.palette.forContext(view.context)
            if (!applyLocalGlass(colors)) {
                releaseLocalGlass()
                DynamicCardBackgroundHook.applyCustomCardMaterial(view, radius)
                if (!MmsVerificationGeometryTrace.routeSeen("shared-fallback")) {
                    MmsVerificationGeometryTrace.record(view,"shared-fallback")
                }
            }
            applied = view.background
            // setBackground can recalculate padding from its drawable. Keep the row's
            // verified native content inset, without adding any extra bottom space.
            geometry?.ensurePadding(view)
        }

        private fun applyLocalGlass(colors: DynamicMaterialPalette): Boolean {
            val api = BionicsGlassMaterial.glassApi ?: return false
            if (colors.mode != CARD_BACKGROUND_SOFT_GLASS || !view.isHardwareAccelerated ||
                !BionicsGlassMaterial.isBionicsActive(view.context)) return false
            val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            val dark = night && !colors.darkFollowsLight
            val params = if (dark) colors.darkGlass else colors.lightGlass
            val tint = if (dark) colors.darkFrost else colors.lightFrost
            val corner = CardOutlines.requestedRadius(view,radius,colors.cardCorners)
            val signature = MmsVerificationGlassDrawable.Signature(params,tint,corner)
            if (glass?.signature == signature && view.background === glass) return true
            releaseLocalGlass()
            CustomCardMaterials.releaseCustomCardMaterial(view)
            // The native View material may use its padded coordinate space. Render one
            // explicit local node in this item's background canvas instead.
            val list = view.parent as? ViewGroup
            val useListCanvas = parentDrawHook && list != null && list.id == android.R.id.list
            if (useListCanvas && list != null && !listDrawLeases.containsKey(list)) {
                listDrawLeases[list] = list.willNotDraw()
                if (list.willNotDraw()) list.setWillNotDraw(false)
            }
            val drawable = MmsVerificationGlassDrawable(view,api,signature,useListCanvas)
            glass = drawable
            withStandaloneWrite { view.background = drawable }
            HyperLightSource.watch(view,params.syncHyperLight) {
                it.invalidate()
                (it.parent as? View)?.invalidate()
            }
            list?.invalidate()
            CardTouchGlow.bind(view,params,radius=corner)
            return true
        }

        /** Child union is the real native card content. Do not include invisible stubs or
         * offscreen recycler children; the plate itself keeps the row's horizontal inset. */
        fun drawInList(canvas: Canvas) {
            val drawable = glass ?: return
            if (!active || !drawable.listCanvas || view.width <= 0 || view.height <= 0 ||
                view.visibility != View.VISIBLE || view.alpha <= .01f || !view.isAttachedToWindow) return
            var top = Float.POSITIVE_INFINITY
            var bottom = Float.NEGATIVE_INFINITY
            for (id in listOf(ids.info,ids.body,ids.bubble)) {
                val region = view.findViewById<View>(id) ?: continue
                if (region.parent !== view || region.visibility != View.VISIBLE || region.height <= 0) continue
                val y = region.y - view.scrollY
                top = minOf(top,y)
                bottom = maxOf(bottom,y+region.height)
            }
            if (!top.isFinite() || !bottom.isFinite()) return
            val rect = RectF(0f,(top-view.paddingTop).coerceIn(0f,view.height.toFloat()),
                view.width.toFloat(),(bottom+view.paddingBottom).coerceIn(0f,view.height.toFloat()))
            if (rect.isEmpty) return
            val save = canvas.save()
            try {
                // RecyclerView's display list is the authoritative location of the row.
                // The child matrix already includes its native translation/animation.
                canvas.translate(view.left.toFloat(),view.top.toFloat())
                if (!view.matrix.isIdentity) canvas.concat(view.matrix)
                drawable.drawPlate(canvas,rect,"list-canvas-node")
            } finally { canvas.restoreToCount(save) }
        }

        private fun releaseLocalGlass() {
            val drawable = glass ?: return
            CardTouchGlow.unbind(view)
            HyperLightSource.watch(view,false)
            drawable.dispose()
            if (view.background === drawable) withStandaloneWrite { view.background = null }
            glass = null
            (view.parent as? View)?.invalidate()
        }

        fun restore() {
            if (!active) return
            val native = if (view.background === applied) original else view.background
            releaseLocalGlass()
            CustomCardMaterials.releaseCustomCardMaterial(view)
            active = false
            view.background = native
            geometry?.restore(view)
            geometry = null
            applied = null
            original = null
        }

        override fun onViewAttachedToWindow(v: View) = apply()
        override fun onViewDetachedFromWindow(v: View) = restore()
    }
}
