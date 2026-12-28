package com.ciallo.hyperbackground.hook.runtime.discovery

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** The resolver fixes owner and JVM types; the cache supplies names, never arbitrary classes. */
internal class VerifiedMethodShape(
    private val owner: Class<*>,
    private val returns: Class<*>,
    private val parameters: Array<Class<*>>,
    private val fieldType: Class<*>? = null,
) {
    fun resolve(methodName: String, fieldName: String): VerifiedMembers? = runCatching {
        if (methodName.isEmpty() || methodName.length > 256 || fieldName.length > 256) return null
        val method = owner.getDeclaredMethod(methodName, *parameters)
        if (Modifier.isStatic(method.modifiers) || method.returnType != returns) return null
        val field = if (fieldType == null) {
            if (fieldName.isNotEmpty()) return null
            null
        } else {
            owner.getDeclaredField(fieldName).takeIf { !Modifier.isStatic(it.modifiers) && it.type == fieldType }
                ?: return null
        }
        method.isAccessible = true
        field?.isAccessible = true
        VerifiedMembers(method, field)
    }.getOrNull()
}

internal data class VerifiedMembers(val method: Method, val field: Field? = null)