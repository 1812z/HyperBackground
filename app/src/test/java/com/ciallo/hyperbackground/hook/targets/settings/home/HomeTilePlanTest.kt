package com.ciallo.hyperbackground.hook.targets.settings.home

import com.ciallo.hyperbackground.background.config.SettingsHomeLayoutConfig as C
import org.junit.Assert.*
import org.junit.Test

class HomeTilePlanTest {
    @Test fun neverMovesRowsAcrossNativeGroupsOrFullRows() {
        val plan = HomeTilePlan.build(listOf(null, 7, 7, 7, null, 1, 2, 2, 2, 2, null))
        assertArrayEquals(intArrayOf(2,1,1,2,2,2,1,1,1,1,2),plan.spans)
        assertArrayEquals(intArrayOf(0,0,1,0,0,0,0,1,0,1,0),plan.columns)
    }
    @Test fun singletonEmptyAndSettingsBounds() {
        assertArrayEquals(intArrayOf(2),HomeTilePlan.build(listOf(6)).spans)
        assertEquals(0,HomeTilePlan.build(emptyList()).spans.size)
        assertEquals(56,C.height(-1)); assertEquals(112,C.height(Int.MAX_VALUE))
        assertEquals(C.DEFAULT_DP,C.height(C.DEFAULT_DP))
    }
}
