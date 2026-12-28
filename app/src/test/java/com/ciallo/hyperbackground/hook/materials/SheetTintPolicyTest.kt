package com.ciallo.hyperbackground.hook.materials

import com.ciallo.hyperbackground.hook.materials.dialog.SheetTintPolicy
import org.junit.Assert.*
import org.junit.Test

class SheetTintPolicyTest {
    @Test fun thirdLevelCardKeepsNativeColorAndNeverInflatesItsOpacity() {
        assertEquals(0x22ffffff,SheetTintPolicy.nativeAlpha(0xffffffff.toInt(),0x22001122))
        assertEquals(0x2233aaff,SheetTintPolicy.nativeAlpha(0xff33aaff.toInt(),0x22001122))
        assertEquals(0x24ffffff,SheetTintPolicy.nativeAlpha(0x24ffffff,0x66000000))
        assertEquals(0x00ffffff,SheetTintPolicy.nativeAlpha(0x24ffffff,0x00000000))
    }
    @Test fun nestedCardUsesOnlyRestrainedTintNotAnotherOpaqueMaterial() {
        assertEquals(0x22ffffff,SheetTintPolicy.innerTint(0x66ffffff))
        assertEquals(0x22242424,SheetTintPolicy.innerTint(0x66242424))
        assertEquals(0x55123456,SheetTintPolicy.innerTint(0xff123456.toInt()))
    }
    @Test fun transparencyDoesNotGetForcedToNativeWhiteOrBlack() {
        assertEquals(0x00ffffff,SheetTintPolicy.innerTint(0x00ffffff))
        assertEquals(0x00123456,SheetTintPolicy.innerTint(0x00123456))
    }
}
