package com.ciallo.hyperbackground.hook.targets.mihome

internal object MiHomePolicy {
    const val PACKAGE = "com.xiaomi.smarthome"
    const val HOME = "com.xiaomi.smarthome.SmartHomeMainActivity"

    fun isMainProcess(packageName: String?, processName: String?) =
        packageName == PACKAGE && processName == PACKAGE

    fun isHome(activityName: String?) = activityName == HOME

    /** Preserve native saturated/state colors and already transparent backgrounds. */
    fun isNeutralFill(color: Int): Boolean {
        val a = color ushr 24
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        return a >= 64 && maxOf(r, g, b) - minOf(r, g, b) <= 18
    }

    /** Do not stack glass over a card whose native blur already owns its surface. */
    fun acceptNeutralFill(displayed: Int, native: Int, nativeBlur: Boolean): Boolean =
        !nativeBlur && isNeutralFill(native) && isNeutralFill(displayed)

    /** The OEM uses two arrays; verify colors and blending modes independent of field names. */
    fun isNeutralBlendPair(first: IntArray?, second: IntArray?): Boolean {
        if (first == null || second == null || first.isEmpty() || first.size != second.size) return false
        fun modes(values: IntArray) = values.all { it in 0..63 }
        val a = modes(first)
        val b = modes(second)
        if (a == b) return false
        val colors = if (a) second else first
        return colors.all { color ->
            val alpha = color ushr 24
            val r = color ushr 16 and 255
            val g = color ushr 8 and 255
            val blue = color and 255
            alpha == 0 || maxOf(r, g, blue) - minOf(r, g, blue) <= 18
        }
    }
}
