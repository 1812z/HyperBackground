package com.ciallo.hyperbackground.hook.targets.settings.home

import org.junit.Assert.*
import org.junit.Test

class HomeTileTextTest {
    @Test fun ordinaryCardsUseSameSliderHeightRegardlessOfSpan() {
        val plan = HomeTilePlan.build(listOf(1,1,1,null))
        assertArrayEquals(intArrayOf(1,1,2,2),plan.spans)
        for (i in 0..2) assertEquals(68,HomeTileText.tileHeight(68,52,true))
        assertEquals(52,HomeTileText.tileHeight(68,52,false))
    }
    @Test fun halfWidthTextIsCompactButNotHidden() {
        assertTrue(HomeTileText.titleScale(true) < HomeTileText.titleScale(false))
        assertTrue(HomeTileText.titleScale(true) >= .8f)
        assertTrue(HomeTileText.subtitleScale(true) >= .8f)
    }
    @Test fun emptyOrInvisibleSubtitleDoesNotReserveHeight() {
        assertFalse(HomeTileText.hasSubtitle(true,false,true,false))
        assertFalse(HomeTileText.hasSubtitle(false,true,false,true))
        assertTrue(HomeTileText.hasSubtitle(true,true,false,false))
        assertTrue(HomeTileText.hasSubtitle(false,false,true,true))
        // Native controller can clear/show a status independently of title rows.
        assertFalse(HomeTileText.hasSubtitle(false,false,true,false))
    }
}
