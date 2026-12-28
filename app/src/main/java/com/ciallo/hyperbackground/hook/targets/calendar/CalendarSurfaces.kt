package com.ciallo.hyperbackground.hook.targets.calendar

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import java.util.IdentityHashMap

/** Only surfaces validated by layout ID and owning container may be passed here. */
internal class CalendarSurfaces {
    private enum class Role { CLEAR, CARD, CARD_FILL }
    private class Entry(val role: Role, val original: Drawable?, var installed: Drawable?, var seen: Int, val cardColor: ColorStateList? = null)
    private val nativeFill = CalendarNativeFill()
    private val entries = IdentityHashMap<View, Entry>()
    private var generation = 0
    private data class HolidayGap(
        val params: ViewGroup.MarginLayoutParams,
        var originalTop: Int,
        var originalBottom: Int,
        var appliedTop: Int,
        var appliedBottom: Int,
        var seen: Int,
    )
    private val holidayGaps = IdentityHashMap<View, HolidayGap>()

    /** The OEM holiday list item is a wrapping vertical LinearLayout with a single
     * root_list as its content. Add spacing outside that measured, clickable row;
     * no background-only inset (which would miss native Bionics RenderNode edges)
     * and no content padding / touch-region shrink. */
    fun separateHolidayCard(view: View) {
        val parent = view.parent as? LinearLayout ?: return
        if (parent.orientation != LinearLayout.VERTICAL || parent.childCount != 1 ||
            parent.getChildAt(0) !== view || parent.layoutParams?.height != ViewGroup.LayoutParams.WRAP_CONTENT) return
        val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
        val previous = holidayGaps[view]?.takeIf { it.params === params }
        val entry = previous ?: HolidayGap(params, params.topMargin, params.bottomMargin,
            params.topMargin, params.bottomMargin, generation)
        // Preserve an OEM rebind that updates one of the existing margins in place.
        if (params.topMargin != entry.appliedTop) entry.originalTop = params.topMargin
        if (params.bottomMargin != entry.appliedBottom) entry.originalBottom = params.bottomMargin
        val density = view.resources.displayMetrics.density
        entry.appliedTop = CalendarViewport.holidayMargin(entry.originalTop, density)
        entry.appliedBottom = CalendarViewport.holidayMargin(entry.originalBottom, density)
        entry.seen = generation
        holidayGaps[view] = entry
        if (params.topMargin != entry.appliedTop || params.bottomMargin != entry.appliedBottom) {
            params.topMargin = entry.appliedTop
            params.bottomMargin = entry.appliedBottom
            view.layoutParams = params
        }
    }

    private fun restoreHolidayGap(view: View, gap: HolidayGap) {
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (params !== gap.params) return
        val top = if (params.topMargin == gap.appliedTop) gap.originalTop else params.topMargin
        val bottom = if (params.bottomMargin == gap.appliedBottom) gap.originalBottom else params.bottomMargin
        if (params.topMargin != top || params.bottomMargin != bottom) {
            params.topMargin = top
            params.bottomMargin = bottom
            view.layoutParams = params
        }
    }
    fun begin() { generation++ }

    fun nativeWrites(): Boolean = entries.any { (view, entry) ->
        when (entry.role) {
            Role.CLEAR, Role.CARD -> view.background !== entry.installed
            Role.CARD_FILL -> runCatching {
                val value = view.javaClass.getMethod("getCardBackgroundColor").invoke(view) as? ColorStateList
                value?.defaultColor != Color.TRANSPARENT
            }.getOrDefault(false)
        }
    }

    fun clearBeforeHidden(view: View) {
        val old = entries[view]
        if (old?.role == Role.CARD) {
            release(view, old)
            entries.remove(view)
        }
        clear(view)
    }

    fun afterSharedRefresh() {
        entries.forEach { (view, entry) -> if (entry.role == Role.CARD) entry.installed = view.background }
    }

