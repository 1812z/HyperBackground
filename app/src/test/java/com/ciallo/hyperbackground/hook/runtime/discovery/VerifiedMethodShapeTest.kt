package com.ciallo.hyperbackground.hook.runtime.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VerifiedMethodShapeTest {
    private open class Parent { fun inherited(input: String) { input.length } }
    private class Owner : Parent() {
        @JvmField var alpha = 1f
        @JvmField var split = false
        fun painter(input: String) { input.length }
        fun value(input: String): Int = input.length
        companion object { @JvmStatic fun staticPainter(input: String) { input.length } }
    }
    private fun shape() = VerifiedMethodShape(Owner::class.java, Void.TYPE, arrayOf(String::class.java),
        Float::class.javaPrimitiveType)

    @Test fun resolvesStrictMembers() {
        val hit = shape().resolve("painter", "alpha")
        assertNotNull(hit)
        assertEquals(Owner::class.java, hit!!.method.declaringClass)
        assertEquals(Float::class.javaPrimitiveType, hit.field!!.type)
    }
    @Test fun invalidOrOutdatedNamesDoNotInstall() {
        for (name in listOf("missing", "", "inherited", "staticPainter", "value"))
            assertNull(shape().resolve(name, "alpha"))
        assertNull(shape().resolve("painter", "split"))
        assertNull(shape().resolve("painter", "gone"))
    }
    @Test fun methodOnlyNeverAcceptsAnExtraField() {
        val shape = VerifiedMethodShape(Owner::class.java, Void.TYPE, arrayOf(String::class.java))
        assertNotNull(shape.resolve("painter", ""))
        assertNull(shape.resolve("painter", "alpha"))
        assertNull(VerifiedMethodShape(Owner::class.java, Void.TYPE, emptyArray()).resolve("painter", ""))
    }
}