package com.ciallo.hyperbackground.hook.targets.securitycenter.home

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.materials.render.CardPlate
import com.ciallo.hyperbackground.hook.materials.render.DynamicMaterialPalette
import com.ciallo.hyperbackground.hook.runtime.HookRuntime

/** Split holders receive new native backgrounds in fillData, including after recycling. */
internal object SecurityHomeCardHook : View.OnAttachStateChangeListener {
    private const val LIST = "com.miui.common.customview.HpAutoPasteRecyclerView"
    private val groups = mutableMapOf<ViewGroup, Group>()
    private var installed = false

    fun install(loader: ClassLoader) {
        StandaloneCardHooks.targetAdapter = SecurityHome
        val draw = loader.loadClass(LIST).getMethod("draw", Canvas::class.java)
        check(draw.declaringClass != View::class.java)
        MaterialHookDomains.card.hook(HookRuntime.module(), draw)
            .setId("security-home:common-functions").intercept { chain ->
                val list = chain.thisObject as? ViewGroup
                if (list != null && list.javaClass.name == LIST && list.isAttachedToWindow) {
                    runCatching { render(list, chain.getArg(0) as Canvas) }
                        .onFailure { release(list) }
                }
                chain.proceed()
            }
        installed = true
    }

    private fun View.idOf(name: String) =
        resources.getIdentifier(name, "id", BackgroundContract.PACKAGE_SECURITY_CENTER)

    private fun home(list: ViewGroup): Boolean {
        if (list.javaClass.name != LIST || list.id != list.idOf("card_list")) return false
        val tab = list.idOf("tab_containerview_main")
        return tab != 0 && generateSequence(list.parent as? View) { it.parent as? View }
            .take(8).any { it.id == tab }
    }

    private class Ids(list: View) {
        val edit = list.idOf("iv_commonly_used_func_edit_btn")
        val grid = list.idOf("rv_commonly_used_func_list")
        val item = list.idOf("item_container")
        val flag = list.idOf("user_set_flag")
        fun split(v: View): Boolean {
            if (v.id == item && item != 0) return flag != 0 && v.findViewById<View>(flag) != null
            return edit != 0 && v.findViewById<View>(edit)?.parent === v &&
                (grid == 0 || v.findViewById<View>(grid) == null)
        }
    }

    fun isSplit(view: View): Boolean {
        if (!installed || view !is ViewGroup) return false
        val list = view.parent as? ViewGroup ?: return false
        if (list.javaClass.name != LIST) return false
        return groups[list]?.ids?.split(view) ?: (home(list) && Ids(list).split(view))
    }

    fun matches(view: View): Boolean {
        val list = view.parent as? ViewGroup ?: return false
        if (view !is ViewGroup || !home(list)) return false
        val grid = view.idOf("rv_commonly_used_func_list")
        return grid != 0 && view.findViewById<View>(grid)?.parent === view
    }

    private fun render(list: ViewGroup, canvas: Canvas) {
        if (!groups.containsKey(list) && !home(list)) return
        val palette = DynamicCardBackgroundHook.palette.forContext(list.context)
        if (!palette.enabledFor(BackgroundContract.PACKAGE_SECURITY_CENTER, ComponentKeys.STANDALONE_CARD)) {
            release(list)
            return
        }
        if (groups[list]?.palette != palette) release(list)
        val group = groups.getOrPut(list) {
            list.addOnAttachStateChangeListener(this)
            Group(list, palette)
        }
        group.draw(list, canvas)
    }

    private class Group(list: ViewGroup, val palette: DynamicMaterialPalette) {
        val ids = Ids(list)
        private val plate = CardPlate(list, palette, false, 0f)
        private val bounds = Rect()
        private val hidden = mutableMapOf<View, Pair<Drawable, Drawable>>()
        private val margin = list.resources.getIdentifier("hp_card_layout_line_height_half", "dimen",
            BackgroundContract.PACKAGE_SECURITY_CENTER).let { if (it == 0) 0 else list.resources.getDimensionPixelSize(it) }

        private fun replace(v: View, drawable: Drawable) {
            val l = v.paddingLeft
            val t = v.paddingTop
            val r = v.paddingRight
            val b = v.paddingBottom
            StandaloneCardHooks.withStandaloneWrite { v.background = drawable }
            if (v.paddingLeft != l || v.paddingTop != t || v.paddingRight != r || v.paddingBottom != b)
                v.setPadding(l, t, r, b)
        }

        fun draw(list: ViewGroup, canvas: Canvas) {
            hidden.entries.removeAll { (v, pair) ->
                if (v.parent === list && ids.split(v)) false else {
                    if (v.background === pair.second) replace(v, pair.first)
                    true
                }
            }
            bounds.setEmpty()
            for (i in 0 until list.childCount) {
                val v = list.getChildAt(i)
                if (v.visibility != View.VISIBLE || !ids.split(v)) continue
                val bg = v.background
                if (bg != null && bg !== hidden[v]?.second) {
                    val empty = ColorDrawable(0)
                    hidden[v] = bg to empty
                    replace(v, empty)
                }
                val x = v.x.toInt()
                val y = v.y.toInt()
                bounds.union(x, y, x + v.width, y + v.height)
            }
            if (bounds.isEmpty) return
            bounds.inset(0, margin)
            plate.bounds = bounds
            plate.draw(canvas)
        }

        fun dispose() {
            hidden.forEach { (v, pair) -> if (v.background === pair.second) replace(v, pair.first) }
            hidden.clear()
            plate.dispose()
        }
    }

    private fun release(list: ViewGroup) {
        val group = groups.remove(list) ?: return
        list.removeOnAttachStateChangeListener(this)
        group.dispose()
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = release(v as ViewGroup)
    fun clear() {
        installed = false
        groups.keys.toList().forEach(::release)
    }
}
