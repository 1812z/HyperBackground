package com.ciallo.hyperbackground.hook.targets.settings.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeGridLookupTest {
    @Test fun resolvesUniqueSetterFieldWithoutAGetter() {
        assertEquals("p",HomeGridLookup.select(setOf("p"),setOf("p","sizeCache"),setOf("p","indexCache")))
    }
    @Test fun failsClosedForWrittenButUnusedAndAmbiguousPolicies() {
        assertNull(HomeGridLookup.select(setOf("p"),setOf("p"),setOf("q")))
        assertNull(HomeGridLookup.select(setOf("p","q"),setOf("p","q"),setOf("p","q")))
    }
}
