package com.ciallo.hyperbackground.hook.targets.health

import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.util.Log
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Field

/** Read only the UI fill actually consumed by React's native drawable. The color
 * prop can be set before attachment or through optimized RN prop dispatch; replay
 * it from the verified owner when the captured setter has no reliable value. */
internal object HealthRnFillAccess {
    private data class Access(val backdrop: Field, val fill: Field)
    private var access: Access? = null

    fun resolve(react: Class<*>, ownerField: Field, loader: ClassLoader, onReady: () -> Unit) {
        if (access != null || !Drawable::class.java.isAssignableFrom(ownerField.type) ||
            ownerField.declaringClass !== react) return
        val type = ownerField.type
        val shape = VerifiedMethodShape(type, Void.TYPE, arrayOf(Int::class.javaPrimitiveType!!), Int::class.javaPrimitiveType)
        VerifiedMethodCache.resolve("health-rn-fill-v1", type, loader, shape, { true }, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { bridge ->
                val owner = bridge.getClassData(react) ?: return@use null
                val update = owner.methods.singleOrNull {
                    it.name == "setBackgroundColor" && it.paramTypeNames == listOf("int") && it.returnTypeName == "void"
                } ?: return@use null
                // Follow the supported RN background setter to its exact concrete
                // drawable's void(int) setter (obfuscated in the shipping APK).
                val target = update.invokes.distinctBy { it.descriptor }.singleOrNull {
                    it.className == type.name && it.paramTypeNames == listOf("int") && it.returnTypeName == "void"
                } ?: return@use null
                val data = bridge.getClassData(type) ?: return@use null
                val method = data.methods.singleOrNull { it.descriptor == target.descriptor } ?: return@use null
                if (method.invokes.none { it.name == "invalidateSelf" && it.paramTypeNames.isEmpty() }) return@use null
                val field = method.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                    it.className == type.name && it.typeName == "int"
                } ?: return@use null
                // The concrete draw implementation consumes this same field. No other
                // obfuscated int (alpha, layout direction, border state) is accepted.
                if (data.methods.none { m -> m.paramTypeNames == listOf("android.graphics.Canvas") &&
                        m.returnTypeName == "void" && m.usingFields.any { it.field.descriptor == field.descriptor } &&
                        m.invokes.any { it.className == "android.graphics.Paint" && it.name == "setColor" } }) return@use null
                VerifiedMembers(method.getMethodInstance(loader), field.getFieldInstance(loader))
            }
        }) { verified ->
            val fill = verified.field ?: return@resolve
            access = Access(ownerField, fill)
            Log.i("HyperBackground", "MiFitness RN actual fill field verified")
            onReady()
        }
    }

    fun read(view: View): Int? {
        val owner = access ?: return null
        if (Looper.myLooper() !== Looper.getMainLooper() || view.javaClass !== owner.backdrop.declaringClass) return null
        return try {
            val drawable = owner.backdrop.get(view) as? Drawable ?: return null
            val current = view.background ?: return null
            // Verify exact owner. A detached/recycled/stale drawable cannot supply this fill.
            if (current !== drawable && (current !is LayerDrawable ||
                    (0 until current.numberOfLayers).none { current.getDrawable(it) === drawable })) return null
            owner.fill.getInt(drawable)
        } catch (_: ReflectiveOperationException) { null }
    }
}