package com.ciallo.hyperbackground.hook.targets.messaging

import org.junit.Assert.assertEquals
import org.junit.Test

class VerificationCardSpacingTest {
    @Test fun preservesNativeVerticalPaddingIndependentlyOfGap() {
        assertEquals(VerificationCardSpacing.Axis(3,12), VerificationCardSpacing.axis(0,12,3))
        assertEquals(VerificationCardSpacing.Axis(3,12), VerificationCardSpacing.axis(2,12,3))
    }
    @Test fun movesOnlyKnownNativeBottomInsetWithoutChangingTotalHeight() {
        assertEquals(VerificationCardSpacing.Padding(33,0), VerificationCardSpacing.redistribute(0,33,33))
        assertEquals(VerificationCardSpacing.Padding(33,0), VerificationCardSpacing.redistribute(33,0,33))
        assertEquals(VerificationCardSpacing.Padding(0,20), VerificationCardSpacing.redistribute(0,20,33))
        assertEquals(VerificationCardSpacing.Padding(12,33), VerificationCardSpacing.redistribute(12,33,33))
        assertEquals(VerificationCardSpacing.Padding(0,33), VerificationCardSpacing.redistribute(0,33,0))
    }
    @Test fun retainsExistingSpacingAndNeverMakesPaddingNegative() {
        assertEquals(VerificationCardSpacing.Axis(6,12), VerificationCardSpacing.axis(6,12,3))
        assertEquals(VerificationCardSpacing.Axis(3,1), VerificationCardSpacing.axis(0,1,3))
    }
}
