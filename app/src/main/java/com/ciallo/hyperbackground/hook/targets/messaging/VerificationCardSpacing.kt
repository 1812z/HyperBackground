package com.ciallo.hyperbackground.hook.targets.messaging

/** Outer material gap is independent of the native child-content padding. */
internal object VerificationCardSpacing {
    data class Axis(val margin: Int, val padding: Int)
    data class Padding(val top: Int, val bottom: Int)

    // The verified bookmarked-row style applies the entire vertical inset to the bottom.
    // Move exactly that native inset to the top; unknown layouts retain their own geometry.
    fun redistribute(top: Int, bottom: Int, nativeBottom: Int): Padding =
        if (nativeBottom > 0 && top == 0 && bottom == nativeBottom) Padding(bottom, top)
        else Padding(top, bottom)

    fun axis(originalMargin: Int, originalPadding: Int, targetMargin: Int): Axis {
        val margin = maxOf(originalMargin, targetMargin)
        return Axis(margin, originalPadding.coerceAtLeast(0))
    }
}
