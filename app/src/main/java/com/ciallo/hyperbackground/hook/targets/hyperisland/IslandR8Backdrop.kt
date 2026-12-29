package com.ciallo.hyperbackground.hook.targets.hyperisland

import android.graphics.Bitmap
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The shrunk AppCard still consumes a specific wallpaper-only backdrop local.
 * Keep it native until a replacement has a verified host and can own the whole
 * card. Do not turn off shared glass for dialogs, navigation or accent controls.
 */
internal object IslandR8Backdrop {
    private class Frame(val composer: Any) {
        var hasNativeBackdrop = false

    }

    private val scope = ThreadLocal<Frame>()
    fun nativeCard(): Boolean = scope.get()?.hasNativeBackdrop == true
    @Volatile private var active: (() -> Boolean)? = null
    fun isResolved() = active?.invoke() == true
    fun wallpaper(): Pair<Bitmap, Float>? = null

    private data class Abi(val card: Method, val consume: Method,
                           val backdrop: Field, val wallpaper: Field,
                           val image: Method, val bitmap: Method)

    private fun restore(loader: ClassLoader, names: List<String>): Abi? {
        if (names.size != 6) return null
        fun method(id: Int) = DexMethod(names[id]).getMethodInstance(loader).apply { isAccessible = true }
        fun field(id: Int) = DexField(names[id]).getFieldInstance(loader).apply { isAccessible = true }
        val a = Abi(method(0),method(1),field(2),field(3),method(4),method(5))
        val params = a.card.parameterTypes
        return a.takeIf {
            params.size == 13 && params[1] == Float::class.javaPrimitiveType &&
                params[11] == Int::class.javaPrimitiveType && params[12] == Int::class.javaPrimitiveType &&
                a.card.returnType == Void.TYPE && Modifier.isStatic(a.card.modifiers) &&
                a.consume.declaringClass.isAssignableFrom(params[10]) &&
                a.consume.parameterCount == 1 && a.consume.returnType == Any::class.java &&
                !Modifier.isStatic(a.consume.modifiers) && a.backdrop.declaringClass == a.card.declaringClass &&
                a.backdrop != a.wallpaper && Modifier.isStatic(a.backdrop.modifiers) && Modifier.isStatic(a.wallpaper.modifiers) &&
                a.consume.parameterTypes[0].isAssignableFrom(a.backdrop.type) &&
                a.consume.parameterTypes[0].isAssignableFrom(a.wallpaper.type) &&
                !Modifier.isStatic(a.image.modifiers) && a.image.parameterCount == 0 &&
                Modifier.isStatic(a.bitmap.modifiers) &&
                a.bitmap.parameterTypes.contentEquals(arrayOf(a.image.returnType)) && a.bitmap.returnType == Bitmap::class.java
        }
    }

