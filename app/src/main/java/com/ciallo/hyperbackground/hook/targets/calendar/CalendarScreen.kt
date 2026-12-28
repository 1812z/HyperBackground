package com.ciallo.hyperbackground.hook.targets.calendar

import android.app.Activity
import android.animation.ValueAnimator
import android.graphics.Matrix
import android.graphics.RectF
import java.lang.ref.WeakReference
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ViewSwitcher
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook

internal class CalendarScreen(private val activity: Activity) {
    private val decor = activity.window.decorView
    private val ids = CalendarIds(decor)
    private val surfaces = CalendarSurfaces()
    private val touch = CalendarTouchBridge()
    private val yearTouch = CalendarTouchBridge()
    private var yearPlate: CalendarMonthPlate? = null
    private var yearFrame: View? = null
    private var yearNativePanel: View? = null
    private var yearNativeMotion: View? = null
    private var yearSelection = -1
    private var yearDirty = false
    private var material = false
    private var wallpaper = false
    private var watching = false
    private var scheduled = false
    private var lastLayout = ""
    private fun diagnostic(state: String) {
        if (lastLayout == state) return
        lastLayout = state
        com.ciallo.hyperbackground.hook.runtime.HookRuntime.log("[HyperBackground] Calendar surface " + state)
    }
    private val refresh = Runnable { scheduled = false; if (watching) scan() }
    private val layout = ViewTreeObserver.OnGlobalLayoutListener { scan() }
    private val scroll = ViewTreeObserver.OnScrollChangedListener { schedule() }
    private var monthOwner: View? = null
    private var weekOwner: View? = null
    private var previousVisibility = -1
    private var monthPager: View? = null
    private var weekHeader: View? = null
    private var weekGrid: View? = null
    private var weekPageRoot: View? = null
    private var dayRoot: View? = null
    private var deskDay = false
    private var deskCandidate: View? = null
    private val dayDiagnostics = HashSet<String>()
    private var weekTitle: View? = null
    private var motionRoot: View? = null
    private var sharedPlate: CalendarMonthPlate? = null
    private var sharedHost: FrameLayout? = null
    private val morph = CalendarMorphGeometry()
    private var animator = WeakReference<ValueAnimator>(null)
    private var morphEpoch = 0L
    private var morphFraction = 0f
    private var morphToWeek = false
    private var nativePending = false
    private var stableWeekRect: CalendarBounds? = null
    private var stableMonthRect: CalendarBounds? = null
    private val transform = Matrix()
    private val mapped = RectF()
    private var hostWidth = 0
    private var transitioning = false
    private var monthTop = true
    private var stableMonthBottom = -1
    private var stablePagerTranslation = 0f
    // Visibility-only native transitions need not fire a layout callback. This constant-size
    // check detects a page becoming visible, but never rescans the date grid each frame.
    private val preDraw = ViewTreeObserver.OnPreDrawListener {
        if (watching && material) {
            val annual = annualFingerprint()
            val annualOverlap = (annual and 3) == 3
            if (yearDirty || annual != yearSelection || (annualOverlap && surfaces.nativeWrites())) scan()
            yearPlate?.alpha = yearFrame?.alpha ?: 1f
            val visible = visibilityBits()
            val overlap = (visible and 3) == 3
            val motion = (visible and 4) == 0 && (overlap || weekMotion() || nativeRunning())
            val owns = !motion || CalendarViewport.monthOwnsTop(monthOpacity(), headerOpacity())
            if (nativePending || visible != previousVisibility || motion != transitioning || owns != monthTop ||
                (overlap && surfaces.nativeWrites())) scan()
            if (sharedPlate != null && transitioning) updateShared()
            else if (transitioning && monthTop) movePlate()
            plate?.alpha = if (transitioning) {
                if (monthTop) monthOpacity() else 0f
            } else minOf(handle?.alpha ?: 1f, monthOwner?.alpha ?: 1f, panel?.alpha ?: 1f)
        }
        true
    }
    // Check only the native page containers. Folme alpha changes do not always cause a
    // global layout, and the old year is still shown during its exit animation.
    private fun annualFingerprint(): Int {
        val year = yearFrame
        val month = yearNativePanel
        val yr = year?.isShown == true && year.alpha > .001f
        val mo = yearNativeMotion?.isShown == true && month?.isShown == true && month.alpha > .001f
        return (if (yr) 1 else 0) or (if (mo) 2 else 0) or
            (if (yr && mo && (month?.alpha ?: 0f) >= (year?.alpha ?: 0f)) 4 else 0)
    }

    fun yearLayoutChanged(view: View) {
        if (!watching || !material || view.rootView !== decor) return
        if (yearFrame?.isShown == true && ids.find(yearFrame ?: return, "view_pager") != null) {
            yearDirty = true
        }
    }

