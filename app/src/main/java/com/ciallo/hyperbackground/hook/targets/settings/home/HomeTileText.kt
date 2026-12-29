package com.ciallo.hyperbackground.hook.targets.settings.home

import android.content.Context
import android.graphics.Canvas
import android.text.Editable
import android.text.TextWatcher
import android.text.Layout
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Native main-header layout: weighted RelativeLayout(title, summary) and a sibling widget
 * frame containing text_right. Moving that exact frame (not its live status text) under
 * the title retains its native controller, IDs, and accessibility. No copied network text. */
internal object HomeTileText {
    private class TextState(val text: TextView) {
        private val size = text.textSize
        private val maxLines = text.maxLines
        private val ellipsize = text.ellipsize
        private val hyphenation = text.hyphenationFrequency
        private val strategy = text.breakStrategy
        private val alignment = text.textAlignment
        private val gravity = text.gravity
        fun apply(scale: Float) {
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale)
            text.maxLines = 1
            text.ellipsize = TextUtils.TruncateAt.END
            text.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            text.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
            text.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            text.gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        fun restore() {
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX,size)
            text.maxLines=maxLines; text.ellipsize=ellipsize
            text.hyphenationFrequency=hyphenation; text.breakStrategy=strategy
            text.textAlignment=alignment; text.gravity=gravity
        }
    }
    internal fun hasSubtitle(summaryVisible: Boolean, summaryNonempty: Boolean,
                             statusVisible: Boolean, statusNonempty: Boolean) =
        (summaryVisible && summaryNonempty) || (statusVisible && statusNonempty)

    /** A native empty TextView still has font/padding height even when its controller clears
     * the text. Measure this wrapper to zero in that case, letting the original centered
     * title container recenter itself. All spacing belongs inside this wrapper. */
    private class SubtitleRow(context: Context, private val summary: TextView,
                              private val widget: LinearLayout, private val status: TextView):
        LinearLayout(context), TextWatcher {
        private fun hasContent() = hasSubtitle(
            summary.visibility == View.VISIBLE, !summary.text.isNullOrBlank(),
            widget.visibility == View.VISIBLE && status.visibility == View.VISIBLE,
            !status.text.isNullOrBlank())
        private var content = false
        fun observe() {
            content = hasContent()
            summary.addTextChangedListener(this); status.addTextChangedListener(this)
        }
        fun stop() {
            summary.removeTextChangedListener(this); status.removeTextChangedListener(this)
        }
        private fun sync() {
            val next=hasContent()
            if (next != content) {
                content=next; requestLayout()
            }
        }
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            content=hasContent()
            if (content) super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            else setMeasuredDimension(resolveSize(0,widthMeasureSpec),0)
        }
        override fun onLayout(changed: Boolean, l:Int, t:Int, r:Int, b:Int) {
            if (content) super.onLayout(changed,l,t,r,b)
        }
        override fun dispatchDraw(canvas: Canvas) {
            if (content) super.dispatchDraw(canvas)
        }
        // Visibility-only invalidations (INVISIBLE is not necessarily a layout request).
        // GONE and normal native text layout changes already request layout themselves.
        override fun onDescendantInvalidated(child: View, target: View) {
            super.onDescendantInvalidated(child,target)
            sync()
        }
        override fun beforeTextChanged(s: CharSequence?, start:Int,count:Int,after:Int) {}
        override fun onTextChanged(s: CharSequence?, start:Int,before:Int,count:Int) { sync() }
        override fun afterTextChanged(s: Editable?) {}
    }

    private class Saved(
        val row: LinearLayout, val group: RelativeLayout, val summary: TextView,
        val widget: LinearLayout, val subtitle: SubtitleRow,
        val summaryParams: ViewGroup.LayoutParams, val widgetParams: ViewGroup.LayoutParams,
        val groupParams: LinearLayout.LayoutParams, val widgetIndex: Int,
        val summaryIndex: Int, val text: List<TextState>, val pad: IntArray, val minWidth: Int,
        val originalWidgetGravity:Int, val arrow: View?, val arrowMargin: Int?,
        val titleMargins: Pair<Int,Int>?
    ): View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {}
        override fun onViewDetachedFromWindow(v: View) {}
        fun restore() {
            row.removeOnAttachStateChangeListener(this)
            subtitle.stop()
            subtitle.removeView(summary); subtitle.removeView(widget)
            group.removeView(subtitle)
            group.addView(summary, summaryIndex.coerceIn(0,group.childCount), summaryParams)
            row.addView(widget,widgetIndex.coerceIn(0,row.childCount),widgetParams)
            widget.minimumWidth=minWidth; widget.gravity=originalWidgetGravity
            group.layoutParams=groupParams
            row.setPaddingRelative(pad[0],pad[1],pad[2],pad[3])
            (arrow?.layoutParams as? LinearLayout.LayoutParams)?.let { p ->
                arrowMargin?.let { p.marginStart=it; arrow?.layoutParams=p }
            }
            val title = row.findViewById<TextView>(android.R.id.title)
            (title?.layoutParams as? RelativeLayout.LayoutParams)?.let { p ->
                titleMargins?.let { p.marginStart=it.first; p.marginEnd=it.second; title?.layoutParams=p }
            }
            text.forEach(TextState::restore)
        }
    }
    // Row owns the saved state while adapted, not the global process cache.
    private val states = WeakHashMap<View,WeakReference<Saved>>()
    internal fun titleScale(half:Boolean) = if (half) .86f else .94f
    internal fun subtitleScale(half:Boolean) = if (half) .88f else 1f
    internal fun tileHeight(configuredPixels:Int, original:Int, ordinary:Boolean) =
        if (ordinary) configuredPixels else original

    fun apply(view: View, half:Boolean) {
        restore(view)
        val row = view as? LinearLayout ?: return
        if (row.orientation != LinearLayout.HORIZONTAL) return
        val title = row.findViewById<TextView>(android.R.id.title) ?: return
        val summary = row.findViewById<TextView>(android.R.id.summary) ?: return
        val group = title.parent as? RelativeLayout ?: return
        val groupLp = group.layoutParams as? LinearLayout.LayoutParams ?: return
        val widget = row.findViewById<View>(android.R.id.widget_frame) as? LinearLayout ?: return
        val statusId = row.resources.getIdentifier("text_right","id",row.context.packageName)
        if (statusId == 0 || group.parent !== row || summary.parent !== group ||
            widget.parent !== row || widget.childCount != 1) return
        val status = widget.getChildAt(0) as? TextView ?: return
        if (status.id != statusId) return // custom switch/widget must remain native
        val titleParams = title.layoutParams as? RelativeLayout.LayoutParams ?: return
        val summaryParams = summary.layoutParams as? RelativeLayout.LayoutParams ?: return
        if (summaryParams.getRule(RelativeLayout.BELOW) != title.id || groupLp.weight <= 0f) return
        val arrowId = row.resources.getIdentifier("arrow_right","id",row.context.packageName)
        val arrow = row.findViewById<View>(arrowId)?.takeIf { it.parent === row }
        val arrowMargin = (arrow?.layoutParams as? LinearLayout.LayoutParams)?.marginStart
        val sub = SubtitleRow(row.context,summary,widget,status).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
        val s = Saved(row,group,summary,widget,sub,summaryParams,widget.layoutParams,
            LinearLayout.LayoutParams(groupLp), row.indexOfChild(widget),
            group.indexOfChild(summary),listOf(TextState(title),TextState(summary),TextState(status)),
            intArrayOf(row.paddingStart,row.paddingTop,row.paddingEnd,row.paddingBottom),
            widget.minimumWidth,widget.gravity,arrow,arrowMargin,titleParams.marginStart to titleParams.marginEnd)
        states[row]=WeakReference(s)
        row.addOnAttachStateChangeListener(s)
        val density = row.resources.displayMetrics.density
        fun px(dp:Int)=(dp*density).roundToInt()
        group.removeView(summary)
        row.removeView(widget)
        // Keep full native width for the title. Both native summary and status now share
        // one secondary row; no visible status can squeeze the title into multiple lines.
        sub.addView(summary,LinearLayout.LayoutParams(0,-2,1f))
        sub.addView(widget,LinearLayout.LayoutParams(-2,-2))
        group.addView(sub,RelativeLayout.LayoutParams(-1,-2).apply {
            addRule(RelativeLayout.BELOW,title.id)
            addRule(RelativeLayout.ALIGN_START,title.id)
        })
        sub.setPadding(0,minOf(summaryParams.topMargin.coerceAtLeast(0),px(2)),0,0)
        sub.observe()
        widget.minimumWidth=0; widget.gravity=Gravity.START or Gravity.CENTER_VERTICAL
        group.layoutParams=LinearLayout.LayoutParams(groupLp).apply { width=0 }
        if (half) {
            row.setPaddingRelative(minOf(row.paddingStart,px(9)),row.paddingTop,
                minOf(row.paddingEnd,px(9)),row.paddingBottom)
            group.layoutParams=LinearLayout.LayoutParams(groupLp).apply {
                width=0; marginStart=minOf(marginStart,px(8));marginEnd=minOf(marginEnd,px(2))
            }
            (arrow?.layoutParams as? LinearLayout.LayoutParams)?.let {
                it.marginStart=minOf(it.marginStart,px(3)); arrow?.layoutParams=it
            }
            titleParams.marginStart=minOf(titleParams.marginStart,px(2))
            titleParams.marginEnd=minOf(titleParams.marginEnd,px(2)); title.layoutParams=titleParams
        }
        s.text[0].apply(titleScale(half))
        s.text[1].apply(subtitleScale(half));s.text[2].apply(subtitleScale(half))
    }

    fun restore(row:View) { states.remove(row)?.get()?.restore() }
}
