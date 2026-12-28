package com.ciallo.hyperbackground.hook.targets.calculator

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.NativeCardAccents
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.GlassNode
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.util.WeakHashMap

/**
 * The OEM relayouts the two keyboard trees while revealing and collapsing the science keys.
 * A native blur attached to the real key's RenderNode can be suppressed by that transition.
 * Keep the material inside the key background display list instead. Each key keeps one
 * reusable GlassNode; its shader is configured only when the palette changes, while geometry
 * tracks real drawable bounds during OEM layout and animation. No overlay intercepts touch.
 */
internal object CalculatorKeyGlass {
    private val keys = WeakHashMap<View, KeyDrawable>()
    private val activePanes = WeakHashMap<ViewGroup, Boolean>()
    private val pairedPanes = WeakHashMap<ViewGroup, Boolean>()
    private val standardOwners = WeakHashMap<View, WeakReference<ViewGroup>>()
    private val standardKeys = WeakHashMap<ViewGroup, MutableList<WeakReference<View>>>()
    var standardPadHookReady = false
    private val paneReports = WeakHashMap<ViewGroup, String>()
    private val known = WeakHashMap<View, Float>()
    private var generation = -1L
    private var loggedReady = false
    private var loggedFailure = false
    private var loggedCircleGuard = false

    fun owns(view: View): Boolean = keys.containsKey(view)
    fun matches(view: View) = CalculatorMaterials.isKey(view)
    fun register(view: View) {
        if (!matches(view) || view.id == View.NO_ID || view.id == 0) return
        if (keys[view]?.let { it === view.background } == true) return
        if (known[view] == null) {
            val source = view.background ?: return
            val radius = CardOutlines.originalCardRadius(view, source) ?: return
            if (radius <= 0f) return
            known[view] = radius
        }
        sync(view)
    }

    fun sync(view: View) {
        val nativeRadius = known[view] ?: return
        val existing = keys[view]
        val palette = DynamicCardBackgroundHook.palette.forContext(view.context)
        val active = MaterialHookDomains.card.isActive &&
            palette.enabledFor(CalculatorMaterials.PACKAGE, ComponentKeys.STANDALONE_CARD) &&
            palette.mode == CARD_BACKGROUND_SOFT_GLASS && BionicsGlassMaterial.isBionicsActive(view.context)
        if (!active) {
            release(view)
            StandaloneCardHooks.registerBoundCard(view)
            return
        }
        if (existing == null || view.background !== existing) {
            if (existing != null) {
                // OEM changed the drawable; the newly bound native background wins on disable.
                existing.dispose(view)
                view.removeOnAttachStateChangeListener(lifecycle)
                keys.remove(view)
            } else StandaloneCardHooks.releaseBoundCard(view)
            val source = view.background ?: return
            // These keys have only native XML selectors, never a native glass owner.
            // An earlier generic attach/layout must not leave a second View blur behind.
            if (view.isAttachedToWindow) StandaloneCardHooks.withStandaloneWrite {
                com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable.clearFromView(view)
                com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable.clearFromView(view)
            }
            val drawable = KeyDrawable(view,source)
            keys[view] = drawable
            view.addOnAttachStateChangeListener(lifecycle)
            val p = Rect(view.paddingLeft,view.paddingTop,view.paddingRight,view.paddingBottom)
            StandaloneCardHooks.withStandaloneWrite { view.background = drawable }
            view.setPadding(p.left,p.top,p.right,p.bottom)
        }
        val current = keys[view] ?: return
        val night = view.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val dark = night && !palette.darkFollowsLight
        val config = if (dark) palette.darkGlass else palette.lightGlass
        val color = BionicsGlassMaterial.materialTintColor(if (dark) palette.darkFrost else palette.lightFrost, config)
        val radius = CardOutlines.requestedRadius(view,nativeRadius,palette.cardCorners)
        val accent = if (palette.preserveCardAccent) {
            val equal = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull() in
                setOf("btn_equal", "btn_equal_s", "btn_equal_relationship")
            val accentId = if (equal) view.resources.getIdentifier("operator_selector_color", "color", CalculatorMaterials.PACKAGE) else 0
            if (accentId != 0) ColorStateList.valueOf(com.ciallo.hyperbackground.hook.materials.card.CardAccentPolicy.tint(view.context.getColor(accentId)))
            else NativeCardAccents.themeFill(view,current.source,null,android.graphics.Color.TRANSPARENT)
        } else null
        current.configure(view,config,color,radius,accent)
    }

