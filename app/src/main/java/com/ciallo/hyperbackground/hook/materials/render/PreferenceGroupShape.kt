package com.ciallo.hyperbackground.hook.materials.render

import kotlin.math.abs

// MIUIX PreferenceGroupRect has three independent position bits: start, interior, end.
// The FrameDecoration draw pass tests start and end independently to build asymmetric radii.
private const val GROUP_START = 1
private const val GROUP_INTERIOR = 2
private const val GROUP_END = 4
private const val GROUP_VALID_BITS = GROUP_START or GROUP_INTERIOR or GROUP_END

internal fun validPreferenceGroupFlags(type: Int): Boolean = type and GROUP_VALID_BITS == type
internal fun preferenceGroupTop(type: Int): Boolean = type and GROUP_START != 0
internal fun preferenceGroupBottom(type: Int): Boolean = type and GROUP_END != 0

internal fun sameGroupVerticalBounds(top: Float, bottom: Float, drawnTop: Float, drawnBottom: Float): Boolean =
    top.isFinite() && bottom.isFinite() && top < bottom && drawnTop.isFinite() && drawnBottom.isFinite() &&
        abs(top - drawnTop) < 0.01f && abs(bottom - drawnBottom) < 0.01f