package com.ciallo.hyperbackground.hook.materials.liquid

import kotlin.math.abs

/**
 * Last recorded display-list geometry, not the last observed position.
 * Comparing recorded corners in output pixels avoids tiny float noise while still
 * accumulating small translations/scale changes until a new draw actually records them.
 */
internal class BackdropRecording {
    private val recorded = FloatArray(12)
    var hasRecording = false
        private set

    fun changed(cornersAndViewport: FloatArray): Boolean {
        if (!hasRecording) return true
        for (i in recorded.indices) {
            if (abs(recorded[i] - cornersAndViewport[i]) > .10f) return true
        }
        return false
    }

    fun mark(cornersAndViewport: FloatArray) {
        cornersAndViewport.copyInto(recorded, endIndex = recorded.size)
        hasRecording = true
    }

    fun clear() { hasRecording = false }
}
