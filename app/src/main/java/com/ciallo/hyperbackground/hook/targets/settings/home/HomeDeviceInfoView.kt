package com.ciallo.hyperbackground.hook.targets.settings.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.ciallo.hyperbackground.hook.targets.settings.device.dp
import com.ciallo.hyperbackground.hook.targets.settings.device.isNight

internal class HomeDeviceInfoView(
    context: Context, val stock: List<View>, val stockPadding: IntArray,
    val stockDescription: CharSequence?, colors: ColorStateList, typeface: Typeface?, labels: List<String>
) : LinearLayout(context) {
    private val preview = PhonePreview(context)
    private val info = LinearLayout(context).apply { orientation = VERTICAL }
    private val specs = LinearLayout(context)
    private val title = Build.MODEL.takeUnless { it.isNullOrBlank() } ?: "—"
    private val osVersion = HomeDeviceInfoPolicy.shortVersion(
        Build.VERSION.INCREMENTAL.takeUnless { it.isNullOrBlank() || it == Build.UNKNOWN } ?: Build.VERSION.RELEASE
    )
    private val values = ArrayList<TextView>()
    private val chips = ArrayList<InfoChip>()
    private val headings = labels.toList()
    @Volatile internal var active = false
    internal var onMount: (() -> Unit)? = null
    internal var onUnmount: (() -> Unit)? = null

    init {
        gravity = Gravity.CENTER_VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setPaddingRelative(dp(12), dp(10), dp(12), dp(10))
        addView(preview, LayoutParams(dp(46), dp(94)).apply { marginEnd = dp(12) })
        addView(info, LayoutParams(0, WRAP_CONTENT, 1f))
        fun text(value: String, sp: Float, lines: Int) = TextView(context).apply {
            this.text = value; textSize = sp; this.typeface = typeface; setTextColor(colors)
            maxLines = lines; ellipsize = TextUtils.TruncateAt.END
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val model = text(title, 17f, 2)
        info.addView(model, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val tint = (colors.defaultColor and 0x00ffffff) or 0x33000000
        info.addView(object : View(context) {
            val paint = Paint().apply { color = tint }
            override fun onDraw(canvas: Canvas) = canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }, LayoutParams(MATCH_PARENT, dp(1).coerceAtLeast(1)).apply { topMargin = dp(5); bottomMargin = dp(7) })
        info.addView(specs, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        labels.forEachIndexed { n, label ->
            val chip = InfoChip(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(7), dp(5), dp(7), dp(5))
            }
            chip.addView(text(label, 11f, 2))
            chip.addView(text(if (n == 0) osVersion else "—", 13f, 1).also(values::add))
            chips += chip; specs.addView(chip)
        }
        arrange(false)
    }

    private var stacked = false
    private fun arrange(vertical: Boolean) {
        stacked = vertical
        specs.orientation = if (vertical) VERTICAL else HORIZONTAL
        chips.forEachIndexed { i, chip ->
            chip.layoutParams = if (vertical) LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                if (i > 0) topMargin = dp(4)
            } else LayoutParams(0, MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(5) }
        }
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val vertical = HomeDeviceInfoPolicy.stackChips(width / resources.displayMetrics.density, resources.configuration.fontScale)
        if (stacked != vertical) arrange(vertical)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        active = true
        onMount?.invoke()
        describe()
        SettingsHomeDeviceData.load(this)
    }
    override fun onDetachedFromWindow() {
        active = false
        onUnmount?.invoke()
        super.onDetachedFromWindow()
    }
    internal fun update(data: SettingsHomeDeviceData.Display) {
        values[1].text = data.ram
        values[2].text = data.storage
        preview.bitmap = data.image
        describe()
    }
    private fun describe() {
        (parent as? View)?.contentDescription = (listOf(title) + headings.indices.map { "${headings[it]}: ${values[it].text}" }).joinToString(", ")
    }
}

/** Chips never acquire a shape Drawable or a shader, so a generic card matcher cannot
 * install a second physical material, even if chip sizes change when font scaling is enabled. */
private class InfoChip(c: Context) : LinearLayout(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isNight()) 0x24ffffff else 0x82ffffff.toInt() }
    init { setWillNotDraw(false) }
    override fun onDraw(canvas: Canvas) {
        val r = dp(9f)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
        super.onDraw(canvas)
    }
}

private class PhonePreview(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val mask = Path()
    private val stroke = dp(1.5f)
    var bitmap: Bitmap? = null
        set(value) { field = value; invalidate() }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(stroke, stroke, w - stroke, h - stroke)
        mask.reset()
        mask.addRoundRect(rect, dp(5f), dp(5f), Path.Direction.CW)
    }
    override fun onDraw(c: Canvas) {
        if (rect.isEmpty) return
        // A neutral handset silhouette is the explicit fallback when system wallpaper
        // is not readable (or live); never replace it with the module wallpaper.
        paint.style = Paint.Style.FILL
        paint.color = if (isNight()) 0xff414449.toInt() else 0xffdadce0.toInt()
        c.drawPath(mask, paint)
        bitmap?.let { b ->
            val scale = maxOf(rect.width() / b.width, rect.height() / b.height)
            val dx = b.width * scale / 2; val dy = b.height * scale / 2
            val restore = c.save()
            c.clipPath(mask)
            paint.color = Color.WHITE
            c.drawBitmap(b, null, RectF(rect.centerX()-dx, rect.centerY()-dy, rect.centerX()+dx, rect.centerY()+dy), paint)
            c.restoreToCount(restore)
        }
        paint.style = Paint.Style.STROKE; paint.strokeWidth = stroke
        paint.color = if (isNight()) 0x99dddddd.toInt() else 0x99000000.toInt()
        c.drawPath(mask, paint)
    }
}
