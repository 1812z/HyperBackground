package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import com.ciallo.hyperbackground.hook.materials.render.BionicsGlassMaterial
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSnapshot
import com.ciallo.hyperbackground.hook.materials.render.followedShader
import com.ciallo.hyperbackground.hook.materials.render.glassRadii
import kotlin.math.ceil
import kotlin.math.floor

/**
 * One shared wallpaper-only RenderNode per source/appearance. The old sparse
 * fixed-radius tap kernel gave spaced directional copies on large radii. Android's
 * continuous separable blur works on our isolated image node, not the window or
 * Compose display list. Card motion changes clipping/origin, not the sampled image.
 */
internal class ComposeSoftWallpaper {
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var edgeProgram: RuntimeShader? = null

    fun draw(canvas: Canvas, frame: RegisteredComposeWallpaper, x: Int, y: Int,
             width: Int,height: Int,radius: Float, density: Float, color: Int,
             config: SoftGlassParams, original: Int) {
        if (frame.bitmap.isRecycled) { canvas.drawColor(original); return }
        val snapshot = HyperLightSource.current(config)
        val shared = frame.soft.get(config,density,color,snapshot,frame)
        if (shared == null) { canvas.drawColor(original); return }
        val optics = shared.optics
        val save = canvas.save()
        try {
            canvas.translate(-x.toFloat(),-y.toFloat())
            val covers = frame.viewport.left <= x && frame.viewport.top <= y &&
                frame.viewport.right >= x+width && frame.viewport.bottom >= y+height
            if (!covers) canvas.drawColor(original)
            if (canvas.clipRect(frame.viewport)) canvas.drawRenderNode(shared.node)
        } finally { canvas.restoreToCount(save) }

        if (!config.highlight || optics.reflection == 0f) return
        // Draw only the optical lip, never displace or duplicate the blurred texture.
        val shader = edgeProgram ?: RuntimeShader(SOFT_EDGE_SHADER).also { edgeProgram = it }
        shader.setFloatUniform("size",width.toFloat(),height.toFloat())
        shader.setFloatUniform("radius",radius)
        shader.setFloatUniform("edgeTune",optics.edge,optics.refraction,optics.reflection,optics.direction)
        shader.setFloatUniform("edgePower",optics.edgePower)
        edgePaint.shader = shader
        canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),edgePaint)
    }
}

/** Scoped to the exact registered-frame revision. Old frames are collectible when
 * source/transform changes and their last card display list has been replaced. */
internal class SoftWallpaperFrames {
    data class Shared(val node: RenderNode,val optics: SoftWallpaperOptics)
    private data class Key(val config: SoftGlassParams,val density: Float,val tint: Int,val snapshot: HyperLightSnapshot?)
    // A few concurrent card styles may coexist. Keep memory bounded; do not discard
    // evicted RenderNodes while an older display list can still legally replay them.
    private val cache = object : LinkedHashMap<Key,Shared>(4,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key,Shared>?) = size > 3
    }
    fun get(config: SoftGlassParams,density: Float,color: Int,snapshot: HyperLightSnapshot?,
            frame: RegisteredComposeWallpaper): Shared? {
        val key = Key(config,density,color,snapshot)
        cache[key]?.let { return it }
        if (frame.bitmap.isRecycled || frame.viewport.isEmpty) return null
        val left = floor(frame.viewport.left).toInt()
        val top = floor(frame.viewport.top).toInt()
        val right = ceil(frame.viewport.right).toInt()
        val bottom = ceil(frame.viewport.bottom).toInt()
        val w = right-left; val h = bottom-top
        if (w !in 1..8192 || h !in 1..8192) return null
        val optics = SoftWallpaperOptics.from(config,density,color,snapshot)
        val texture = BitmapShader(frame.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            setLocalMatrix(Matrix(frame.matrix).apply { postTranslate(-left.toFloat(),-top.toFloat()) })
        }
        val shader = RuntimeShader(SOFT_COLOR_SHADER).apply {
            setInputShader("wallpaper",texture)
            setFloatUniform("tint",optics.tint[0],optics.tint[1],optics.tint[2],optics.tint[3])
            setFloatUniform("colorTune",optics.saturation,optics.brightness,optics.softLight,optics.burn)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        val node = RenderNode("HyperBackground/ComposeWallpaper")
        node.setPosition(left,top,right,bottom)
        node.setClipToBounds(true)
        // Zero radius draws the source once with colour tuning, never a fake minimum blur.
        if (optics.blur > .01f) node.setRenderEffect(RenderEffect.createBlurEffect(optics.blur,optics.blur,Shader.TileMode.CLAMP))
        val record = node.beginRecording(w,h)
        try { record.drawRect(0f,0f,w.toFloat(),h.toFloat(),paint) } finally { node.endRecording() }
        return Shared(node,optics).also { cache[key] = it }
    }
}