    private fun discover(loader: ClassLoader): List<String>? {
        System.loadLibrary("dexkit")
        return DexKitBridge.create(loader, false).use { b ->
            fun type(name: String) = Class.forName(name, false, loader)
            fun data(name: String) = b.getClassData(type(name)) ?: error("Missing declaration")
            fun literal(s: String) = b.findMethod(FindMethod.create().matcher { usingStrings(s) })
                .filter { s in it.usingStrings }
            val decode = literal("Unable to obtain android.graphics.Bitmap")
                .singleOrNull { Modifier.isStatic(it.modifiers) &&
                    it.returnTypeName == "android.graphics.Bitmap" && it.paramTypeNames.size == 1 } ?: return null
            val imageType = decode.paramTypeNames.single()
            // R8 inlines AppWallpaperState construction into remember. The only
            // AtomicFile-bearing owner written by the app_wallpaper.webp creator
            // must have the actual ImageBitmap getter consumed by the renderer.
            val persist = literal("app_wallpaper.webp")
                .singleOrNull { it.invokes.any { c -> c.className == "android.util.AtomicFile" && c.name == "<init>" } }
                ?: return null
            val owner = persist.usingFields.map { it.field }.distinctBy { it.descriptor }
                .filter { !Modifier.isStatic(it.modifiers) && it.typeName == "android.util.AtomicFile" }
                .map { it.className }.distinct().singleOrNull() ?: return null
            val image = data(owner).methods.singleOrNull { !Modifier.isStatic(it.modifiers) &&
                it.paramTypeNames.isEmpty() && it.returnTypeName == imageType } ?: return null
            val renderer = b.findMethod(FindMethod.create().matcher {
                returnType("void"); paramTypes(owner,null,null,"int")
            }).singleOrNull { it.invokes.any { c -> c.descriptor == image.descriptor } &&
                it.invokes.any { c -> c.className == "android.graphics.ColorMatrixColorFilter" && c.name == "<init>" } }
                ?: return null
            val composer = renderer.paramTypeNames[2]
            val mod = renderer.paramTypeNames[1]
            val host = b.findMethod(FindMethod.create().matcher {
                returnType("void"); paramTypes(mod,mod,"boolean",null,composer,"int","int")
            }).singleOrNull { it.invokes.any { c -> c.descriptor == renderer.descriptor } &&
                it.invokes.any { c -> c.descriptor == image.descriptor } } ?: return null
            val glass = literal("GlassMaterial(blurRadius=").singleOrNull { it.name == "toString" } ?: return null
            val colors = literal("CardColors(color=").singleOrNull {
                it.name == "toString" && ", contentColor=" in it.usingStrings } ?: return null
            val card = data(host.className).methods.singleOrNull { it.paramTypeNames.size == 13 &&
                it.paramTypeNames[0] == mod && it.paramTypeNames[1] == "float" &&
                it.paramTypeNames[3] == colors.className && it.paramTypeNames[10] == composer &&
                it.invokes.any { c -> c.returnTypeName == mod && glass.className in c.paramTypeNames } }
                ?: return null
            val consume = card.invokes.distinctBy { it.descriptor }.singleOrNull { c ->
                c.className == composer && c.returnTypeName == "java.lang.Object" && c.paramTypeNames.size == 1 &&
                    host.invokes.any { it.descriptor == c.descriptor } } ?: return null
            val localBase = type(consume.paramTypeNames.single())
            fun locals(method: org.luckypray.dexkit.result.MethodData, holder: String) =
                method.usingFields.map { it.field }.distinctBy { it.descriptor }.filter {
                    it.className == holder && Modifier.isStatic(it.modifiers) &&
                        localBase.isAssignableFrom(type(it.typeName))
                }
            // R8 references the actual static locals directly. One of WallpaperCardHost's
            // own locals is shared with AppCard, and the state-image owner's render facade
            // contributes a single wallpaper local to that host.
            val provided = locals(host,host.className).map { it.descriptor }
            val backdrop = locals(card,host.className).singleOrNull { it.descriptor in provided } ?: return null
            val wallpaper = locals(host,renderer.className).singleOrNull() ?: return null
            if (backdrop.descriptor == wallpaper.descriptor) return null
            listOf(card.descriptor,consume.descriptor,backdrop.descriptor,wallpaper.descriptor,image.descriptor,decode.descriptor)
        }
    }

    fun install(loader: ClassLoader, domain: MaterialHookDomain) {
        val token = domain.generation
        VerifiedMethodCache.resolveNames("island-r8-card-backdrop-v1", { domain.isCurrent(token) },
            { restore(loader,it) }, { discover(loader) }) { a ->
            val module = HookRuntime.module()
            domain.hook(module,a.card).intercept { chain ->
                val previous = scope.get()
                val composer = chain.getArg(10) ?: return@intercept chain.proceed()
                scope.set(Frame(composer))
                try { chain.proceed() } finally {
                    if (previous == null) scope.remove() else scope.set(previous)
                }
            }
            domain.hook(module,a.consume).intercept { chain ->
                val result = chain.proceed()
                val frame = scope.get() ?: return@intercept result
                if (chain.thisObject !== frame.composer) return@intercept result
                if (chain.getArg(0) !== a.backdrop.get(null)) return@intercept result
                frame.hasNativeBackdrop = result != null
                // No process-global/Activity bitmap cache. Only the exact wallpaper local
                // behind this native backdrop can be read; no screen capture or foreground.
                // Until full source brightness is semantically recovered from R8, retain
                // the native card and do not expose a falsely matched bitmap.
                result
            }
            active = { domain.isCurrent(token) }
            HookRuntime.log("[HyperBackground] MIUIX native AppCard detection installed")
        }
    }
}