    private fun monthOpacity() = if (monthOwner?.isShown == true && monthPager?.isShown == true)
        (monthPager?.alpha ?: 0f).coerceIn(0f, 1f) else 0f
    private fun headerOpacity() = if (weekOwner?.isShown == true && weekHeader?.isShown == true)
        (weekHeader?.alpha ?: 0f).coerceIn(0f, 1f) else 0f
    private fun weekMotion() = effectiveVisible(weekOwner) && (
        weekGrid?.let { kotlin.math.abs(it.scaleX - 1f) > 0.001f || kotlin.math.abs(it.scaleY - 1f) > 0.001f } == true ||
        (weekHeader?.isShown == true && headerOpacity() < 0.999f))
    private val canvasTypes = java.util.WeakHashMap<Class<*>, Boolean>()
    private fun isCalendarCanvas(type: Class<*>): Boolean = canvasTypes.getOrPut(type) {
        generateSequence<Class<*>>(type) { it.superclass }.takeWhile { it != View::class.java }.any {
            runCatching { it.getDeclaredMethod("onDraw", android.graphics.Canvas::class.java) }.isSuccess
        }
    }

    private fun safeShape(view: View?): String {
        if (view == null) return "absent"
        val id = runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("-")
        return view.javaClass.name + "#" + id + ":" + view.width + "x" + view.height +
            (if (effectiveVisible(view)) ":visible" else ":hidden")
    }

    private fun effectiveVisible(view: View?): Boolean {
        var node = view ?: return false
        repeat(8) {
            if (node.visibility != View.VISIBLE || node.alpha <= .001f) return false
            node = node.parent as? View ?: return true
        }
        return true
    }
    private fun visibilityBits(): Int =
        (if (effectiveVisible(monthOwner)) 1 else 0) or (if (effectiveVisible(weekOwner)) 2 else 0) or
            (if (effectiveVisible(dayRoot) || effectiveVisible(deskCandidate)) 4 else 0)

    private var monthMargin = 0
    private var panel: View? = null
    private var motion: View? = null
    private var handle: View? = null
    private var plate: CalendarMonthPlate? = null
    private var oldClip: Rect? = null
    private var wroteClip = false
    private val coords = IntArray(2)
    private val temp = Rect()
    private val lastClip = Rect()

    fun start(withMaterial: Boolean, withWallpaper: Boolean) {
        if (material && !withMaterial) { endMonth(); endShared(); endYear(); surfaces.reset() }
        material = withMaterial
        wallpaper = withWallpaper
        if (!material && !wallpaper) { dispose(); return }
        if (!watching) {
            watching = true
            decor.viewTreeObserver.addOnGlobalLayoutListener(layout)
            decor.viewTreeObserver.addOnScrollChangedListener(scroll)
            decor.viewTreeObserver.addOnPreDrawListener(preDraw)
        }
        schedule()
    }

    fun afterSharedRefresh() = surfaces.afterSharedRefresh()

    private fun schedule() {
        if (!watching || scheduled) return
        scheduled = true
        decor.postOnAnimation(refresh)
    }