/** Interpret documented parameter slots, without passing a proprietary shader to an arbitrary host. */
internal data class SoftWallpaperOptics(
    val blur: Float,val tint: FloatArray,val saturation: Float,val brightness: Float,
    val softLight: Float,val burn: Float,val edge: Float,val refraction: Float,
    val reflection: Float,val direction: Float,val edgePower: Float,
) {
    companion object {
        fun from(config: SoftGlassParams,density: Float,color: Int,external: HyperLightSnapshot?): SoftWallpaperOptics {
            val base = BionicsGlassMaterial.baseParams()
            val p = followedShader(base,config,external)
            val tint = if (external == null) {
                val c = BionicsGlassMaterial.materialTintColor(color,config)
                floatArrayOf((c ushr 16 and 255)/255f,(c ushr 8 and 255)/255f,
                    (c and 255)/255f,(c ushr 24)/255f)
            } else floatArrayOf(p[11],p[12],p[13],p[14]).map { it.coerceIn(0f,1f) }.toFloatArray()
            val blur = glassRadii(config,density,external).small.toFloat().coerceIn(0f,500f)
            return SoftWallpaperOptics(blur,tint,
                (p[5] + p[33]/100f).coerceIn(0f,2f),
                ((p[6]-base[6]) - (p[7]-base[7]) + p[34]/100f).coerceIn(-.5f,.5f),
                (p[4]/.15f*.035f).coerceIn(-.3f,.3f),
                (p[35]/100f).coerceIn(-.5f,.5f),
                ((p[19]/72f) * (p[21]/80f) * 4f*density).coerceIn(1f,32f*density),
                ((p[32]/3f) * 1.8f*density).coerceIn(0f,8f*density),
                if (config.highlight) (p[24]*p[23]/1.2f * .34f).coerceIn(-.65f,.65f) else 0f,
                if (config.highlight) (p[28]/1.8f).coerceIn(0f,2f) else 0f,
                (p[20]/3.8f).coerceIn(.35f,3f))
        }
    }
}

private const val SOFT_COLOR_SHADER = """
uniform shader wallpaper;
uniform float4 tint;
uniform float4 colorTune;
half4 main(float2 p) {
    half4 sampled = wallpaper.eval(p);
    float3 rgb = float3(sampled.rgb)/max(float(sampled.a),.001);
    float lum = dot(rgb,float3(.2126,.7152,.0722));
    rgb = mix(float3(lum),rgb,colorTune.x) + colorTune.y;
    rgb += (rgb-rgb*rgb)*colorTune.z;
    rgb -= colorTune.w*(1.0-rgb);
    rgb = clamp(mix(rgb,tint.rgb,tint.a),0.0,1.0);
    return half4(half3(rgb),1.0);
}
"""

private const val SOFT_EDGE_SHADER = """
uniform float2 size;
uniform float radius;
uniform float4 edgeTune;
uniform float edgePower;
float distanceToEdge(float2 p) {
    float2 h = size*.5;
    float r = min(radius,min(h.x,h.y));
    float2 q = abs(p-h)-h+r;
    return length(max(q,float2(0))) + min(max(q.x,q.y),0.0)-r;
}
half4 main(float2 p) {
    float width = min(edgeTune.x + edgeTune.y*.2,min(size.x,size.y)*.2);
    float depth = max(-distanceToEdge(p),0.0);
    float rim = pow(max(1.0-smoothstep(0.0,max(width,.1),depth),0.0),edgePower);
    float2 n = float2(distanceToEdge(p+float2(.5,0))-distanceToEdge(p-float2(.5,0)),
                      distanceToEdge(p+float2(0,.5))-distanceToEdge(p-float2(0,.5)));
    n /= max(length(n),.001);
    float facing = clamp(dot(n,float2(-.6,-.8)), -1.0,1.0);
    float glow = rim*edgeTune.z*(.28+facing*.72*edgeTune.w);
    float a = clamp(abs(glow),0.0,.55);
    return half4(half3(glow >= 0.0 ? a : 0.0),half(a));
}
"""
