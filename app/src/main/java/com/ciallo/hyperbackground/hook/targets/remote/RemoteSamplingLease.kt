package com.ciallo.hyperbackground.hook.targets.remote

import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.reflect.Method

/**
 * A detached GlassNode can set shader parameters but cannot register MiBlur use with its
 * ViewRootImpl. On the verified OEM framework the window renderer enables sampling iff
 * BOTH attached container/element sets are nonempty (ViewRootImpl.recordMiBlurUsedStatus).
 * Register one real native panel ancestor as a zero-radius sampling-only carrier.
 * No material type, tint, outline, padding, layout or input state is changed.
 */
internal class RemoteSamplingLease private constructor(private val host:View,
    private val api:Api?, private val container:Int, private val element:Int) {
    fun release(){
        val a=api ?:return
        // Restore only the values still attributable to this lease.
        runCatching{
            if(a.getElement.invoke(host)==1)a.setElement.invoke(host,element)
            if(a.getContainer.invoke(host)==1)a.setContainer.invoke(host,container)
        }
    }
    private data class Api(val getContainer:Method,val getElement:Method,val getRadius:Method,
        val setContainer:Method,val setElement:Method)
    companion object {
        private val api:Api? by lazy {
            runCatching {
                val c=View::class.java
                Api(c.getMethod("getMiBackgroundBlurMode"),c.getMethod("getMiViewBlurMode"),
                    c.getMethod("getMiBackgroundBlurRadius"),
                    c.getMethod("setMiBackgroundBlurMode",Int::class.javaPrimitiveType),
                    c.getMethod("setMiViewBlurMode",Int::class.javaPrimitiveType))
            }.getOrNull()
        }
        private fun windowUsed(host:View):Boolean?=runCatching{
            val root=View::class.java.getDeclaredMethod("getViewRootImpl").apply{isAccessible=true}.invoke(host)
                ?:return@runCatching null
            root.javaClass.getDeclaredField("mMiBlurUsed").apply{isAccessible=true}.getBoolean(root)
        }.getOrNull()
        private fun hasNoVisualMaterial(view:View):Boolean=runCatching{
            val c=View::class.java
            val material=c.getDeclaredField("mMaterialType").apply{isAccessible=true}.getInt(view)
            val small=c.getDeclaredField("mGlassSmallRadius").apply{isAccessible=true}.getInt(view)
            val large=c.getDeclaredField("mGlassBigRadius").apply{isAccessible=true}.getInt(view)
            val colors=c.getDeclaredField("mColorModes").apply{isAccessible=true}.get(view) as? Collection<*>
            material==0 && small==0 && large==0 && colors?.isEmpty()==true
        }.getOrDefault(false)
        fun acquire(host:View):RemoteSamplingLease? {
            if(!host.isAttachedToWindow || !host.isHardwareAccelerated)return null
            val a=api ?:return null
            if(!hasNoVisualMaterial(host))return null
            val initial=runCatching{
                val container=a.getContainer.invoke(host) as Int
                val element=a.getElement.invoke(host) as Int
                val radius=a.getRadius.invoke(host) as Int
                if(radius!=0)return null
                if(container==1 && element==1 && windowUsed(host)==true){
                    HookRuntime.log("[HyperBackground] Remote sampling carrier already native-active")
                    return RemoteSamplingLease(host,null,container,element)
                }
                if(container!=0 || element!=0)return null
                container to element
            }.getOrNull() ?:return null
            val lease=RemoteSamplingLease(host,a,initial.first,initial.second)
            val accepted=runCatching{
                a.setContainer.invoke(host,1)
                a.setElement.invoke(host,1)
                val verified=a.getContainer.invoke(host)==1 && a.getElement.invoke(host)==1 &&
                    a.getRadius.invoke(host)==0 && hasNoVisualMaterial(host)
                val used=windowUsed(host)
                HookRuntime.log("[HyperBackground] Remote sampling carrier modeAccepted=$verified windowMiBlurUsed=$used")
                verified && used!=false
            }.getOrDefault(false)
            if(!accepted){lease.release();return null}
            return lease
        }
    }
}
