package com.ciallo.hyperbackground.hook.materials.bar

/** Stable public class identities and complete viewport checks; no fuzzy "tab" matching. */
internal object FloatingNavPolicy {
    const val STANDARD = "miuix.bottomnavigation.BottomNavigator"
    const val LEGACY = "miuix.navigator.bottomnavigation.BottomNavigationView"

    fun kind(names: Sequence<String>): Int = names.firstNotNullOfOrNull {
        when(it) { STANDARD -> 1; LEGACY -> 2; else -> null }
    } ?: 0

    fun covers(left:Float, top:Float, right:Float, bottom:Float, width:Int, height:Int):Boolean =
        width>0 && height>0 &&
            left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            left<=1f && top<=1f && right>=width-1f && bottom>=height-1f
}
