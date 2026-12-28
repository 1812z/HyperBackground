package com.ciallo.hyperbackground.background.media

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.ciallo.hyperbackground.util.backgroundDecodeSize
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Decode off the UI thread; share pixels, never a mutable/animated Drawable between views. */
internal object BackgroundImageLoader {
    private val executor = Executors.newFixedThreadPool(2) { task ->
        Thread(task, "HyperBackground-Decode").apply { isDaemon = true }
    }
    // Serialize cache misses for the same image while allowing unrelated decodes in parallel.
    private val decodeLocks = Array(16) { Any() }
    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun maxEdge(resources: Resources, zoom: Int): Int {
        val metrics = resources.displayMetrics
        return (maxOf(metrics.widthPixels, metrics.heightPixels) *
            zoom.coerceIn(100, 200) / 100f).toInt().coerceAtLeast(1)
    }

    private fun key(resources: Resources, mediaKey: String, zoom: Int) =
        "$mediaKey:${maxEdge(resources, zoom)}"

    fun cached(resources: Resources, mediaKey: String, zoom: Int = 100): Drawable? =
        bitmaps.get(key(resources, mediaKey, zoom))?.let { BitmapDrawable(resources, it) }

    fun prefetch(action: () -> Unit) {
        executor.submit { runCatching { action() } }
    }

    /** Same cache and lock as demand loading: one decode of the selected static key. */
    fun warmStatic(resources: Resources, mediaKey: String, zoom: Int,
                   source: () -> ImageDecoder.Source, stillCurrent: () -> Boolean): Boolean {
        val lock = decodeLocks[key(resources, mediaKey, zoom).hashCode() and 15]
        return synchronized(lock) {
            if (!stillCurrent()) return@synchronized false
            if (cached(resources, mediaKey, zoom) != null) return@synchronized true
            val drawable = decode(resources, zoom, source)
            if (drawable !is BitmapDrawable || !stillCurrent()) return@synchronized false
            bitmaps.put(key(resources, mediaKey, zoom), drawable.bitmap)
            true
        }
    }

    private fun decode(resources: Resources, zoom: Int, source: () -> ImageDecoder.Source): Drawable =
        ImageDecoder.decodeDrawable(source()) { decoder, info, _ ->
            val (width, height) = backgroundDecodeSize(info.size.width, info.size.height, maxEdge(resources, zoom))
            decoder.setTargetSize(width, height)
        }

    fun load(
        resources: Resources,
        mediaKey: String,
        zoom: Int = 100,
        source: () -> ImageDecoder.Source,
        onResult: (Result<Drawable>) -> Unit,
    ): Future<*> = executor.submit {
        val lock = decodeLocks[key(resources, mediaKey, zoom).hashCode() and 15]
        val result = synchronized(lock) {
            if (Thread.currentThread().isInterrupted) return@submit
            runCatching {
                cached(resources, mediaKey, zoom) ?: decode(resources, zoom, source).also { drawable ->
                    // AnimatedImageDrawable carries playback/callback state and must stay view-local.
                    if (drawable is BitmapDrawable) bitmaps.put(key(resources, mediaKey, zoom), drawable.bitmap)
                }
            }
        }
        if (!Thread.currentThread().isInterrupted) onResult(result)
    }
}
