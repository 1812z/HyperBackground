package com.ciallo.hyperbackground.hook.targets.settings.home

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.background.config.SettingsHomeLayoutConfig
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.targets.settings.device.dp
import com.ciallo.hyperbackground.hook.targets.settings.device.isNight

/** The verified Settings header adapter calls restore BEFORE every bind and bind AFTER
 * resolving only the resource-backed my_device header ID. No view index, title text,
 * obfuscated type or injected click handler participates in selecting the device row. */
internal object SettingsHomeDeviceCard {
    fun bind(itemView: View, paintCard: Boolean = true) {
        val row = itemView as? LinearLayout ?: return
        if (!HookRuntime.preferences().getBoolean(SettingsHomeLayoutConfig.DEVICE_INFO, false)) return
        if (row.childCount == 0 || row.getChildAt(0) is HomeDeviceInfoView) return
        if (row.context.packageName != "com.android.settings") return
        // Both audited XML variants contain the Android icon and title plus a native
        // widget_frame. Unknown shapes are left native, even if a header ID was reused.
        val label = row.findViewById<View>(android.R.id.title) as? TextView ?: return
        if (row.findViewById<View>(android.R.id.icon) !is ImageView ||
            row.findViewById<View>(android.R.id.widget_frame) !is ViewGroup) return
        val res = runCatching {
            row.context.createPackageContext(BuildConfig.APPLICATION_ID, 0)
                .createConfigurationContext(row.resources.configuration).resources
        }.getOrNull() ?: return
        val labels = runCatching { listOf(R.string.settings_home_info_os,
            R.string.settings_home_info_ram, R.string.settings_home_info_storage).map(res::getString) }.getOrNull() ?: return
        val stock = List(row.childCount, row::getChildAt)
        val padding = intArrayOf(row.paddingStart, row.paddingTop, row.paddingEnd, row.paddingBottom)
        val panel = HomeDeviceInfoView(row.context, stock, padding, row.contentDescription,
            label.textColors, label.typeface, labels)
        val savedBackground = row.background
        if (paintCard) panel.onMount = {
            StandaloneCardHooks.withStandaloneWrite {
                row.background = GradientDrawable().apply {
                    cornerRadius = row.dp(18f)
                    setColor(if (row.isNight()) 0x66333333 else 0x66ffffff)
                }
            }
            StandaloneCardHooks.registerBoundCard(row)
        }
        if (paintCard) panel.onUnmount = {
            StandaloneCardHooks.releaseBoundCard(row)
            StandaloneCardHooks.withStandaloneWrite { row.background = savedBackground }
        }
        // Keep host views, their listeners, params, and native click target intact.
        // Detaching rather than setting GONE prevents async updater callbacks from
        // making a native child visible over the information panel.
        runCatching {
            row.removeAllViews()
            row.setPaddingRelative(0, 0, 0, 0)
            row.addView(panel, LinearLayout.LayoutParams(-1, -2))
        }.onFailure { putBack(row, panel) }
    }

    fun restore(itemView: View) {
        val row = itemView as? LinearLayout ?: return
        if (row.childCount != 1) return
        val panel = row.getChildAt(0) as? HomeDeviceInfoView ?: return
        putBack(row, panel)
    }

    private fun putBack(row: LinearLayout, panel: HomeDeviceInfoView) {
        if (panel.parent === row) row.removeView(panel)
        panel.onMount = null; panel.onUnmount = null
        val p = panel.stockPadding
        row.setPaddingRelative(p[0], p[1], p[2], p[3])
        panel.stock.forEachIndexed { index, v ->
            if (v.parent == null) row.addView(v, index.coerceAtMost(row.childCount), v.layoutParams)
        }
        row.contentDescription = panel.stockDescription
    }
}
