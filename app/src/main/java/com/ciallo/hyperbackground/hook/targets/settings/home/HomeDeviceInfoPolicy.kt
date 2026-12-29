package com.ciallo.hyperbackground.hook.targets.settings.home

import java.text.NumberFormat
import java.util.Locale

internal object HomeDeviceInfoPolicy {
    private val hyperOsBuild = Regex("""^(OS\d+(?:\.\d+){1,4})(?:\.[A-Za-z][A-Za-z0-9_-]*)?$""")
    private const val GB = 1_000_000_000L
    private const val GIB = 1_073_741_824L

    fun shortVersion(build: String): String =
        hyperOsBuild.matchEntire(build)?.groupValues?.get(1) ?: build

    /** API 34+ supplies retail capacity in bytes (usually SI GB). Some OEMs return
     * exact binary-size modules. Never infer a larger SKU from kernel-usable memory. */
    fun ramLabel(advertised: Long, usable: Long, locale: Locale): String {
        if (advertised <= 0 && usable <= 0) return "\u2014"
        val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
        if (advertised <= 0) return number.format(usable.toDouble() / GIB) + " GiB"
        val unit = if (advertised % GB != 0L && advertised % GIB == 0L) GIB else GB
        return number.format(advertised.toDouble() / unit) + " GB"
    }

    /** Normal widths: always three equally sized chips. At large accessibility font
     * scales a vertical fallback preserves all labels instead of squeezing out values. */
    fun stackChips(widthDp: Float, fontScale: Float): Boolean =
        widthDp > 0f && widthDp < 60f + 230f * fontScale

    /** Compute a bound without decoding a full size wallpaper to a Bitmap. */
    fun sampleSize(w: Int, h: Int): Int {
        var size = 1
        while (maxOf(w, h) / size > 512) size *= 2
        return size
    }
}
