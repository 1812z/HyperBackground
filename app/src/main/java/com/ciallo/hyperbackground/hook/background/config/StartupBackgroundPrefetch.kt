package com.ciallo.hyperbackground.hook.background.config

import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.content.res.AssetFileDescriptor
import android.graphics.ImageDecoder
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.media.BackgroundImageLoader
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.StartupTiming
import java.util.concurrent.Callable
import java.util.concurrent.atomic.AtomicBoolean

/** Makes the real static image available while the host creates its UI, not before scope validation. */
internal object StartupBackgroundPrefetch {
    private val attempted = AtomicBoolean()

    // Settings can create its first View less than 100 ms after attach. Start the
    // static decode while hooks are being registered, using the process display metrics.
    fun requestSettings() {
        request(null, BackgroundContract.PACKAGE_SETTINGS)
    }

    fun request(base: Context?, packageName: String) {
        if ((base != null && base.packageName != packageName) || Application.getProcessName() != packageName ||
            HookRuntime.targetPackage != packageName) return
        // These have special activity-level background sources/authorization surfaces. Their
        // actual requested slot is not known at Application.attach; keep on-demand loading.
        val home = packageName == BackgroundContract.PACKAGE_SETTINGS
        val slot = if (home) BackgroundContract.HOME else BackgroundContract.GLOBAL
        fun allowed() = home || globalWallpaperAllowedFor(packageName)
        if (packageName in setOf(BackgroundContract.PACKAGE_CONTACTS,
                BackgroundContract.PACKAGE_MMS, BackgroundContract.PACKAGE_PHONE, BackgroundContract.PACKAGE_ACCOUNT,
                BackgroundContract.PACKAGE_THEME_MANAGER, BackgroundContract.PACKAGE_MILINK)) return
        if (!attempted.compareAndSet(false, true) || !allowed()) return
        BackgroundImageLoader.prefetch {
            val clock = StartupTiming.start()
            val source = HookBackgroundSource.query(base, slot)
            // Only formats expected to contain a static frame. Do not pre-start video or
            // animate/decode GIFs separately, and do not request a new random selection.
            if (!source.exists || source.mime !in setOf("image/jpeg", "image/png", "image/jpg") ||
                !allowed()) return@prefetch
            val key = source.imageCacheKey()
            fun stillCurrent(): Boolean {
                if (!allowed()) return false
                val current = HookBackgroundSource.query(base, slot)
                return current.exists && current.imageCacheKey() == key && current.zoom == source.zoom
            }
            if (!stillCurrent()) return@prefetch
            val warmed = BackgroundImageLoader.warmStatic(
                base?.resources ?: Resources.getSystem(), key, source.zoom,
                source = { ImageDecoder.createSource(Callable {
                    AssetFileDescriptor(source.openFile(), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
                }) }, stillCurrent = ::stillCurrent,
            )
            StartupTiming.finish(if (warmed) "background_prefetch_ready" else "background_prefetch_skipped", clock)
        }
    }
}