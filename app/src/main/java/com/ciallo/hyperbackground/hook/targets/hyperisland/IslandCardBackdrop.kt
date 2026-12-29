package com.ciallo.hyperbackground.hook.targets.hyperisland

import android.view.View
import android.graphics.Bitmap
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.runtime.HookRuntime

/** WallpaperCardHost provides an extra glassPanel behind Card. Disable only its
 * first card-glass query. Leave the shared wallpaper, top bars and dialogs alone. */
internal object IslandCardBackdrop {
    fun installR8(pkg: String?, loader: ClassLoader, domain: MaterialHookDomain) {
        if (pkg == "io.github.hyperisland") IslandR8Backdrop.install(loader,domain)
    }
    fun isNativeR8Card() = IslandR8Backdrop.nativeCard()
    fun isR8Resolved() = IslandR8Backdrop.isResolved()
    fun currentR8Wallpaper(): Pair<Bitmap, Float>? = IslandR8Backdrop.wallpaper()

    // Resolve only the app's own wallpaper composition local. Its Image uses ContentScale.Crop.
    fun wallpaperReader(pkg: String?, loader: ClassLoader): ((Any, Boolean) -> Pair<Bitmap, Float>?)? {
        if (pkg != "io.github.hyperisland") return null
        return runCatching {
            val state = loader.loadClass("io.github.hyperisland.compose.theme.AppWallpaperState")
            val local = loader.loadClass("io.github.hyperisland.compose.theme.AppWallpaperKt")
                .getMethod("getLocalAppWallpaper").invoke(null)
            val consume = loader.loadClass("androidx.compose.runtime.Composer")
                .getMethod("consume", loader.loadClass("androidx.compose.runtime.CompositionLocal"))
            val image = state.getMethod("getImage")
            val brightness = state.getMethod("getBrightness")
            val darkBrightness = state.getMethod("getDarkBrightness")
            val bitmap = loader.loadClass("androidx.compose.ui.graphics.AndroidImageBitmap_androidKt")
                .getMethod("asAndroidBitmap", image.returnType)
            val reader: (Any, Boolean) -> Pair<Bitmap, Float>? = read@{ composer, dark ->
                val wallpaper = consume.invoke(composer, local) ?: return@read null
                val pixels = image.invoke(wallpaper) ?: return@read null
                val normal = (brightness.invoke(wallpaper) as Long) / 100f
                val dim = if (dark) (darkBrightness.invoke(wallpaper) as Long) / 100f else 1f
                (bitmap.invoke(null, pixels) as Bitmap) to (normal * dim).coerceIn(0f, 1f)
            }
            reader
        }.getOrNull()
    }

    fun install(pkg: String?, loader: ClassLoader, domain: MaterialHookDomain,
                hostView: (Any) -> View?, eligible: (View) -> Boolean) {
        if (pkg != "io.github.hyperisland") return
        val methods = runCatching {
            val host = loader.loadClass("io.github.hyperisland.compose.component.AppCardKt")
                .declaredMethods.single { it.name == "WallpaperCardHost" && it.parameterCount == 7 }
            val enabled = loader.loadClass("io.github.hyperisland.compose.theme.UiGlassSettingsKt")
                .declaredMethods.single { it.name == "isGlassEnabled" && it.parameterCount == 4 &&
                    it.returnType == Boolean::class.javaPrimitiveType }
            host to enabled
        }.getOrNull() ?: return
        val pending = ThreadLocal<Any>()
        domain.hook(HookRuntime.module(), methods.first).intercept { chain ->
            val old = pending.get()
            pending.set(chain.getArg(4))
            try { chain.proceed() } finally {
                if (old == null) pending.remove() else pending.set(old)
            }
        }
        domain.hook(HookRuntime.module(), methods.second).intercept { chain ->
            val composer = pending.get()
            if (composer == null || composer !== chain.getArg(1)) return@intercept chain.proceed()
            pending.remove()
            val result = chain.proceed()
            if (result == true && runCatching { hostView(composer)?.let(eligible) == true }.getOrDefault(false))
                false else result
        }
    }
}
