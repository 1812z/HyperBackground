package com.ciallo.hyperbackground.hook.materials.lifecycle

import android.os.Handler
import android.os.Looper
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable

internal object MaterialHookDomains {
    val card = MaterialHookDomain()
    val top = MaterialHookDomain()
    val bottom = MaterialHookDomain()
}

/**
 * A single optional, high-frequency hook family. Config reconciliation is posted to the UI
 * thread; neither the local bookkeeping lock nor an Xposed callback is held during unhook.
 * A stale chain or a delayed registration cannot reactivate a disabled generation.
 */
internal class MaterialHookDomain {
    private val lock = Any()
    private val handles = ArrayList<HookHandle>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val callbackGeneration = ThreadLocal<Long>()

    @Volatile private var epoch = 0L
    @Volatile private var active = false
    val generation: Long get() = epoch
    val isActive: Boolean get() = active

    fun isCurrent(token: Long): Boolean = active && epoch == token

    fun enable(install: () -> Unit) {
        synchronized(lock) {
            if (active) return
            epoch++
            active = true
        }
        install()
    }

    fun disable(cleanup: () -> Unit) {
        val old = synchronized(lock) {
            if (!active) return
            active = false
            epoch++
            handles.toList().also { handles.clear() }
        }
        try {
            cleanup()
        } finally {
            // A failing initial install may still be inside Xposed's package callback.
            // Always defer native unhook, even though cleanup itself is serialized on main.
            if (old.isNotEmpty()) main.post {
                old.asReversed().forEach { runCatching { it.unhook() } }
            }
        }
    }

    fun hook(module: XposedModule, executable: Executable): HookBuilder {
        val token = callbackGeneration.get() ?: generation
        check(isCurrent(token)) { "Inactive material hook generation" }
        val builder = module.hook(executable)
        return object : HookBuilder {
            override fun setPriority(priority: Int): HookBuilder {
                builder.setPriority(priority)
                return this
            }

            override fun setExceptionMode(mode: ExceptionMode): HookBuilder {
                builder.setExceptionMode(mode)
                return this
            }

            override fun setId(id: String?): HookBuilder {
                // Hook ids were added in 102; 101 does not need them for owned handles.
                if (module.apiVersion >= XposedInterface.API_102) {
                    runCatching { builder.setId(id) }
                }
                return this
            }

            override fun intercept(hooker: Hooker): HookHandle {
                check(isCurrent(token)) { "Inactive material hook generation" }
                val handle = builder.intercept { chain ->
                    if (!isCurrent(token)) return@intercept chain.proceed()
                    val previous = callbackGeneration.get()
                    callbackGeneration.set(token)
                    try {
                        hooker.intercept(chain)
                    } finally {
                        if (previous == null) callbackGeneration.remove()
                        else callbackGeneration.set(previous)
                    }
                }
                val accepted = synchronized(lock) {
                    if (isCurrent(token)) {
                        handles.add(handle)
                        true
                    } else false
                }
                if (!accepted) {
                    // Installation can finish during a native callback. Unhook only after
                    // returning to the UI queue, never while the framework is dispatching it.
                    main.post { runCatching { handle.unhook() } }
                }
                return handle
            }
        }
    }
}