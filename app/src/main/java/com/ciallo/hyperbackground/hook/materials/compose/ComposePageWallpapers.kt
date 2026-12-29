package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.BackdropMapping
import com.ciallo.hyperbackground.hook.materials.liquid.BackdropRecording
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/** A navigation entry must hide the preceding entry, not become a transparent hole.
 * One opaque wallpaper-only child recording per verified page, with one source
 * mapping per host. Never capture a host/app GraphicsLayer or another page. */
internal object ComposePageWallpapers {
    private val windows = WeakHashMap<View, Window>()
    private var motionReports=0
    private var revealReports=0
    private var commitReports=0
    private data class Source(val bitmap: Bitmap,val rendered: RenderNode,val alpha: Int,val filter: ColorFilter?,
                              val opacity: Float,val blur: Float,val width: Int,val height: Int,val revision: Long)
    private class Layer(val original: Int,val enabled: (View)->Boolean,
                        val attached: (Any)->Boolean, val reveal: (Any,View)->Boolean,
                        val role: String,val position: (Any, View, Int, Int)->Matrix?) {
        val render = RenderNode("HyperBackground/ComposePage")
        private val inverse = Matrix()
        private val values = FloatArray(9)
        private val previous = FloatArray(9)
        private var revision = Long.MIN_VALUE
        private var lastW = 0; private var lastH = 0
        private var revealed = false
        var active = false
            private set
        var width = 0; var height = 0
        var changedLast = false
            private set

        fun refresh(key: Any,view: View,source: Source?,phase:String="draw"): Boolean {
            changedLast=false
            if (width<=0 || height<=0) return false
            val local = if (source != null && enabled(view)) PagePlacementGuard.read({attached(key)}) { position(key,view,width,height) } else null
            val use = source != null && local != null && !source.bitmap.isRecycled && local.invert(inverse)
            if (use) inverse.getValues(values)
            val showRoot = use && runCatching { reveal(key,view) }.getOrDefault(false)
            if (showRoot != revealed && revealReports < 12) {
                ++revealReports
                HookRuntime.log("[HyperBackground] MIUIX page wallpaper root reveal role=$role active=$showRoot")
            }
            if (use && active && !showRoot && abs(previous[2]-values[2])>2f && motionReports<16) {
                ++motionReports
                HookRuntime.log("[HyperBackground] MIUIX page wallpaper motion phase=$phase role=$role dx=${(values[2]-previous[2]).toInt()} w=$width h=$height")
            }
            val changed = !render.hasDisplayList() || lastW!=width || lastH!=height || active!=use || revealed!=showRoot ||
                (use && !showRoot && (source!!.revision!=revision || values.indices.any{i->abs(previous[i]-values[i]) > .0001f}))
            changedLast=changed
            if (!changed) return active
            render.setPosition(0,0,width,height)
            val canvas = render.beginRecording(width,height)
            try {
                // Original neutral solid as backing for transparent bitmap pixels or margins.
                if (!showRoot) canvas.drawColor(if(use) original or -0x1000000 else original)
                if (use && !showRoot) {
                    val src = checkNotNull(source)
                    val checkpoint = canvas.save()
                    try {
                        canvas.clipRect(0f,0f,width.toFloat(),height.toFloat())
                        canvas.concat(inverse)
                        canvas.drawRenderNode(src.rendered)
                    } finally { canvas.restoreToCount(checkpoint) }
                }
            } finally { render.endRecording() }
            active = use
            revealed=showRoot
            lastW=width;lastH=height
            revision=source?.revision ?: Long.MIN_VALUE
            if (use) values.copyInto(previous)
            return active
        }
        fun restore() {
            if (width<=0 || height<=0) return
            render.setPosition(0,0,width,height)
            val canvas=render.beginRecording(width,height)
            try { canvas.drawColor(original) } finally { render.endRecording() }
            active=false
            revealed=false
        }
    }

