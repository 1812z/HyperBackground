package com.ciallo.hyperbackground.hook.materials.dialog

import android.content.res.ColorStateList
import android.view.View
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Modify the native card fill only. AndroidX CardView keeps its own RoundRectDrawable
 * and corner radius; replacing it with a GradientDrawable breaks its state/outline. */
internal object SheetNativeCardFill {
    private class Access(val get:Method,val set:Method,val radius:Method)
    private val cache=WeakHashMap<Class<*>,Access?>()
    private fun access(v:View):Access? {
        val type=v.javaClass
        if(cache.containsKey(type))return cache[type]
        var ancestor:Class<*>?=type
        var confirmed=false
        while(ancestor!=null) {
            if(ancestor.name=="androidx.cardview.widget.CardView") { confirmed=true;break }
            ancestor=ancestor.superclass
        }
        val result=if(!confirmed)null else runCatching {
            val get=type.getMethod("getCardBackgroundColor")
            val set=type.getMethod("setCardBackgroundColor",ColorStateList::class.java)
            val radius=type.getMethod("getRadius")
            if(get.returnType!=ColorStateList::class.java || set.returnType!=Void.TYPE ||
                radius.returnType!=Float::class.javaPrimitiveType) null else Access(get,set,radius)
        }.getOrNull()
        cache[type]=result
        return result
    }
    fun radius(v:View):Float?=access(v)?.let { runCatching {
        (it.radius.invoke(v) as Number).toFloat().takeIf { r -> r.isFinite() && r>0f }
    }.getOrNull() }

    private fun same(a:Any?,b:ColorStateList):Boolean =
        a===b || a is ColorStateList && !a.isStateful && !b.isStateful && a.defaultColor==b.defaultColor

    class Lease internal constructor(private val getter:Method,private val setter:Method,
        private val original:ColorStateList,private val applied:ColorStateList) {
        fun current(v:View)=runCatching { same(getter.invoke(v),applied) }.getOrDefault(false)
        fun restore(v:View) { if(current(v))runCatching { setter.invoke(v,original) } }
    }

    fun apply(v:View, transform:(Int)->Int):Lease? {
        val a=access(v) ?: return null
        val native=runCatching { a.get.invoke(v) as? ColorStateList }.getOrNull() ?: return null
        val updated=colors(native,transform) ?: return null
        val result=runCatching { a.set.invoke(v,updated); same(a.get.invoke(v),updated) }.getOrDefault(false)
        if(!result) {
            runCatching { a.set.invoke(v,native) }
            return null
        }
        return Lease(a.get,a.set,native,updated)
    }

    /** Stateful fill colors must retain their exact state spec and each original RGB.
     * If the host does not expose that standard ColorStateList metadata, leave it native. */
    fun colors(native:ColorStateList,transform:(Int)->Int):ColorStateList? {
        if(!native.isStateful)return ColorStateList.valueOf(transform(native.defaultColor))
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            val states=ColorStateList::class.java.getMethod("getStates").invoke(native) as Array<IntArray>
            val colors=ColorStateList::class.java.getMethod("getColors").invoke(native) as IntArray
            if(states.size!=colors.size || colors.isEmpty())null
            else ColorStateList(states.map { it.clone() }.toTypedArray(),colors.map(transform).toIntArray())
        }.getOrNull()
    }
}