    private fun scan() {
        if (!watching) return
        surfaces.begin()
        val home = ids.find(decor, "home_root") as? ViewGroup
        // The tested phone fragment has exactly this hierarchy. Leave tablet/widget/detail
        // layouts to Xiaomi instead of picking unrelated views with shared resource names.
        val host = home?.parent as? FrameLayout
        if (home?.javaClass?.name != CalendarSchema.HOME || host == null) { diagnostic("home-unmatched"); endMonth(); endShared(); endYear(); surfaces.finish(); return }
        if (host.width != hostWidth) {
            hostWidth = host.width
            stableMonthRect = null; stableWeekRect = null
        }
        nativePending = false
        yearDirty = false
        val palette = DynamicCardBackgroundHook.palette.forContext(home.context)
        val group = material && palette.enabledFor(activity.packageName, ComponentKeys.GROUP_CARD)
        val standalone = material && palette.enabledFor(activity.packageName, ComponentKeys.STANDALONE_CARD)
        val nav = ids.direct(host, "bottom_navigator") as? ViewGroup
        val capsule = nav?.getChildAt(0) as? FrameLayout
        if (material && palette.enabledFor(activity.packageName, ComponentKeys.FLOATING_NAV_BAR) &&
            nav?.javaClass?.name == "com.android.calendar.homepage.CalendarBottomNavigator" &&
            capsule != null && capsule.height > 0) {
            surfaces.card(capsule, capsule.height / (2f * capsule.resources.displayMetrics.density))
        }
        if (wallpaper || group) {
            surfaces.clear(home)
            // FrameLayout wrapping the phone homepage and the known Activity content path.
            // Clear only neutral backgrounds, not the actual action buttons or navigation.
            var ancestor: View? = host
            repeat(6) {
                val level = ancestor ?: return@repeat
                if (level === decor) { ancestor = null; return@repeat }
                surfaces.clear(level)
                if (level.id == android.R.id.content) ancestor = null
                else ancestor = level.parent as? View
            }
        }
        yearFrame = ids.direct(host, "year_fragment_container")?.let { ids.find(it, "year_fragment") }?.takeIf {
            it.javaClass.name == CalendarSchema.YEAR_FRAME ||
                (it is FrameLayout && ids.find(it, "year_card_bg") != null && ids.find(it, "view_pager") != null)
        }
        yearNativeMotion = ids.direct(home, "month_motion_container")
        yearNativePanel = yearNativeMotion?.let { ids.find(it, "month_container") }
        yearSelection = annualFingerprint()
        val year = yearFrame?.takeIf { (yearSelection and 1) != 0 && (yearSelection and 4) == 0 }
        // Keep validated native fills transparent while both hierarchies participate in
        // the OEM year/month Folme handoff, independently of the decorative-face owner.
        if (yearFrame?.isShown == true && (group || wallpaper)) {
            primeYear(yearFrame ?: return)
            if (group || standalone) primeMonth(home, group, standalone)
        }
        if (year != null) {
            diagnostic("year material=" + group + " wallpaper=" + wallpaper)
            endMonth(); endShared()
            monthOwner = null; weekOwner = null; dayRoot = null; deskCandidate = null; monthPager = null; weekHeader = null; weekGrid = null
            previousVisibility = 0; transitioning = false; monthTop = true; animator.clear(); morph.reset()
            if (wallpaper || group) {
                surfaces.clear(year.parent as? View)
                surfaces.clear(year)
                surfaces.clear(ids.find(year, "year_card_bg"))
                surfaces.clear(ids.find(year, "view_pager"))
                surfaces.clear(ids.find(year, "month_motion_container"))
            }
            var yearMatched = false
            val density = year.resources.displayMetrics.density
            ids.pages(ids.find(year, "view_pager")) { page ->
                if (!group) return@pages
                val months = ids.find(page, "year_view") as? ViewGroup ?: return@pages
                // Keep semantic validation of the native year grid, but never attach material
                // to any of its twelve month leaves. Their native drawing and presses stay intact.
                val leaves = CalendarSchema.yearTiles(months)
                if (leaves.isEmpty()) return@pages
                val cardHost = ids.find(page, "year_card_container") as? ViewGroup ?: return@pages
                if (page !== cardHost) {
                    clearPath(page, cardHost)
                    surfaces.clear(page)
                }
                clearPath(cardHost, months)
                surfaces.clear(ids.find(cardHost, "nested_scrollview"))
                surfaces.clear(months)
                surfaces.clear(cardHost)
                yearMatched = true
            }
            if (group && yearMatched && host.width > 0 && host.height > 0) {
                // Year is natively match_parent; never derive card width from a scaled
                // or translated month leaf. The user explicitly wants native full width.
                val topInset = decor.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
                val lower = capsule?.takeIf { it.isShown }?.let { rect(it, host)?.top } ?: host.height
                val margin = (4f * density).toInt()
                val bounds = CalendarBounds(0, topInset + margin, host.width, minOf(host.height, lower) - margin)
                showYear(host, year, bounds)
            } else endYear()
        } else {
            endYear()
            val top = ids.direct(home, "month_motion_container") as? ViewGroup
            val m = top?.let { ids.direct(it, "motion_container") as? ViewGroup }
            val p = top?.let { ids.direct(it, "month_container") }
            if (top?.javaClass?.name != CalendarSchema.MONTH_MOTION || p?.javaClass?.name != CalendarSchema.PANEL ||
                m?.javaClass?.name != CalendarSchema.MOTION) { endMonth(); endShared(); surfaces.finish(); return }
            motionRoot = top
            weekTitle = ids.find(home, "week_header")
            // Native MonthMotionContainer reparents ListLayout between itself and the motion
            // frame during transitions. Inspect both sets of direct children, never all date cells.
            val lists = sequence {
                for (parent in arrayOf(m, top)) for (i in 0 until parent.childCount) {
                    val child = parent.getChildAt(i)
                    if (child is ViewGroup && child !== p && child !== m && child.isAttachedToWindow) yield(child)
                }
            }
            val week = lists.mapNotNull { ids.direct(it, "week_view_layout") }.firstOrNull {
                it is ViewGroup && ids.direct(it, "week_view_pager") != null
            }
            val monthList = lists.firstOrNull { ids.direct(it, "indicator_layout") != null && ids.direct(it, "list") != null }
            val indicator = monthList?.let { ids.find(it, "indicator_container") }
            // Native m0 inflates layout_view_day into its ListLayout and resolves the
            // ViewSwitcher recursively (not by a direct-child assumption). Anchor on that
            // actual switcher and its AllDayViewPager sibling; tolerate wrapping containers.
            val classicDay = lists.mapNotNull { owner ->
                val switcher = ids.find(owner, "day_switcher") as? ViewSwitcher ?: return@mapNotNull null
                val root = switcher.parent as? ViewGroup ?: return@mapNotNull null
                val allDay = ids.find(root, "all_day_view_pager") ?: return@mapNotNull null
                if (allDay.javaClass.name != "com.android.calendar.homepage.AllDayViewPager") return@mapNotNull null
                val current = switcher.currentView ?: return@mapNotNull null
                if (current is ViewGroup || !isCalendarCanvas(current.javaClass)) return@mapNotNull null
                root
            }.firstOrNull()
            // On the tested phone the Day navigation item is viewType 7: the native
            // DeskCalendar ViewStub is inflated inside MonthPanelContainer, not ListLayout.
            // Its RecyclerView uses MIUIX and shows a photo/date card plus ordinary event rows.
            val desk = ids.find(top, "desk_container_inflate") as? ViewGroup
            val deskList = desk?.let { ids.direct(it, "list") as? ViewGroup }
            val deskVerified = desk?.javaClass?.name == "com.android.calendar.homepage.fragment.DeskCalendar" &&
                deskList != null && isRecycler(deskList.javaClass)
            deskCandidate = if (deskVerified) desk else null
            deskDay = deskVerified && effectiveVisible(desk)
            val day = if (deskDay) desk else classicDay
            dayRoot = day
            val dayActive = effectiveVisible(day)
            if (dayActive && day != null && dayDiagnostics.add("matched")) {
                com.ciallo.hyperbackground.hook.runtime.HookRuntime.log("[HyperBackground] Calendar day match " +
                    safeShape(day) + " desk=" + deskDay + " content=" +
                    safeShape(if (deskDay) deskList else ids.find(day, "day_switcher")) +
                    " owner=" + safeShape(day.parent as? View))
            }
            monthOwner = monthList
            weekOwner = week
            monthPager = ids.find(p, "view_pager")
            // Find the page actually being animated by Xiaomi; the viewport only contains
            // one current week except for a real horizontal pager swipe.
            weekHeader = null
            weekGrid = null
            weekPageRoot = null
            ids.pages(week?.let { ids.find(it, "week_view_pager") }) { page ->
                if (weekGrid == null) {
                    weekGrid = ids.find(page, "events_view_container")
                    weekHeader = ids.find(page, "card_view")
                    weekPageRoot = weekGrid?.parent as? View
                }
            }
            previousVisibility = visibilityBits()
            transitioning = !dayActive && ((previousVisibility and 3) == 3 || weekMotion() || nativeRunning())
            if (!transitioning) animator.clear()
            monthTop = !transitioning || CalendarViewport.monthOwnsTop(monthOpacity(), headerOpacity())
            if (week != null) {

                if (wallpaper || group) {
                    surfaces.clear(top)
                    surfaces.clear(m)
                    surfaces.clear(week.parent as? View)
                    surfaces.clear(week)
                    surfaces.clear(ids.find(week, "week_view_pager"))
                    val recycler = (ids.find(week, "week_view_pager") as? ViewGroup)?.getChildAt(0)
                    surfaces.clear(recycler)
                }
                ids.pages(ids.find(week, "week_view_pager")) { page ->
                    val grid = ids.find(page, "events_view_container")
                    if (group && grid is FrameLayout && ids.find(page, "week_day_view") != null) {
                        // Dates, events, hour lines and hit testing still belong to the OEM Canvas.
                        // Week page header is an OEM HyperCardView painted solid by setCardBackgroundColor;
                        // put the material on the native page root, not under its opaque header.
                        val pageRoot = grid.parent as? ViewGroup ?: return@pages
                        clearPath(page, pageRoot)
                        if (page !== pageRoot) surfaces.clear(page)
                        surfaces.clear(ids.find(pageRoot, "card_view"), knownFill = true)
                        surfaces.clear(ids.find(pageRoot, "all_day_events_view_container"))
                        for (i in 0 until grid.childCount) surfaces.clear(grid.getChildAt(i))
                        val header = ids.find(pageRoot, "card_view") as? ViewGroup
                        val headerContent = header?.getChildAt(0)
                        surfaces.clear(ids.find(pageRoot, "week_day_view"))
                        surfaces.clearBeforeHidden(pageRoot)
                        surfaces.clearBeforeHidden(grid)
                        if (headerContent != null) surfaces.clearBeforeHidden(headerContent)
                    }
                }
            }
            if (dayActive && deskDay && desk != null && deskList != null) {
                if (wallpaper || group) {
                    listOf(home, top, p, m, desk, deskList, ids.find(home, "week_header"),
                        ids.find(home, "all_in_one_action_bar"), ids.find(home, "action_bar_stb"),
                        ids.find(p, "month_top_mask_view")).forEach { surfaces.clear(it) }
                }
                if (standalone) deskEvents(deskList)
            } else if (dayActive && group) {

                surfaces.clear(top); surfaces.clear(m); surfaces.clear(dayRoot)
                surfaces.clear(dayRoot?.parent as? View)
                val dayHead = dayRoot?.let { ids.find(it, "day_view_card") } as? ViewGroup
                surfaces.clear(dayHead, knownFill = true)
                if (dayHead != null) for (i in 0 until dayHead.childCount) surfaces.clear(dayHead.getChildAt(i))
                val switcher = dayRoot?.let { ids.find(it, "day_switcher") } as? ViewGroup
                surfaces.clear(switcher)
                if (switcher != null) for (i in 0 until switcher.childCount) surfaces.clear(switcher.getChildAt(i))
                surfaces.clear(weekTitle)
                surfaces.clear(ids.find(home, "week_header"))
                surfaces.clear(ids.find(home, "action_bar_stb"))
            }
            diagnostic(when {
                dayActive -> "day"
                transitioning -> "month-week-transition"
                effectiveVisible(week) -> "week"
                effectiveVisible(monthList) -> "month"
                else -> "panel-unmatched"
            } + " material=" + group + " events=" + standalone + " wallpaper=" + wallpaper)
            if (!dayActive && !effectiveVisible(monthList) && !effectiveVisible(week) && dayDiagnostics.add("unmatched")) {
                val candidates = lists.take(6).joinToString(" | ") { owner ->
                    safeShape(owner) + " children=" + (0 until minOf(owner.childCount, 3)).joinToString(",") {
                        safeShape(owner.getChildAt(it))
                    }
                }
                com.ciallo.hyperbackground.hook.runtime.HookRuntime.log("[HyperBackground] Calendar unmatched containers " + candidates)
            }
            val shared = group && ((dayActive && !deskDay) || (!dayActive && effectiveVisible(week)) ||
                (transitioning && animator.get() != null))
            if (shared) {
                transferMonthToShared(host)
                endMonth()
                surfaces.clear(weekTitle)
                showShared(host, home)
            } else {
                if (group && !dayActive && monthList != null && indicator?.isShown == true && p.isShown) transferSharedToMonth(host, p, m)
                endShared()
            }
            // Both native ListLayouts can remain attached during the same transition, but
            // the invisible page gets only lightweight fill cleanup, not a live glass card.
            if (monthList != null && indicator != null) {
                val monthVisible = indicator.isShown && p.isShown

                if (group && !dayActive && monthVisible && monthTop && !shared) {
                    if (p !== panel || plate?.parent !== host) endMonth()
                    if (plate == null) {
                        oldClip = p.clipBounds?.let(::Rect)
                        panel = p
                        motion = m
                        plate = CalendarMonthPlate(activity).also {
                            host.addView(it, host.indexOfChild(home), FrameLayout.LayoutParams(-1, -1))
                            it.layout(0, 0, host.width, host.height)
                        }
                    }
                    handle = indicator
                    monthMargin = sideMargin(monthList, monthPager ?: p)
                    listOf(home, top, p, m, monthList, ids.find(home, "action_bar_stb"), ids.find(home, "week_header"), ids.find(home, "all_in_one_action_bar"),
                        ids.find(p, "month_top_mask_view"), monthList?.let { ids.direct(it, "indicator_layout") }).forEach { surfaces.clear(it) }
                    // Month widgets contain XML pager backings and the drag vector fill.
                    // Only named containers and their first-level full-width structural wrappers.
                    for (name in listOf("view_pager", "view_pager_desk", "week_switcher", "swipeLayout")) {
                        val pageHost = ids.find(p, name)
                        surfaces.clear(pageHost)
                        if (pageHost is ViewGroup) for (i in 0 until pageHost.childCount) {
                            val child = pageHost.getChildAt(i)
                            if (child is ViewGroup) surfaces.clear(child)
                        }
                    }
                    surfaces.clear(indicator, knownFill = true) // Never touch its ImageView (the grab handle).
                    surfaces.card(plate?.face, 18f)
                    plate?.face?.let { touch.update(home, it) }
                    movePlate()
                } else {
                    endMonth()
                    if (group) {
                        listOf(p, ids.find(home, "action_bar_stb"), ids.find(home, "week_header"), ids.find(home, "all_in_one_action_bar"), ids.find(p, "month_top_mask_view")).forEach { surfaces.clear(it) }
                        surfaces.clear(monthList)
                        surfaces.clear(ids.direct(monthList, "indicator_layout"))
                        surfaces.clear(indicator, knownFill = true)
                    }
                }
                val list = monthList?.let { ids.direct(it, "list") } as? ViewGroup
                if (list != null && list.javaClass.name == "androidx.recyclerview.widget.RecyclerView") {
                    // Without a clipped month face, the OEM list's opaque fill hides the unselected
                    // weeks when collapsed. Don't remove that mask if only wallpaper is active.
                    if (group) surfaces.clear(list)
                    if (standalone && monthList.isShown) events(list)
                }
            } else endMonth()
        }
        surfaces.finish()
    }

