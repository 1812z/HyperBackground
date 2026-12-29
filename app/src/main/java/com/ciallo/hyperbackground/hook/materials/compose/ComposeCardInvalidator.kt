package com.ciallo.hyperbackground.hook.materials.compose

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Compose's native invalidateDraw helper, proven from the actual stock background
 * element updater. It invalidates a retained DrawModifier local layer rather than
 * requesting a full hierarchy scan, recomposition, or an Android View repaint only. */
internal class ComposeCardInvalidator(a: MiuixCardPaintAbi.Abi, domain: MaterialHookDomain) {
    private data class Resolution(val method: Method?)
    private var resolved = false
    private var method: Method? = null

    init {
        val token = domain.generation
        val loader = a.paint.declaringClass.classLoader
        if (loader == null) resolved = true
        else VerifiedMethodCache.resolveNames("miuix-card-native-invalidate-v1",{ domain.isCurrent(token) },
            { names ->
                if (names == listOf("unavailable")) Resolution(null)
                else names.singleOrNull()?.let { descriptor ->
                    val m = DexMethod(descriptor).getMethodInstance(loader).apply { isAccessible = true }
                    Resolution(m).takeIf {
                        Modifier.isStatic(m.modifiers) && m.returnType == Void.TYPE && m.parameterCount == 1 &&
                            a.pairs.all { p -> m.parameterTypes[0].isAssignableFrom(p.draw.declaringClass) }
                    }
                }
            }, {
                val descriptor = runCatching {
                    System.loadLibrary("dexkit")
                    DexKitBridge.create(loader,false).use { bridge ->
                        val coordinate = a.coordinator.type.name
                        val updates = a.pairs.map { p -> requireNotNull(bridge.getMethodData(p.update)) }
                        // Both verified card element updaters use the same invalidator;
                        // it resolves the node's coordinator by kind and recurses into
                        // the retained layer invalidation, not measure/semantics/input.
                        updates.first().invokes.distinctBy { it.descriptor }.singleOrNull { m ->
                            Modifier.isStatic(m.modifiers) && m.returnTypeName == "void" && m.paramCount == 1 &&
                                runCatching { a.pairs.all { p -> Class.forName(m.paramTypeNames.single(),false,loader)
                                    .isAssignableFrom(p.draw.declaringClass) } }.getOrDefault(false) &&
                                updates.all { update -> update.invokes.any { it.descriptor == m.descriptor } } &&
                                m.invokes.any { it.returnTypeName == coordinate && it.paramTypeNames.lastOrNull() == "int" } &&
                                m.invokes.any { call -> call.className == coordinate &&
                                    call.returnTypeName == "void" && call.paramCount == 0 &&
                                    call.invokes.any { next -> next.descriptor == call.descriptor } }
                        }?.descriptor
                    }
                }.getOrNull()
                listOf(descriptor ?: "unavailable")
            }) {
                method = it.method
                resolved = true
                HookRuntime.log("[HyperBackground] MIUIX card native invalidate resolved=${method != null}")
                // Source readiness and resolution can arrive in either order. A
                // single repaint wakes registered pending cards, never an idle loop.
                ComposeLiquidWindow.invalidateAppearance()
            }
    }
    /** null = cache/discovery pending; false = unknown or node detached. */
    fun request(node: Any): Boolean? {
        if (!resolved) return null
        val m = method ?: return false
        if (!m.parameterTypes[0].isInstance(node)) return false
        return runCatching { m.invoke(null,node); true }.getOrDefault(false)
    }
}
