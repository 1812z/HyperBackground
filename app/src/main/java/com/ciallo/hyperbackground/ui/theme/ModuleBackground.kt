package com.ciallo.hyperbackground.ui.theme

import android.graphics.ImageDecoder
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.background.media.BackgroundImageLoader
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.ciallo.hyperbackground.ui.MainActivity

@Composable
internal fun MainActivity.ModuleBackground(revision: Int) {
    val file = remember(revision) { config.currentUiBackgroundFile() }
    if (!file.isFile) return
    val opacity = config.getInt(BackgroundContract.UI_BG_OPACITY, 100) / 100f
    val blur = config.getBoolean(BackgroundContract.UI_BG_BLUR_ENABLED, false)
    val radius = config.getInt(BackgroundContract.UI_BG_BLUR_RADIUS, 20).toFloat()
    val identity = "local:${file.path}:${file.length()}:${file.lastModified()}"
    val drawable by androidx.compose.runtime.produceState<android.graphics.drawable.Drawable?>(
        initialValue = null, key1 = identity,
    ) {
        val cached = BackgroundImageLoader.cached(resources, identity)
        if (cached != null) {
            value = cached
            return@produceState
        }
        val task = BackgroundImageLoader.load(resources, identity, source = {
            ImageDecoder.createSource(file)
        }) { result -> value = result.getOrNull() }
        awaitDispose { task.cancel(true) }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        onRelease = { (it.drawable as? AnimatedImageDrawable)?.stop() },
        update = { view ->
            if (view.drawable !== drawable) {
                (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(drawable)
                (drawable as? AnimatedImageDrawable)?.start()
            }
            view.alpha = opacity
            view.setRenderEffect(if (blur && radius > 0f)
                RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP) else null)
        },
    )
}