    private class Window(view: View): ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        val host=WeakReference(view)
        private var tree: ViewTreeObserver?=null
        val layers=WeakHashMap<Any,Layer>()
        private val mapping=BackdropMapping()
        private val recording=BackdropRecording()
        private var identity=WeakReference<Bitmap>(null)
        private var generation=0
        private var revision=0L
        private var frame: Source?=null
        private var sourceReady=false
        private val imagePaint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun source(): Source? {
            if(sourceReady) return frame
            sourceReady=true
            val view=host.get() ?: return null
            val entry=PageWallpaperSources.source(view)
            val image=entry?.image
            val drawable=image?.drawable as? BitmapDrawable
            val valid=image!=null && drawable!=null && view.width>0 && view.height>0 && mapping.update(image,view,drawable)
            if(!valid || image==null || drawable==null || entry==null) {
                if(frame!=null) { revision++; frame=null; identity=WeakReference(null); recording.clear() }
                return null
            }
            val bitmap=drawable.bitmap
            val alpha=drawable.alpha
            val opacity=entry.layer.alpha.coerceIn(0f,1f)
            val blur=entry.blur
            val filter=image.colorFilter ?: drawable.colorFilter
            val old=frame
            if(old!=null && bitmap===identity.get() && generation==bitmap.generationId &&
                old.alpha==alpha && old.filter===filter && old.opacity==opacity && old.blur==blur &&
                old.width==view.width && old.height==view.height && !recording.changed(mapping.geometry)) return old
            identity=WeakReference(bitmap)
            generation=bitmap.generationId
            // Match the actual media layer: ImageView filter/matrix, then blur, then
            // media opacity. Share one RenderNode among every navigation page.
            // The underlying host remains stationary. A small edge extension is
            // only for the one-frame GPU/Compose placement race during tab swipes.
            val g=mapping.geometry
            val bitmapCovers = minOf(g[0],g[2],g[4],g[6])<=mapping.viewport.left+1f &&
                maxOf(g[0],g[2],g[4],g[6])>=mapping.viewport.right-1f &&
                minOf(g[1],g[3],g[5],g[7])<=mapping.viewport.top+1f &&
                maxOf(g[1],g[3],g[5],g[7])>=mapping.viewport.bottom-1f
            val viewportCovers = mapping.viewport.left<=1f && mapping.viewport.top<=1f &&
                mapping.viewport.right>=view.width-1f && mapping.viewport.bottom>=view.height-1f
            val pad=if(bitmapCovers && viewportCovers)
                maxOf(view.resources.displayMetrics.density*24f,view.width*.10f,blur*2f).toInt()
                    .coerceAtMost(view.width/4)
                else 0
            val rendered=RenderNode("HyperBackground/NavigationWallpaper")
            rendered.setPosition(-pad,0,view.width+pad,view.height)
            rendered.alpha=opacity
            if(blur>0f) rendered.setRenderEffect(RenderEffect.createBlurEffect(blur,blur,Shader.TileMode.CLAMP))
            val recordingCanvas=rendered.beginRecording(view.width+2*pad,view.height)
            try {
                recordingCanvas.translate(pad.toFloat(),0f)
                imagePaint.alpha=alpha
                imagePaint.colorFilter=filter
                if(pad>0) {
                    val shader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
                    shader.setLocalMatrix(mapping.local)
                    imagePaint.shader=shader
                    recordingCanvas.drawRect(-pad.toFloat(),0f,(view.width+pad).toFloat(),view.height.toFloat(),imagePaint)
                    imagePaint.shader=null
                } else {
                    recordingCanvas.clipRect(mapping.viewport)
                    recordingCanvas.drawBitmap(bitmap,mapping.local,imagePaint)
                }
            } finally { rendered.endRecording() }
            frame=Source(bitmap,rendered,alpha,filter,opacity,blur,view.width,view.height,++revision)
            recording.mark(mapping.geometry)
            return frame
        }
        override fun onPreDraw(): Boolean {
            val view=host.get() ?: return true
            if(layers.isEmpty()) { stop(view,false);return true }
            sourceReady=false
            refreshPlacements(view,committed=false)
            return true
        }
        // AndroidComposeView.dispatchDraw performs measureAndLayout, draws its
        // root, then updates retained OwnedLayer display lists. The earlier
        // pre-draw coordinates can therefore describe the previous placement.
        // These RenderNodes are already referenced by the host display list:
        // update their inverse placement before the same UI traversal is sent
        // to RenderThread, without recording any app content or drawing again.
        fun hostCommitted(view:View) {
            if(layers.isEmpty()||!view.isAttachedToWindow||!view.isHardwareAccelerated)return
            refreshPlacements(view,committed=true)
        }
        private fun refreshPlacements(view:View,committed:Boolean) {
            val src=runCatching{source()}.getOrElse { frame=null; recording.clear(); identity.clear(); null }
            var anyChanged=false;var adjusted=0
            for ((node,layer) in layers.entries.map{it.key to it.value}) {
                if(!runCatching { layer.attached(node) }.getOrDefault(false)) {
                    // Detached/recycled node cannot supply LayoutCoordinates on this traversal.
                    runCatching { layer.restore() }
                    layers.remove(node)
                    anyChanged=true
                    continue
                }
                if(committed && !layer.active)continue
                val refreshed=runCatching{layer.refresh(node,view,src,if(committed)"hostCommit" else "preDraw")}
                if(refreshed.isSuccess) {
                    if(layer.changedLast) {anyChanged=true;adjusted++}
                } else {
                    runCatching{layer.restore()}
                    layers.remove(node)
                    anyChanged=true
                }
            }
            if(anyChanged && !committed)view.invalidate()
            if(committed && adjusted>0 && commitReports<12) {
                ++commitReports
                HookRuntime.log("[HyperBackground] MIUIX page wallpaper final host placement corrected layers=$adjusted")
            }
        }
        override fun onViewAttachedToWindow(v: View) {
            if (tree===v.viewTreeObserver && tree?.isAlive==true) return
            tree=v.viewTreeObserver.also{it.addOnPreDrawListener(this)}
        }
        override fun onViewDetachedFromWindow(v: View) { stop(v,true) }
        fun stop(v: View,restore: Boolean) {
            tree?.takeIf{it.isAlive}?.removeOnPreDrawListener(this)
            tree=null
            if(restore) layers.values.forEach{runCatching{it.restore()}}
            layers.clear();frame=null;recording.clear();identity.clear()
            v.removeOnAttachStateChangeListener(this)
            windows.remove(v)
        }
    }

    fun installHostCommit(a:MiuixCardPaintAbi.Abi,domain:MaterialHookDomain) {
        // This is the Android public ViewGroup rendering contract on the same
        // already-validated concrete Compose owner, not a host-private symbol.
        val draw=runCatching{a.hostViewType.getDeclaredMethod("dispatchDraw",Canvas::class.java)
            .apply{isAccessible=true}}.getOrNull() ?: return
        if(draw.returnType!=Void.TYPE||!View::class.java.isAssignableFrom(draw.declaringClass))return
        runCatching {
            domain.hook(HookRuntime.module(),draw).intercept{chain->
                val result=chain.proceed()
                val host=chain.thisObject as? View
                if(host!=null)runCatching{windows[host]?.hostCommitted(host)}
                result
            }
            HookRuntime.log("[HyperBackground] MIUIX page wallpaper host draw synchronization installed")
        }
    }

    fun transform(a: MiuixCardPaintAbi.Abi,root: ComposeRootFill?,node: Any,host: View,w: Int,h: Int): Matrix? =
        PagePlacementGuard.read({host.isAttachedToWindow && root?.coordinatesAttached(a,node)==true}) {
        transformAttached(a,node,host,w,h)
    }
    private fun transformAttached(a: MiuixCardPaintAbi.Abi,node: Any,host: View,w: Int,h: Int): Matrix? {
        // Host coordinates of three page points; include animated translation and scaling.
        val coordinator=a.coordinatorFor(node) ?: return null
        fun at(x: Float,y: Float): Long = a.localToWindow.invoke(coordinator,
            (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xffffffffL)) as Long
        fun x(o: Long)=Float.fromBits((o ushr 32).toInt())
        fun y(o: Long)=Float.fromBits(o.toInt())
        val o=at(0f,0f);val px=at(w.toFloat(),0f);val py=at(0f,h.toFloat());val corner=at(w.toFloat(),h.toFloat())
        // Convert Compose window coordinates through the actual Android host matrix.
        // Window/screen translation is measured, never inferred from display dimensions.
        val hostToWindow=Matrix()
        host.transformMatrixToGlobal(hostToWindow)
        val screen=IntArray(2).also(host::getLocationOnScreen)
        val win=IntArray(2).also(host::getLocationInWindow)
        hostToWindow.postTranslate((win[0]-screen[0]).toFloat(),(win[1]-screen[1]).toFloat())
        val windowToHost=Matrix()
        if(!hostToWindow.invert(windowToHost)) return null
        val xx=(x(px)-x(o))/w; val xy=(x(py)-x(o))/h
        val yx=(y(px)-y(o))/w; val yy=(y(py)-y(o))/h
        val matrix=floatArrayOf(xx,xy,x(o),yx,yy,y(o),0f,0f,1f)
        if(!matrix.all{it.isFinite()} || abs(xx*yy-xy*yx)<.001f ||
            abs(x(corner)-(x(px)+x(py)-x(o)))>1f || abs(y(corner)-(y(px)+y(py)-y(o)))>1f)
            return null
        val pageToWindow=Matrix().apply{setValues(matrix)}
        return Matrix().apply{setConcat(windowToHost,pageToWindow)}
    }

    fun draw(host: View,node: Any,canvas: Canvas,w: Float,h: Float,original: Int,
             enabled: (View)->Boolean,attached: (Any)->Boolean,
             reveal: (Any,View)->Boolean = { _,_ -> false },role: String = "page",
             position: (Any,View,Int,Int)->Matrix?): Boolean {
        if (!canvas.isHardwareAccelerated || !w.isFinite() || !h.isFinite() || w<1 || h<1 ||
            runCatching { attached(node) }.getOrDefault(false).not()) return false
        val window=windows.getOrPut(host){Window(host).also{
            host.addOnAttachStateChangeListener(it)
            if(host.isAttachedToWindow)it.onViewAttachedToWindow(host)
        }}
        val old=window.layers[node]
        val layer=old?.takeIf{it.original==original && it.role==role} ?: Layer(original,enabled,attached,reveal,role,position).also{
            old?.restore();window.layers[node]=it
        }
        layer.width=w.roundToInt();layer.height=h.roundToInt()
        val painted=runCatching{layer.refresh(node,host,window.source())}.getOrDefault(false)
        if(!painted || !layer.render.hasDisplayList()) return false
        return runCatching { canvas.drawRenderNode(layer.render); true }.getOrDefault(false)
    }
    fun hasActiveLayer(host: View,node: Any): Boolean = windows[host]?.layers?.get(node)?.active==true
    fun forget(node: Any) { windows.values.toList().forEach { window ->
        window.layers.remove(node)?.let { runCatching { it.restore() } }
    } }
    fun release() { motionReports=0;revealReports=0;commitReports=0;windows.keys.toList().forEach { view -> windows[view]?.stop(view,true) } }
}
