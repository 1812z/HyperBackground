package com.ciallo.hyperbackground.hook.targets.calendar

import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.Executors
import org.luckypray.dexkit.DexKitBridge

/** The month tile was named e1 on one ROM. Its name and package are not a contract.
 * Validate the actual class inflated by *year_view*, not every class in the target APK. */
internal object CalendarYearResolver {
    private enum class Verdict { PENDING, ACCEPTED, REJECTED }
    private val cache = WeakHashMap<Class<*>, Verdict>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy { Executors.newSingleThreadExecutor { r ->
        Thread(r, "HB-CalendarLayout").apply { isDaemon = true }
    } }

    fun accepts(parent: ViewGroup, leaf: Class<*>): Boolean {
        synchronized(cache) { cache[leaf] }?.let { return it == Verdict.ACCEPTED }
        if (!View::class.java.isAssignableFrom(leaf) || ViewGroup::class.java.isAssignableFrom(leaf)) return false
        // Stable owner plus an exact repeated child shape already identifies the tiles without
        // scanning DEX. If either owner or superclass has changed, use the structural fallback.
        if (parent.javaClass.name == CalendarSchema.YEAR &&
            leaf.superclass == View::class.java && runCatching {
                leaf.getDeclaredMethod("onDraw", Canvas::class.java)
                leaf.declaredMethods.any { method -> !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE && method.parameterTypes.contentEquals(arrayOf(java.util.Calendar::class.java)) }
            }.getOrDefault(false)) {
            synchronized(cache) { cache[leaf] = Verdict.ACCEPTED }
            return true
        }
        val verdict = synchronized(cache) { cache[leaf] ?: run {
            cache[leaf] = Verdict.PENDING
            discover(leaf)
            Verdict.PENDING
        } }
        return verdict == Verdict.ACCEPTED
    }

    private fun discover(type: Class<*>) {
        worker.execute {
            val verified = runCatching {
                val loader = type.classLoader ?: return@runCatching false
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader, false).use { bridge ->
                    val data = bridge.getClassData(type) ?: return@use false
                    val painter = data.methods.singleOrNull { method ->
                        method.name == "onDraw" && method.returnTypeName == "void" &&
                            method.paramTypeNames == listOf("android.graphics.Canvas")
                    } ?: return@use false
                    val calls = painter.invokes.filter { it.className == "android.graphics.Canvas" }.map { it.name }.toSet()
                    "drawText" in calls && ("drawRoundRect" in calls || "drawCircle" in calls) &&
                        data.methods.any { it.paramTypeNames == listOf("java.util.Calendar") && it.returnTypeName == "void" }
                }
            }.getOrDefault(false)
            synchronized(cache) { cache[type] = if (verified) Verdict.ACCEPTED else Verdict.REJECTED }
            if (verified) main.post { CalendarHooks.refreshMaterials() }
        }
    }
}