    fun clear(v: View?, knownFill: Boolean = false) {
        if (v == null) return
        val old = entries[v]
        if (old?.role == Role.CLEAR && v.background == null) { old.seen = generation; return }
        // OEM CardView implementations keep an internal background state; removing their
        // Drawable can break the next native setCardBackgroundColor call.
        if (clearCardFill(v, old, knownFill)) return
        val bg = v.background ?: return
        if (!knownFill && !nativeFill.opaqueNeutral(v, bg)) return
        if (old != null && old.role != Role.CLEAR) release(v, old)
        entries[v] = Entry(Role.CLEAR, v.background, null, generation)
        changeBackground(v, null)
    }

    private fun clearCardFill(view: View, old: Entry?, knownFill: Boolean): Boolean {
        val type = view.javaClass
        var cls: Class<*>? = type
        var isNativeCard = false
        while (cls != null) {
            if (cls.name == "miuix.cardview.HyperCardView" || cls.name == "com.miui.support.cardview.CardView") {
                isNativeCard = true; break
            }
            cls = cls.superclass
        }
        if (!isNativeCard) return false
        return runCatching {
            val get = type.getMethod("getCardBackgroundColor")
            val set = type.getMethod("setCardBackgroundColor", ColorStateList::class.java)
            val current = get.invoke(view) as? ColorStateList ?: return@runCatching true
            val transparent = current.defaultColor == Color.TRANSPARENT
            if (old?.role == Role.CARD_FILL && transparent) {
                old.seen = generation
                return@runCatching true
            }
            if (transparent) return@runCatching true
            val c = current.defaultColor
            if (!knownFill && !CalendarViewport.isOpaqueNeutral(Color.alpha(c), Color.red(c), Color.green(c), Color.blue(c))) return@runCatching true
            set.invoke(view, ColorStateList.valueOf(Color.TRANSPARENT))
            entries[view] = Entry(Role.CARD_FILL, view.background, view.background, generation, current)
            true
        }.getOrDefault(true)
    }

    fun card(v: View?, dp: Float, press: Boolean = false) {
        if (v == null) return
        val old = entries[v]
        if (old?.role == Role.CARD && old.installed === v.background) {
            old.seen = generation
            return
        }
        // A RecyclerView holder may have been rebound without detaching. Keep its newly
        // supplied native background, not the drawable from the previous agenda item.
        val rebound = old?.role == Role.CARD
        val latest = v.background
        if (old != null) release(v, old)
        if (rebound) changeBackground(v, latest)
        val original = v.background
        DynamicCardBackgroundHook.applyCustomCardMaterial(v, dp * v.resources.displayMetrics.density,
            if (press) 0x19000000 else null)
        entries[v] = Entry(Role.CARD, original, v.background, generation)
    }

    fun finish() {
        val gaps = holidayGaps.entries.iterator()
        while (gaps.hasNext()) {
            val (view, gap) = gaps.next()
            if (gap.seen != generation) { restoreHolidayGap(view, gap); gaps.remove() }
        }
        val iter = entries.entries.iterator()
        while (iter.hasNext()) {
            val (v, entry) = iter.next()
            if (entry.seen != generation) { release(v, entry); iter.remove() }
        }
    }

    fun reset() {
        holidayGaps.forEach(::restoreHolidayGap)
        holidayGaps.clear()
        entries.forEach(::release)
        entries.clear()
    }

    private fun changeBackground(view: View, background: Drawable?) {
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        view.background = background
        if (view.paddingLeft != l || view.paddingTop != t || view.paddingRight != r || view.paddingBottom != b) view.setPadding(l, t, r, b)
    }

    private fun release(view: View, entry: Entry) {
        if (entry.role == Role.CARD_FILL) {
            runCatching {
                val type = view.javaClass
                val current = type.getMethod("getCardBackgroundColor").invoke(view) as? ColorStateList
                if (current?.defaultColor == Color.TRANSPARENT) {
                    type.getMethod("setCardBackgroundColor", ColorStateList::class.java).invoke(view, entry.cardColor)
                }
            }
        } else if (entry.role == Role.CARD) {
            // The common router can swap drawables itself on light/dark and preference changes.
            CustomCardMaterials.releaseCustomCardMaterial(view)
            changeBackground(view, entry.original)
        } else if (view.background === entry.installed) changeBackground(view, entry.original)
    }
}
