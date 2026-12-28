package com.ciallo.hyperbackground.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SliderCommitValueTest {
    @Test
    fun numericEntryCommitsNewValueBeforeRecomposition() {
        val state = SliderCommitValue(20f)
        var changed = 20f
        var saved = 20f
        state.change(73.5f) { changed = it }
        state.finish { saved = it }

        assertEquals(73.5f, changed, 0f)
        assertEquals(73.5f, saved, 0f)
    }

    @Test
    fun rapidDragAndFinishCommitTheLastEvent() {
        val state = SliderCommitValue(0f)
        val changes = mutableListOf<Float>()
        state.change(25f) { changes.add(it) }
        state.change(34f) { changes.add(it) }
        state.finish { changes.add(it) }

        assertEquals(listOf(25f, 34f, 34f), changes)
    }
}