    private val lifecycle = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { sync(v) }
        override fun onViewDetachedFromWindow(v: View) {
            // Retain the wrapper while temporarily detached; never restore white mid-transition.
            keys[v]?.let { it.pause(v) }
        }
    }

    /** Verify the exact OEM paired-keyboard container without relying on its obfuscated fields. */
    private fun isPairedPane(pane: ViewGroup): Boolean = CalculatorMaterials.isPaired(pane)

    fun onPaneLayout(pane: ViewGroup) {
        if (!isPairedPane(pane)) return
        // This is a real, bounded keyboard layout, not a decor walk. Recover a lazily
        // inflated/replaced key even if the OEM's initial bind callback was bypassed.
        var matched = 0
        var owned = 0
        for (i in 0 until pane.childCount) {
            val key = pane.getChildAt(i)
            if (!matches(key)) continue
            matched++
            register(key)
            if (owns(key)) owned++
        }
        if (owned > 0) pairedPanes[pane] = true else pairedPanes.remove(pane)
        val label = runCatching { pane.resources.getResourceEntryName(pane.id) }.getOrDefault("pane")
        reportPane(pane, "layout $label owned=$owned/$matched size=${pane.width}x${pane.height}")
    }

    /**
     * A regular NumberPad uses nested LinearLayouts. In V23 the real device reports this
     * path: the two science stubs are independently bound and then revealed by changing
     * weights. They are not the LitePhone's offscreen EfficientKeyboardLayout panes.
     */
    fun onPadBound(pad: ViewGroup, root: ViewGroup) {
        if (!standardPadHookReady || !CalculatorMaterials.isStandard(pad)) return
        val registered = standardKeys.getOrPut(pad) { ArrayList(40) }
        fun enroll(node: View) {
            if (node is ViewGroup) {
                for (i in 0 until node.childCount) enroll(node.getChildAt(i))
            } else if (matches(node)) {
                register(node)
                if (registered.none { it.get() === node }) registered.add(WeakReference(node))
                standardOwners[node] = WeakReference(pad)
            }
        }
        enroll(root)
        pad.invalidate()
    }

    fun onStandardPadLayout(pad: ViewGroup) {
        // Cold async discovery may finish after first bind; register before draw.
        onPadBound(pad,pad)
        val refs = standardKeys[pad] ?: return
        val iterator = refs.iterator()
        var owned = 0
        var bound = 0
        while (iterator.hasNext()) {
            val key = iterator.next().get()
            if (key == null || !generateSequence(key as View?) { it.parent as? View }.any { it === pad }) {
                key?.let(standardOwners::remove)
                iterator.remove()
                continue
            }
            bound++
            register(key)
            if (owns(key)) owned++
        }
        reportPane(pad,"layout standard owned=$owned/$bound size=${pad.width}x${pad.height}")
    }

    /**
     * Use a single native hardware pass on the NumberPad. Do not draw material on each
     * child's own display list (Folme can snapshot that child to software), and do not
     * include a science row until its real parent has non-empty bounds. The walk below
     * maps exactly the native nested layout/matrices/clips and never changes the keys.
     */
    fun drawStandardPad(pad: ViewGroup,canvas: Canvas) {
        if (!standardPadHookReady || !MaterialHookDomains.card.isActive || pad.width <= 0 || pad.height <= 0) return
        val refs = standardKeys[pad] ?: return
        if (refs.none { it.get()?.let(::owns) == true }) return
        activateHost(pad)
        val rootSave = canvas.save()
        var drawn = 0
        var recorded = 0
        var owned = 0
        // Reuse this tiny ancestry stack across all keys; no whole-decor scan or allocations
        // of shader objects. Actual key rectangles may change per frame during weight animation.
        val ancestry = ArrayList<View>(6)
        val clip = Rect()
        try {
            canvas.clipRect(0,0,pad.width,pad.height)
            if (pad.clipToPadding)
                canvas.clipRect(pad.paddingLeft,pad.paddingTop,pad.width-pad.paddingRight,pad.height-pad.paddingBottom)
            for (ref in refs) {
                val key = ref.get() ?: continue
                val owner = keys[key]?.takeIf { key.background === it } ?: continue
                owned++
                ancestry.clear()
                var cursor: View? = key
                while (cursor != null && cursor !== pad && ancestry.size < 12) {
                    ancestry.add(cursor)
                    cursor = cursor.parent as? View
                }
                if (cursor !== pad || ancestry.any { it.visibility != View.VISIBLE || it.alpha <= 0f || it.width <= 0 || it.height <= 0 }) continue
                val saved = canvas.save()
                try {
                    var parent = pad
                    var visible = true
                    for (index in ancestry.lastIndex downTo 0) {
                        val child = ancestry[index]
                        canvas.translate((child.left-parent.scrollX).toFloat(),(child.top-parent.scrollY).toFloat())
                        if (!child.matrix.isIdentity) canvas.concat(child.matrix)
                        if (parent.clipChildren && !canvas.clipRect(0,0,child.width,child.height)) {
                            visible = false; break
                        }
                        if (child is ViewGroup) {
                            if (child.clipToPadding && !canvas.clipRect(child.paddingLeft,child.paddingTop,
                                    child.width-child.paddingRight,child.height-child.paddingBottom)) {
                                visible = false; break
                            }
                            parent = child
                        }
                    }
                    if (!visible || !canvas.getClipBounds(clip) ||
                        !Rect.intersects(clip,Rect(0,0,key.width,key.height))) continue
                    owner.setBounds(0,0,key.width,key.height)
                    if (owner.drawMaterial(canvas,key)) recorded++
                    drawn++
                } finally { canvas.restoreToCount(saved) }
            }
        } finally { canvas.restoreToCount(rootSave) }
        reportPane(pad,"draw standard hw=${canvas.isHardwareAccelerated} keys=$drawn/$owned glass=$recorded")
    }

    private fun activateHost(host: ViewGroup) {
        if (activePanes[host] != null || !host.isAttachedToWindow || !host.isHardwareAccelerated) return
        val api = BionicsGlassMaterial.glassApi ?: return
        runCatching {
            // Same native host setup as group CardDecoration; the real keys use XML
            // selectors and have no native material to compete with these bridge nodes.
            api.backgroundMode.invoke(host,1)
            api.viewMode.invoke(host,1)
            api.enhanceFlag.invoke(host,8192,12288)
        }.onSuccess { activePanes[host] = true }
         .onFailure { HookRuntime.log("[HyperBackground] Calculator host unavailable: ${it.javaClass.simpleName}") }
    }

    /** Draw all visible keys from the same native Canvas/coordinate space, before OEM icons. */
    fun drawPane(pane: ViewGroup, canvas: Canvas) {
        if (!isPairedPane(pane) || !MaterialHookDomains.card.isActive) return
        val parent = pane.parent as? ViewGroup ?: return
        if (pane.width <= 0 || pane.height <= 0 || parent.width <= 0) return
        // The lite OEM keeps an entire second pane at negative X, not GONE. Its nodes must
        // not enter the live material pass. Include the partially entering pane when needed.
        val visible = Rect(
            maxOf(0,-pane.left), maxOf(0,-pane.top),
            minOf(pane.width,parent.width-pane.left), minOf(pane.height,parent.height-pane.top),
        )
        if (visible.isEmpty) return
        val owned = (0 until pane.childCount).count { owns(pane.getChildAt(it)) }
        if (owned == 0) return
        activateHost(pane)
        var drawn = 0
        var recorded = 0
        val box = RectF()
        val clip = RectF(visible)
        val checkpoint = canvas.save()
        try {
            canvas.clipRect(visible)
            for (i in 0 until pane.childCount) {
                val key = pane.getChildAt(i)
                val owner = keys[key]?.takeIf { key.background === it } ?: continue
                if (key.visibility != View.VISIBLE || key.alpha <= 0f || key.width <= 0 || key.height <= 0) continue
                box.set(0f,0f,key.width.toFloat(),key.height.toFloat())
                if (!key.matrix.isIdentity) key.matrix.mapRect(box)
                box.offset(key.left.toFloat(),key.top.toFloat())
                if (!RectF.intersects(clip,box)) continue
                owner.setBounds(0,0,key.width,key.height)
                val save = canvas.save()
                try {
                    canvas.translate(key.left.toFloat(),key.top.toFloat())
                    if (!key.matrix.isIdentity) canvas.concat(key.matrix)
                    if (owner.drawMaterial(canvas,key)) recorded++
                    drawn++
                } finally { canvas.restoreToCount(save) }
            }
        } finally { canvas.restoreToCount(checkpoint) }
        val label = runCatching { pane.resources.getResourceEntryName(pane.id) }.getOrDefault("pane")
        reportPane(pane,"draw $label hw=${canvas.isHardwareAccelerated} keys=$drawn/$owned glass=$recorded fullClip=${visible.width()==pane.width}")
    }
    private fun reportPane(pane: ViewGroup, message: String) {
        // Layout and draw use distinct keys; repeated invalidations do not spam the log.
        val previous = paneReports[pane].orEmpty()
        val parts = previous.split('|', limit=2)
        val layout = parts.getOrElse(0) { "" }
        val draw = parts.getOrElse(1) { "" }
        val next = if (message.startsWith("layout")) "$message|$draw" else "$layout|$message"
        if (next == previous) return
        paneReports[pane] = next
        HookRuntime.log("[HyperBackground] Calculator pane $message")
    }
    private fun isPaneManaged(view: View): Boolean =
        (standardPadHookReady && standardOwners[view]?.get()?.let { it.isAttachedToWindow } == true) ||
            (view.parent as? ViewGroup)?.let { pairedPanes[it] == true } == true

    fun refresh() {
        known.keys.toList().forEach(::sync)
        // A hot switch to frost/system must restore the previously owned native group flags.
        activePanes.keys.toList().filter { pane ->
            val refs = standardKeys[pane]
            if (refs != null) refs.none { it.get()?.let(::owns) == true }
            else (0 until pane.childCount).none { owns(pane.getChildAt(it)) }
        }.forEach(::releasePane)
    }
    private fun releasePane(pane: ViewGroup) {
        activePanes.remove(pane)
        paneReports.remove(pane)
        BionicsGlassMaterial.glassApi?.let { api ->
            runCatching { api.enhanceFlag.invoke(pane,0,12288) }
            runCatching { api.viewMode.invoke(pane,0) }
            runCatching { api.backgroundMode.invoke(pane,0) }
        }
        pane.invalidate()
    }
    fun disable() {
        activePanes.keys.toList().forEach(::releasePane)
        paneReports.clear()
        pairedPanes.clear()
        // Keep only weak identities for hot enable; no renderer or attached view is retained.
        standardPadHookReady = false
        keys.keys.toList().forEach(::release)
    }
    private fun release(view: View) {
        val old = keys.remove(view) ?: return
        old.dispose(view)
        view.removeOnAttachStateChangeListener(lifecycle)
        if (view.background === old) StandaloneCardHooks.withStandaloneWrite { view.background = old.source }
    }

    private fun diagnostic(ready: Boolean, detail: String) {
        val token = MaterialHookDomains.card.generation
        if (token != generation) {
            generation = token
            loggedReady = false; loggedFailure = false; loggedCircleGuard = false
        }
        if (ready) {
            if (loggedReady) return
            loggedReady = true
        } else {
            if (loggedFailure) return
            loggedFailure = true
        }
        HookRuntime.log("[HyperBackground] Calculator key glass ${if (ready) "recorded" else "unavailable"} $detail")
    }

    private class KeyDrawable(view: View, val source: Drawable) : Drawable() {
        private val hostRef = WeakReference(view)
        private val rect = RectF()
        private val path = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var node: GlassNode? = null
        private var config: SoftGlassParams? = null
        private var color = 0
        private var radius = 0f
        private var density = 1f
        private var accent: ColorStateList? = null
        private var drawAlpha = 255
        private var failed = false
        fun configure(view: View, config: SoftGlassParams, color: Int, radius: Float, accent: ColorStateList?) {
            val changed = this.config != config || this.color != color || this.radius != radius || this.accent != accent
            this.config = config; this.color = color; this.radius = radius; this.accent = accent
            density = view.resources.displayMetrics.density
            if (changed) invalidateSelf()
            if (view.isAttachedToWindow) {
                HyperLightSource.watch(view,config.syncHyperLight) { it.invalidate() }
                CardTouchGlow.bind(view, config, radius = radius)
            }
        }
        override fun draw(canvas: Canvas) {
            val host = hostRef.get() ?: return
            if (!isPaneManaged(host)) drawMaterial(canvas,host)
            // Keep accent/pressed overlay in the actual key's drawable so Folme and the
            // OEM touch state still transform it with that content.
            if (bounds.isEmpty) return
            val r = CalculatorGlassGeometry.radius(bounds.width(),bounds.height(),radius)
            rect.set(bounds); path.rewind(); path.addRoundRect(rect,r,r,Path.Direction.CW)
            accent?.getColorForState(state,accent?.defaultColor ?: 0)?.let {
                paint.color = it; paint.alpha = (it ushr 24) * drawAlpha / 255
                if (paint.alpha > 0) canvas.drawPath(path,paint)
            }
        }
        fun drawMaterial(canvas: Canvas,host: View): Boolean {
            if (bounds.isEmpty) return false
            val material = config ?: return false
            rect.set(bounds)
            val r = CalculatorGlassGeometry.radius(bounds.width(),bounds.height(),radius)
            path.rewind(); path.addRoundRect(rect,r,r,Path.Direction.CW)
            val api = BionicsGlassMaterial.glassApi
            var recorded = false
            if (canvas.isHardwareAccelerated && api != null && !failed) {
                runCatching {
                    val owner = node ?: GlassNode(host.context,api).also { node = it }
                    owner.draw(canvas,rect,path,material,density,color,r,true,true)
                    recorded = true
                    diagnostic(true,"hw=true size=${bounds.width()}x${bounds.height()} radius=$r circleGuard=${CalculatorGlassGeometry.needsCircleGuard(bounds.width(),bounds.height(),radius)}")
                    if (!loggedCircleGuard && CalculatorGlassGeometry.needsCircleGuard(bounds.width(),bounds.height(),radius)) {
                        loggedCircleGuard = true
                        HookRuntime.log("[HyperBackground] Calculator exact-circle glass guard size=${bounds.width()}x${bounds.height()} radius=$r")
                    }
                }.onFailure { error ->
                    node?.clear(); node = null; failed = true
                    diagnostic(false,"size=${bounds.width()}x${bounds.height()} reason=${error.javaClass.simpleName}")
                }
            }
            if (!recorded) {
                // Software snapshots cannot sample the native glass, but never reintroduce
                // the opaque OEM key beneath the material. Hardware draw remains eligible.
                paint.color = color
                paint.alpha = minOf(110,color ushr 24) * drawAlpha / 255
                canvas.drawPath(path,paint)
                if (!canvas.isHardwareAccelerated) diagnostic(false,"hw=false")
            }
            return recorded
        }
        fun pause(view: View) {
            node?.clear(); node = null; failed = false
            HyperLightSource.watch(view,false)
            CardTouchGlow.unbind(view)
        }
        fun dispose(view: View) { pause(view) }
        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean { invalidateSelf(); return true }
        override fun getOutline(outline: Outline) {
            if (!bounds.isEmpty) outline.setRoundRect(bounds,CalculatorGlassGeometry.radius(bounds.width(),bounds.height(),radius))
        }
        override fun getPadding(padding: Rect) = source.getPadding(padding)
        override fun getMinimumWidth() = source.minimumWidth
        override fun getMinimumHeight() = source.minimumHeight
        override fun setAlpha(alpha: Int) { drawAlpha = alpha.coerceIn(0,255); invalidateSelf() }
        override fun getAlpha() = drawAlpha
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
