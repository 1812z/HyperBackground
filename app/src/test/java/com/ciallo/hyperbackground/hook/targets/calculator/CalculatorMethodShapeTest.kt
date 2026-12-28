package com.ciallo.hyperbackground.hook.targets.calculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculatorMethodShapeTest {
    open class Holder
    class Detail : Holder()
    class Obfuscated {
        fun x(holder: Detail, pos: Int) = Unit
        fun decoy(holder: Detail, pos: Int, payload: List<*>) = Unit
        fun different(first: String, pos: Int) = Unit
        fun result(holder: Detail, pos: Int) = pos
    }
    open class Generic<T : Holder> { open fun bind(value: T, pos: Int) = Unit }
    class Overridden : Generic<Detail>() { override fun bind(value: Detail, pos: Int) = Unit }
    @Test fun locatesOnlyExactBindingWithoutMethodName() {
        val matches = Obfuscated::class.java.declaredMethods.filter { CalculatorMethodShape.isBind(it,Holder::class.java) }
        assertEquals(listOf("x"), matches.map { it.name })
    }
    @Test fun skipsCompilerBridgeToPreventDoubleHook() {
        val methods = Overridden::class.java.declaredMethods
        assertTrue(methods.any { it.isBridge })
        assertEquals(1,methods.count { CalculatorMethodShape.isBind(it,Holder::class.java) })
    }
}
