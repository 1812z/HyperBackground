package com.ciallo.hyperbackground.hook.targets.settings.home

import android.app.ActivityManager
import android.app.WallpaperManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.text.format.Formatter
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/** Settings-home read-only display data. Never read a device name chosen by the user,
 * account, per-app storage stats, the lock wallpaper or HyperBackground's image cache. */
internal object SettingsHomeDeviceData {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "hb-device-preview").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private var lastWallpaperId = -1
    private var thumbnail: Bitmap? = null
    private var advertisedRamBytes = 0L
    private var usableRamBytes = 0L
    private var storageBytes = 0L

    internal data class Display(val ram: String, val storage: String, val image: Bitmap?)

    fun load(panel: HomeDeviceInfoView) {
        val ref = WeakReference(panel)
        val app = panel.context.applicationContext ?: return
        io.execute {
            // Drops a recycled request before spending any time decoding a wallpaper.
            if (ref.get()?.active != true) return@execute
            if (advertisedRamBytes <= 0L && usableRamBytes <= 0L) runCatching {
                val info = ActivityManager.MemoryInfo()
                val am = app.getSystemService(ActivityManager::class.java) ?: return@runCatching
                am.getMemoryInfo(info)
                usableRamBytes = info.totalMem
                advertisedRamBytes = if (Build.VERSION.SDK_INT >= 34) info.advertisedMem else 0L
            }
            if (storageBytes <= 0L) storageBytes = runCatching {
                app.getSystemService(StorageStatsManager::class.java)?.getTotalBytes(StorageManager.UUID_DEFAULT) ?: 0L
            }.getOrDefault(0L)
            val label = HomeDeviceInfoPolicy.ramLabel(advertisedRamBytes, usableRamBytes, app.resources.configuration.locales[0])
            val display = Display(label, if (storageBytes > 0L) Formatter.formatShortFileSize(app, storageBytes)
                else "—", preview(app))
            main.post { ref.get()?.takeIf { it.active }?.update(display) }
        }
    }

    /** Use only the caller's ordinary public wallpaper access. Unlike getDrawable(),
     * getWallpaperFile does not quietly substitute the system's factory-default image. */
    private fun preview(context: Context): Bitmap? = runCatching {
        val wm = context.getSystemService(WallpaperManager::class.java) ?: return null
        if (!wm.isWallpaperSupported || wm.wallpaperInfo != null) return null
        val id = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        if (id > 0 && id == lastWallpaperId && thumbnail != null) return thumbnail
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, opt) }
        if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
        opt.inJustDecodeBounds = false
        opt.inSampleSize = HomeDeviceInfoPolicy.sampleSize(opt.outWidth, opt.outHeight)
        val decoded = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use {
            BitmapFactory.decodeFileDescriptor(it.fileDescriptor, null, opt)
        }
        if (id > 0 && id == wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)) {
            lastWallpaperId = id
            thumbnail = decoded
        }
        decoded
    }.getOrNull()
}
