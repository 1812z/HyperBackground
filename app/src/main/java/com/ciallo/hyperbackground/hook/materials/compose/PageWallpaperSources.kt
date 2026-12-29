package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Module-owned static media only. Unlike the card sampler, page painting can
 * reproduce the actual ImageView filter and its parent's alpha/blur separately. */
internal object PageWallpaperSources {
    data class Source(val layer: View,val image: ImageView,val blur: Float)
    private data class Entry(val image: WeakReference<ImageView>,val blur: Float)
    private val layers=WeakHashMap<View,Entry>()
    fun publish(layer: View,image: ImageView,blur: Float) {
        if(image.parent===layer) layers[layer]=Entry(WeakReference(image),blur.coerceAtLeast(0f))
    }
    fun remove(layer: View) { layers.remove(layer) }
    fun source(host: View): Source? {
        var branch=host
        while(true) {
            val group=branch.parent as? ViewGroup ?: return null
            var best=-1
            var found: Source?=null
            for ((layer,entry) in layers) {
                if(layer.parent!==group || !layer.isShown || layer.alpha<=0f) continue
                val index=group.indexOfChild(layer)
                if(index<=best || index>=group.indexOfChild(branch)) continue
                val image=entry.image.get() ?: continue
                val drawable=image.drawable as? BitmapDrawable ?: continue
                if(image.parent!==layer || !image.isShown || image.width<=0 || image.height<=0 ||
                    drawable.bitmap.isRecycled) continue
                best=index
                found=Source(layer,image,entry.blur)
            }
            if(found!=null)return found
            branch=group
        }
    }
}
