package com.ciallo.hyperbackground.hook.targets.calendar

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/** Joint structural checks for the phone layouts in com.android.calendar 18.0.2.5.
 * Resource numbers and names of R8-generated time/month drawing classes are not stable. */
internal object CalendarSchema {
    private const val NS = "com.android.calendar.homepage."
    const val HOME = NS + "HomePageContainer"
    const val PANEL = "com.miui.calendar.view.MonthPanelContainer"
    const val MOTION = "com.miui.calendar.view.VerticalMotionFrameLayout"
    const val MONTH_LIST = NS + "MonthListLayout"
    const val YEAR_FRAME = NS + "YearFrameLayout"
    const val YEAR = NS + "YearView"
    const val MONTH_MOTION = "com.miui.calendar.view.MonthMotionContainer"
    const val WEEK_LAYOUT = "com.miui.support.cardview.CardView"

    fun yearTiles(view: ViewGroup): List<View> {
        if (view.childCount != 12) return emptyList()
        val first = view.getChildAt(0).javaClass
        if ((1 until 12).any { view.getChildAt(it).javaClass !== first }) return emptyList()
        if (!CalendarYearResolver.accepts(view, first)) return emptyList()
        return (0 until 12).map(view::getChildAt)
    }
}

internal class CalendarIds(private val root: View) {
    private val ids = HashMap<String, Int>()
    private fun id(name: String): Int = ids.getOrPut(name) {
        root.resources.getIdentifier(name, "id", "com.android.calendar")
    }
    fun find(view: View, name: String): View? = id(name).takeIf { it != 0 }?.let { view.findViewById(it) }
    fun matches(view: View, name: String) = view.id != View.NO_ID && view.id == id(name)

    fun direct(group: ViewGroup, name: String): View? {
        val target = id(name)
        if (target == 0) return null
        for (i in 0 until group.childCount) if (group.getChildAt(i).id == target) return group.getChildAt(i)
        return null
    }

    /** ViewPager2 retains offscreen pages: restrict work to physically visible page children. */
    fun pages(pager: View?, block: (View) -> Unit) {
        val recycler = (pager as? ViewGroup)?.getChildAt(0) as? ViewGroup ?: return
        if (pager.javaClass.name != "androidx.viewpager2.widget.ViewPager2") return
        for (i in 0 until recycler.childCount) {
            val page = recycler.getChildAt(i)
            if (CalendarViewport.visiblePage(page.left, page.top, page.right, page.bottom,
                recycler.scrollX, recycler.scrollY, recycler.width, recycler.height)) block(page)
        }
    }
}
