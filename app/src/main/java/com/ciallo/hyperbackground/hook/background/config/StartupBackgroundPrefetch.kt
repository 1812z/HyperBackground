package com.ciallo.hyperbackground.hook.background.config

import android.app.Application
import android.content.Context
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

    fun request(base: Context, packageName: String) {
        if (base.packageName != packageName || Application.getProcessName() != packageName ||
            HookRuntime.targetPackage != packageName) return
        // These have special activity-level background sources/authorization surfaces. Their
        // actual requested slot is not known at Application.attach; keep on-demand loading.
        if (packageName in setOf(BackgroundContract.PACKAGE_SETTINGS, BackgroundContract.PACKAGE_CONTACTS,
                BackgroundContract.PACKAGE_MMS, BackgroundContract.PACKAGE_PHONE, BackgroundContract.PACKAGE_ACCOUNT,
                BackgroundContract.PACKAGE_THEME_MANAGER, BackgroundContract.PACKAGE_MILINK)) return
        if (!attempted.compareAndSet(false, true) || !globalWallpaperAllowedFor(packageName)) return
        BackgroundImageLoader.prefetch {
            val clock = StartupTiming.start()
            val source = HookBackgroundSource.query(base, BackgroundContract.GLOBAL)
            // Only formats expected to contain a static frame. Do not pre-start video or
            // animate/decode GIFs separately, and do not request a new random selection.
            if (!source.exists || source.mime !in setOf("image/jpeg", "image/png", "image/jpg") ||
                !globalWallpaperAllowedFor(packageName)) return@prefetch
            val key = source.imageCacheKey()
            fun stillCurrent(): Boolean {
                if (!globalWallpaperAllowedFor(packageName)) return false
                val current = HookBackgroundSource.query(base, BackgroundContract.GLOBAL)
                return current.exists && current.imageCacheKey() == key && current.zoom == source.zoom
            }
            if (!stillCurrent()) return@prefetch
            val warmed = BackgroundImageLoader.warmStatic(
                base.resources, key, source.zoom,
                source = { ImageDecoder.createSource(Callable {
                    AssetFileDescriptor(source.openFile(), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
                }) }, stillCurrent = ::stillCurrent,
            )
            StartupTiming.finish(if (warmed) "background_prefetch_ready" else "background_prefetch_skipped", clock)
        }
    }
}