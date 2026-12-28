package com.ciallo.hyperbackground.hook.runtime

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/** Bounded diagnostics: no per-view/frame tracing and no media names or calculator content. */
internal object StartupTiming {
    @Volatile var enabled = false
    @Volatile private var origin = 0L
    private val firstBackground = AtomicBoolean()
    private val firstMedia = AtomicBoolean()
    private val firstApplied = AtomicBoolean()
    fun initialize(debug: Boolean, began: Long) {
        enabled = debug
        origin = began
        firstBackground.set(false)
        firstMedia.set(false)
        firstApplied.set(false)
    }
    fun start(): Long = if (enabled) SystemClock.elapsedRealtimeNanos() else 0L
    fun finish(stage: String, began: Long) {
        if (began == 0L || !enabled) return
        val elapsed = (SystemClock.elapsedRealtimeNanos() - began) / 1000
        HookRuntime.log("[HBStartup] package=${HookRuntime.targetPackage} stage=$stage us=$elapsed")
    }
    inline fun <T> measure(stage: String, operation: () -> T): T {
        val t = start()
        try { return operation() } finally { finish(stage, t) }
    }
    fun mediaReady(start: Long, cacheHit: Boolean) {
        if (enabled && start != 0L && firstMedia.compareAndSet(false, true)) {
            finish(if (cacheHit) "first_media_cache_hit" else "first_media_load", start)
        }
    }
    fun backgroundApplied(start: Long) {
        if (enabled && start != 0L && firstApplied.compareAndSet(false, true)) finish("first_background_apply", start)
    }
    fun backgroundReady() {
        if (enabled && firstBackground.compareAndSet(false, true)) finish("first_background_ready", origin)
    }
}