    private val recyclerTypes = java.util.WeakHashMap<Class<*>, Boolean>()
    private fun isRecycler(type: Class<*>): Boolean = recyclerTypes.getOrPut(type) {
        generateSequence<Class<*>>(type) { it.superclass }.any { it.name == "androidx.recyclerview.widget.RecyclerView" }
    }

    private fun deskEvents(list: ViewGroup) {
        // Shared native CardFactory types are confirmed by the actual row layout rather
        // than presumed numeric tags. Keep an image/date card (type 8) completely intact:
        // its OnlineImageView, title and native photo interactions must remain untouched.
        val handled = HashSet<View>()
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            if (ids.find(row, "desk_viewPager") != null || ids.find(row, "desk_image") != null) continue
            if (ids.find(row, "lunar_date_container") != null) {
                styleEvent(row)
                handled.add(row)
                continue
            }
            val container = ids.find(row, "list_container") as? ViewGroup
            if (container != null && isRecycler(container.javaClass)) {
                var matched = false
                for (j in 0 until container.childCount) {
                    val item = container.getChildAt(j)
                    val entry = ids.find(item, "root_list") ?: item
                    if (ids.find(entry, "holiday_container") != null && ids.find(entry, "countdown_container") != null) {
                        if (entry !== item) surfaces.separateHolidayCard(entry)
                        styleEvent(entry)
                        matched = true
                    }
                }
                if (matched) {
                    surfaces.clear(row)
                    surfaces.clear(container)
                    handled.add(row)
                }
            }
        }
        // The remaining agenda/summary/todo rows use the same verified native CardFactory
        // structure as month mode, so reuse the existing per-event handling.
        events(list, handled)
    }

    private fun events(list: ViewGroup, skipped: Set<View> = emptySet()) {
        for (i in 0 until list.childCount) {
            val row = list.getChildAt(i)
            if (row in skipped) continue
            when (row.tag as? Int) {
                // CardFactory tags stock roots; do not retheme ads, headings or unknown cards.
                0 -> {
                    surfaces.clear(row)
                    val items = ids.find(row, "container") as? ViewGroup ?: continue
                    if (items.javaClass.name != "androidx.recyclerview.widget.RecyclerView") continue
                    surfaces.clear(items)
                    for (j in 0 until items.childCount) {
                        val event = items.getChildAt(j)
                        if (ids.matches(event, "root") && ids.find(event, "primary_container") != null)
                            styleEvent(event)
                    }
                }
                1, 2, 3, 4 -> if (ids.matches(row, "root")) styleEvent(row)
            }
        }
    }

    private fun clearPath(root: View, child: View) {
        if (root === child) return
        var parent = child.parent as? View
        repeat(7) {
            val level = parent ?: return
            if (level === root) return
            surfaces.clear(level)
            parent = level.parent as? View
        }
    }

    private fun styleEvent(card: View) {
        surfaces.card(card, 16f, press = true)
        // Summary/holiday layouts also have white rounded LayerDrawable items inside the
        // card root. Inspect only broad structural ViewGroups, never TextView/ImageView,
        // event dots or label chips. Preserve any non-neutral background.
        fun children(v: View, depth: Int) {
            if (depth > 5 || v !is ViewGroup) return
            for (i in 0 until v.childCount) {
                val child = v.getChildAt(i)
                if (child !is ViewGroup || child.width < card.width * 0.60f) continue
                surfaces.clear(child)
                children(child, depth + 1)
            }
        }
        children(card, 0)
    }

    private fun sideMargin(owner: View, pager: View): Int {
        val density = owner.resources.displayMetrics.density
        val marginId = owner.resources.getIdentifier("card_left_right_margin", "dimen", activity.packageName)
        val native = if (marginId != 0) owner.resources.getDimensionPixelSize(marginId) else (10f * density).toInt()
        val selectionId = owner.resources.getIdentifier("month_select_day_rect_width", "dimen", activity.packageName)
        val selected = if (selectionId != 0) owner.resources.getDimensionPixelSize(selectionId) else (48f * density).toInt()
        return CalendarViewport.monthInset(native, pager.width, selected, density)
    }

    fun ownsMotion(view: View) = panel === view || motion === view

    fun movePlate() {
        val p = panel ?: return
        val h = handle ?: return
        val backing = plate ?: return
        if (h.height <= 0 || backing.height <= 0 || p.width <= 0) return
        h.getLocationInWindow(coords)
        val nativeBottom = coords[1] + h.height
        val pagerTranslation = monthPager?.translationY ?: 0f
        if (!transitioning) {
            stableMonthBottom = nativeBottom
            stablePagerTranslation = pagerTranslation
        }
        // The OEM temporarily reparents and moves the whole event list; its moving drag
        // handle is not the bottom of the outgoing calendar. Use the last stable month
        // edge with the actual pager displacement instead of drawing a narrow glass strip.
        val pager = monthPager
        val bottom = when {
            !transitioning -> nativeBottom
            stableMonthBottom >= 0 -> stableMonthBottom + (pagerTranslation - stablePagerTranslation).toInt()
            pager != null && pager.height > 0 -> {
                // OEM explicitly sizes the month pager to its measured calendar height.
                pager.getLocationInWindow(coords)
                coords[1] + pager.height + h.height
            }
            else -> nativeBottom
        }
        backing.getLocationInWindow(coords)
        val statusTop = decor.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        val plateTop = CalendarViewport.bottom(statusTop, coords[1], backing.height)
        val cap = monthEventTop(backing)
        val localBottom = CalendarViewport.bottom(bottom, coords[1], backing.height)
        val finalBottom = if (cap != null) minOf(localBottom, cap) else localBottom
        backing.resize(finalBottom, plateTop, monthMargin)
        if (!transitioning) stableMonthRect = CalendarBounds(monthMargin, plateTop, backing.width - monthMargin, finalBottom)
        // Only this decoration follows the native list/panel alpha; no date bounds change.
        backing.alpha = if (transitioning) (if (monthTop) monthOpacity() else 0f)
            else minOf(h.alpha, monthOwner?.alpha ?: 1f, p.alpha)
        val clipBottom = bottom - (localBottom - finalBottom)
        p.getLocationInWindow(coords)
        if (transitioning) {
            // Release the stable collapse clip during the native handoff. Otherwise the
            // translated pager can be clipped to an old week-height rectangle.
            if (wroteClip && p.clipBounds == lastClip) p.clipBounds = oldClip
            wroteClip = false
            return
        }
        temp.set(0, 0, p.width, CalendarViewport.bottom(clipBottom, coords[1], p.height))
        oldClip?.let { if (!temp.intersect(it)) temp.setEmpty() }
        if (!wroteClip || lastClip != temp) {
            p.clipBounds = temp
            lastClip.set(temp)
            wroteClip = true
        }
    }

    private fun primeYear(year: View) {
        surfaces.clear(year.parent as? View)
        surfaces.clear(year)
        surfaces.clear(ids.find(year, "year_card_bg"))
        surfaces.clear(ids.find(year, "month_motion_container"))
        surfaces.clear(ids.find(year, "view_pager"))
        ids.pages(ids.find(year, "view_pager")) { page ->
            val months = ids.find(page, "year_view") as? ViewGroup ?: return@pages
            val cardHost = ids.find(page, "year_card_container") as? ViewGroup ?: return@pages
            if (CalendarSchema.yearTiles(months).isEmpty()) return@pages
            if (page !== cardHost) {
                clearPath(page, cardHost)
                surfaces.clear(page)
            }
            clearPath(cardHost, months)
            surfaces.clear(cardHost)
            surfaces.clear(ids.find(cardHost, "nested_scrollview"))
            surfaces.clear(months)
        }
    }

    private fun primeMonth(home: ViewGroup, group: Boolean, standalone: Boolean) {
        val top = ids.direct(home, "month_motion_container") as? ViewGroup ?: return
        val panel = ids.direct(top, "month_container") ?: return
        val motion = ids.direct(top, "motion_container") as? ViewGroup ?: return
        if (top.javaClass.name != CalendarSchema.MONTH_MOTION || panel.javaClass.name != CalendarSchema.PANEL ||
            motion.javaClass.name != CalendarSchema.MOTION) return
        if (group) listOf(top, panel, motion, ids.find(home, "week_header"), ids.find(home, "action_bar_stb"),
            ids.find(home, "all_in_one_action_bar"), ids.find(panel, "month_top_mask_view")).forEach { surfaces.clear(it) }
        if (group) for (name in listOf("view_pager", "view_pager_desk", "week_switcher", "swipeLayout")) {
            val pager = ids.find(panel, name)
            surfaces.clear(pager)
            if (pager is ViewGroup) for (i in 0 until pager.childCount) {
                val child = pager.getChildAt(i)
                if (child is ViewGroup) surfaces.clear(child)
            }
        }
        for (parent in arrayOf(top, motion)) for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) as? ViewGroup ?: continue
            val indicator = ids.direct(child, "indicator_layout") ?: continue
            val list = ids.direct(child, "list") as? ViewGroup ?: continue
            if (list.javaClass.name != "androidx.recyclerview.widget.RecyclerView") continue
            if (group) {
                surfaces.clear(child)
                surfaces.clear(indicator)
                surfaces.clear(ids.find(indicator, "indicator_container"), knownFill = true)
                surfaces.clear(list)
            }
            if (standalone && child.isShown) events(list)
        }
    }

    private fun showYear(host: FrameLayout, year: View, bounds: CalendarBounds) {
        val nativeContainer = year.parent as? View ?: return
        if (nativeContainer.parent !== host || !bounds.valid) { endYear(); return }
        if (yearPlate?.parent !== host) {
            endYear()
            yearPlate = CalendarMonthPlate(activity).also {
                // The year view is a separate sibling from HomePageContainer.
                // Insert directly behind the original year content, not over its dates.
                host.addView(it, host.indexOfChild(nativeContainer), FrameLayout.LayoutParams(-1, -1))
                it.layout(0, 0, host.width, host.height)
            }
        }
        yearPlate?.let { backing ->
            backing.resize(bounds)
            backing.alpha = year.alpha
            surfaces.card(backing.face, 16f)
            yearTouch.update(year, backing.face, allowInherited = true)
        }
    }

    private fun endYear() {
        yearTouch.clear()
        yearPlate?.let { (it.parent as? ViewGroup)?.removeView(it) }
        yearPlate = null
    }

    private fun nativeRunning() = animator.get()?.isRunning == true && morphFraction < 0.9999f

    fun ownsTransition(owner: View): Boolean = motionRoot === owner

    fun nativeTransition(value: ValueAnimator, toWeek: Boolean) {
        if (!watching || !material) return
        if (animator.get() !== value || morphToWeek != toWeek) {
            animator = WeakReference(value)
            morphEpoch++
            morphToWeek = toWeek
            nativePending = true
        }
        morphFraction = value.animatedFraction.coerceIn(0f, 1f)
    }

    private fun rect(view: View?, host: View): CalendarBounds? {
        if (view == null || view.width <= 0 || view.height <= 0 || !view.isAttachedToWindow) return null
        transform.reset()
        view.transformMatrixToGlobal(transform)
        host.transformMatrixToLocal(transform)
        mapped.set(0f, 0f, view.width.toFloat(), view.height.toFloat())
        transform.mapRect(mapped)
        return CalendarBounds(mapped.left.toInt(), mapped.top.toInt(), mapped.right.toInt(), mapped.bottom.toInt())
            .takeIf { it.valid }
    }

    private fun monthEventTop(host: View): Int? {
        val owner = monthOwner ?: return null
        if (!owner.isShown || owner.alpha <= .001f) return null
        val list = ids.find(owner, "list")?.takeIf { it.isShown && it.alpha > .001f } ?: return null
        return rect(list, host)?.top
    }

    private fun weekBounds(host: View): CalendarBounds? {
        val page = weekPageRoot ?: return null
        var bounds = rect(page, host) ?: return null
        val motionView = motionRoot?.let { ids.find(it, "motion_container") }
        var parent = page.parent
        while (parent is View) {
            if (parent === motionView) {
                // Native v1.m() sets this translation to zero at the week endpoint.
                if (transitioning) bounds = bounds.offsetY(-parent.translationY.toInt())
                break
            }
            parent = parent.parent
        }
        val heading = weekTitle?.takeIf { it.isShown }?.let { rect(it, host) }
        return if (heading != null) bounds.union(heading) else bounds
    }

    private fun monthBounds(host: View): CalendarBounds? {
        stableMonthRect?.takeIf { it.valid }?.let { return it }
        val page = monthPager ?: return null
        val native = rect(page, host) ?: return null
        val owner = monthOwner ?: return null
        val indicator = ids.find(owner, "indicator_container")
        val top = decor.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        val side = sideMargin(owner, page)
        // The OEM explicitly measures the pager height; remove temporary animation
        // displacement rather than following the reparented drag indicator.
        val bottom = native.bottom - page.translationY.toInt() + (indicator?.height ?: 0)
        return CalendarBounds(side, top, host.width - side, bottom).takeIf { it.valid }
    }

    private fun showShared(host: FrameLayout, home: View) {
        if (sharedPlate?.parent !== host) {
            endShared()
            sharedHost = host
            sharedPlate = CalendarMonthPlate(activity).also {
                host.addView(it, host.indexOfChild(home), FrameLayout.LayoutParams(-1, -1))
                it.layout(0, 0, host.width, host.height)
            }
        }
        surfaces.card(sharedPlate?.face, 18f)
        updateShared()
    }

    private fun updateShared() {
        val host = sharedHost ?: return
        val face = sharedPlate ?: return
        val weekRect = weekBounds(host) ?: stableWeekRect
        val monthRect = monthBounds(host)
        val day = dayRoot
        val target: CalendarBounds? = if (effectiveVisible(day) && !transitioning) {
            morph.reset()
            val dayBounds = rect(day, host)
            val heading = weekTitle?.takeIf { it.isShown }?.let { rect(it, host) }
            if (dayBounds != null && heading != null) dayBounds.union(heading) else dayBounds
        } else if (transitioning && animator.get() != null && weekRect != null && monthRect != null) {
            val start = if (morphToWeek) monthRect else stableWeekRect ?: weekRect
            val end = if (morphToWeek) weekRect else monthRect
            morph.update(morphEpoch, morphFraction, start, end, monthEventTop(host))
        } else if (weekOwner?.isShown == true) {
            if (!transitioning) { morph.reset(); stableWeekRect = weekRect }
            weekRect?.capBottom(monthEventTop(host))
        } else null
        if (target != null && target.valid) {
            face.resize(target)
            face.alpha = 1f
        } else {
            face.alpha = 0f
        }
    }

    // Steal the already laid-out, attached face when crossing modes. Previously removing
    // the outgoing plate and adding a MATCH_PARENT view left a zero-size frame on entry.
    private fun transferMonthToShared(host: FrameLayout) {
        val current = plate ?: return
        if (sharedPlate != null || current.parent !== host) return
        touch.clear()
        val p = panel
        if (wroteClip && p != null && p.clipBounds == lastClip) p.clipBounds = oldClip
        panel = null; handle = null; motion = null; plate = null; oldClip = null; wroteClip = false
        sharedPlate = current; sharedHost = host
    }

    private fun transferSharedToMonth(host: FrameLayout, nativePanel: View, nativeMotion: View) {
        val current = sharedPlate ?: return
        if (plate != null || current.parent !== host) return
        sharedPlate = null; sharedHost = null
        plate = current; panel = nativePanel; motion = nativeMotion
        oldClip = nativePanel.clipBounds?.let(::Rect)
        wroteClip = false
    }

    private fun endShared() {
        sharedPlate?.let { (it.parent as? ViewGroup)?.removeView(it) }
        sharedPlate = null; sharedHost = null
        if (!transitioning) morph.reset()
    }

    private fun endMonth() {
        touch.clear()
        val p = panel
        if (wroteClip && p != null && p.clipBounds == lastClip) p.clipBounds = oldClip
        plate?.let { (it.parent as? ViewGroup)?.removeView(it) }
        panel = null; handle = null; motion = null; plate = null; oldClip = null; wroteClip = false
    }

    fun dispose() {
        watching = false
        decor.removeCallbacks(refresh)
        scheduled = false
        val observer = decor.viewTreeObserver
        if (observer.isAlive) {
            observer.removeOnGlobalLayoutListener(layout)
            observer.removeOnScrollChangedListener(scroll)
            observer.removeOnPreDrawListener(preDraw)
        }
        endMonth(); endShared(); endYear()
        yearFrame = null; yearNativePanel = null; yearNativeMotion = null; yearSelection = -1; yearDirty = false
        monthOwner = null; weekOwner = null; dayRoot = null; deskCandidate = null; monthPager = null; weekHeader = null; weekGrid = null; previousVisibility = -1
        transitioning = false; monthTop = true; stableMonthBottom = -1; animator.clear(); morph.reset()
        surfaces.reset()
    }
}
