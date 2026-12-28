package com.ciallo.hyperbackground.hook.targets.health

internal object HealthHomePolicy {
    const val PACKAGE = "com.mi.health"
    const val HOME = "com.xiaomi.fitness.main.MainActivity"
    const val COORDINATOR = "androidx.coordinatorlayout.widget.CoordinatorLayout"
    const val SWIPE = "androidx.swiperefreshlayout.widget.SwipeRefreshLayout"

    fun ownsProcess(packageName: String?, processName: String?) =
        packageName == PACKAGE && processName == PACKAGE

    fun ownsHome(activity: String?, secure: Boolean) = activity == HOME && !secure

    fun isNeutralOpaque(color: Int): Boolean {
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        return color ushr 24 >= 240 && maxOf(r, g, b) - minOf(r, g, b) <= 18
    }

    fun fillsViewport(w: Int, h: Int, cw: Int, ch: Int): Boolean =
        w > 0 && h > 0 && cw >= w * .98 && ch >= h * .98 &&
            cw <= w * 1.02 && ch <= h * 1.02

    fun isHealthOuterColor(color: Int): Boolean =
        color == 0xffffffff.toInt() || color == 0xff000000.toInt()

    // Actual HealthCard press animation interpolates these narrow color ranges.
    fun isGridCardColor(color: Int): Boolean {
        if (color ushr 24 != 255) return false
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        return (r in 242..255 && g == r && b == r) ||
            (r in 28..44 && g == r && b == r + 2)
    }

    fun isGridCell(w: Int, density: Float, x: Int, cellWidth: Int, cellHeight: Int,
                   cardWidth: Int, cardHeight: Int): Boolean {
        if (density <= 0f || w <= 0) return false
        val inset = 12f * density
        val gap = 10f * density
        val expected = (w - inset * 2 - gap) / 2
        fun near(a: Number, b: Float) = kotlin.math.abs(a.toFloat() - b) <= 3f
        return near(cellWidth, expected) && (near(x, inset) || near(x, inset + expected + gap)) &&
            near(cardWidth, expected) && cardHeight >= 220f * density - 3f &&
            near(cellHeight - cardHeight, gap)
    }

    // Verified HealthHome RN content tint, unlike its individually styled cards.
    fun isHealthContentColor(color: Int): Boolean =
        color == 0xfff6f7f9.toInt() || color == 0xff000000.toInt()

    fun isScrollBranch(w: Int, h: Int, cw: Int, ch: Int): Boolean =
        w > 0 && h > 0 && cw >= w * .98 && cw <= w * 1.02 &&
            ch >= h * .45 && ch <= h * 1.02

    fun isScrollContent(w: Int, h: Int, cw: Int, ch: Int): Boolean =
        w > 0 && h > 0 && cw >= w * .98 && cw <= w * 1.02 && ch >= h * .98

    // Check symbolic IDs and their owners, never a version-specific integer or an arbitrary ViewGroup.
    fun ownsSurface(type: String, id: String?, parentType: String?, parentId: String?,
                    hasAppBar: Boolean, hasContentFrame: Boolean): Boolean =
        type == COORDINATOR && id == "coordinatorLayout" &&
            parentType == SWIPE && parentId == "swipe_container" && hasAppBar && hasContentFrame
}