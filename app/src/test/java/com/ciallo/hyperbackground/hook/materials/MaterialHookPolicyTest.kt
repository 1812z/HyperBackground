package com.ciallo.hyperbackground.hook.materials

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import org.junit.Assert.*
import org.junit.Test

class MaterialHookPolicyTest {
    @Test fun sheetMaskHookDoesNotRequirePageBlur() {
        fun policy(scoped: Boolean) = MaterialHookPolicy.resolve(
            scoped, true, false, false, false, false, false, sheetMaterial = true)
        assertEquals(MaterialHookPolicy(true, true, false), policy(true))
        assertEquals(MaterialHookPolicy(false, false, false), policy(false))
    }

    @Test fun allDisabledDoesNotSelectAnyMaterialFamily() {
        assertEquals(MaterialHookPolicy(false, false, false), MaterialHookPolicy.resolve(
            scoped = true, customCard = false, topButtonMaterial = false,
            topClear = false, topBlur = false, bottomClear = false, bottomGradient = false,
        ))
    }

    @Test fun scopeDisableOverridesEverySwitch() {
        assertEquals(MaterialHookPolicy(false, false, false), MaterialHookPolicy.resolve(
            scoped = false, customCard = true, topButtonMaterial = true,
            topClear = true, topBlur = true, bottomClear = true, bottomGradient = true,
        ))
    }

    @Test fun bottomGradientSuppressesTopBlurButBottomClearDoesNot() {
        val gradient = MaterialHookPolicy.resolve(true, false, false, false, true, false, true)
        assertEquals(MaterialHookPolicy(false, false, true), gradient)
        val bottomClear = MaterialHookPolicy.resolve(true, false, false, false, true, true, true)
        assertEquals(MaterialHookPolicy(false, true, true), bottomClear)
    }

    @Test fun topButtonAndCardConsumersAreIndependent() {
        assertEquals(MaterialHookPolicy(false, true, false),
            MaterialHookPolicy.resolve(true, false, true, false, false, false, false))
        assertEquals(MaterialHookPolicy(true, false, false),
            MaterialHookPolicy.resolve(true, true, false, false, false, false, false))
    }

    @Test fun offOnGenerationRejectsStaleWorkAndTransitionsOnlyOnce() {
        val domain = MaterialHookDomain()
        var installs = 0
        var cleanups = 0
        domain.enable { installs++ }
        val first = domain.generation
        domain.enable { installs++ }
        assertTrue(domain.isCurrent(first))
        domain.disable { cleanups++; assertFalse(domain.isCurrent(first)) }
        domain.disable { cleanups++ }
        assertEquals(1, cleanups)
        domain.enable { installs++ }
        assertEquals(2, installs)
        assertFalse(domain.isCurrent(first))
        assertTrue(domain.isCurrent(domain.generation))
    }
}