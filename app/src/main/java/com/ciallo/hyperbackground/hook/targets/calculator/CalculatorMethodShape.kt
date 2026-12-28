package com.ciallo.hyperbackground.hook.targets.calculator

import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object CalculatorMethodShape {
    fun isBind(method: Method, holder: Class<*>): Boolean =
        !Modifier.isStatic(method.modifiers) && !method.isBridge && method.returnType == Void.TYPE &&
        method.parameterCount == 2 && holder.isAssignableFrom(method.parameterTypes[0]) &&
        method.parameterTypes[1] == Int::class.javaPrimitiveType
}
