package com.ciallo.hyperbackground.hook.targets.clock

import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import io.github.libxposed.api.XposedInterface.ExceptionMode
import org.luckypray.dexkit.DexKitBridge
import java.util.WeakHashMap

/** Clock recreates the outer gradient after native material updates and creates a second
 * gradient as a sibling during hide/show. Never mute the capsule, selected pill, or animator. */
internal object ClockBottomGradient {
    private val ghosts = WeakHashMap<GradientDrawable,Int>()
    fun install(type:Class<*>, loader:ClassLoader, refresh:(ViewGroup)->Unit, suppress:(ViewGroup)->Boolean) {
        if (type.name != "miuix.bottomnavigation.BottomNavigator" || !ViewGroup::class.java.isAssignableFrom(type)) return
        val domain = MaterialHookDomains.bottom
        val epoch = domain.generation
        fun bind(ghost:Boolean, m:VerifiedMembers) {
            val tag = if (ghost) "ghost" else "outer"
            domain.hook(HookRuntime.module(),m.method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("clock:bottom-gradient-"+tag).intercept { chain ->
                    val result = chain.proceed()
                    val v = chain.thisObject as? ViewGroup
                    if (v != null && domain.isCurrent(epoch)) {
                        if (!ghost) refresh(v)
                        else if (result is GradientDrawable && suppress(v)) {
                            ghosts[result] = result.alpha
                            result.alpha = 0
                        }
                    }
                    result
                }
        }
        for (ghost in listOf(false,true)) {
            val returnType = if (ghost) GradientDrawable::class.java else Void.TYPE
            val shape = VerifiedMethodShape(type,returnType,emptyArray())
            val plain = shape.resolve(if (ghost) "createGradientDrawable" else "applyOuterBackground","")
            if (plain != null) { bind(ghost,plain); continue }
            VerifiedMethodCache.resolve(if (ghost) "clock-bottom-ghost-v1" else "clock-bottom-outer-v1",
                type,loader,shape,{domain.isCurrent(epoch)},{
                    System.loadLibrary("dexkit")
                    DexKitBridge.create(loader,false).use { bridge ->
                        val data=bridge.getClassData(type) ?: return@use null
                        val candidate=data.methods.filter { m ->
                            m.returnTypeName == returnType.name && m.paramTypeNames.isEmpty() &&
                                m.invokes.any { it.className=="android.graphics.drawable.GradientDrawable" && it.name=="<init>" } &&
                                (ghost || (m.invokes.any { it.name=="setBackground" } && m.invokes.any { it.name=="setBackgroundColor" }))
                        }.singleOrNull() ?: return@use null
                        VerifiedMembers(candidate.getMethodInstance(loader))
                    }
                },{bind(ghost,it)})
        }
    }
    fun clear() {
        ghosts.toMap().forEach { (d,a) -> if (d.alpha == 0) d.alpha=a }
        ghosts.clear()
    }
}
