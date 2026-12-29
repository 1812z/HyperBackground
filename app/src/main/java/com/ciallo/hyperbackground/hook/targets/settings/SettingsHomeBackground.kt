package com.ciallo.hyperbackground.hook.targets.settings

import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.appearance.TextColorOverride
import com.ciallo.hyperbackground.hook.background.layer.HOME_SESSION
import com.ciallo.hyperbackground.hook.background.layer.ORIGINAL_TEXT_COLOR
import com.ciallo.hyperbackground.hook.background.layer.applyLayer
import com.ciallo.hyperbackground.hook.background.layer.stopLayer
import com.ciallo.hyperbackground.hook.background.log
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.removeAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

internal fun applyHome(activity: Activity?) {
    if (activity == null) return
    com.ciallo.hyperbackground.hook.targets.settings.home.SettingsHomeGridHook.refresh(activity)
    applyLayer(activity, BackgroundContract.HOME, HOME_SESSION, true)
    applyFontMode(activity)
}

internal fun stopHome(activity: Activity?) {
    stopLayer(activity, HOME_SESSION)
}

internal fun applyFontMode(activity: Activity?) {
    if (activity == null) return
    try {
        val s = HookBackgroundSource.query(activity, BackgroundContract.HOME)
        val root = activity.findViewById<View>(android.R.id.content) ?: return
        applyTextRecursive(root, s.fontMode)
    } catch (error: Throwable) {
        log("applyFontMode", error)
    }
}

private fun applyTextRecursive(view: View?, mode: Int) {
    if (view is TextView) {
        val saved = view.getAdditionalInstanceField(ORIGINAL_TEXT_COLOR)
        if (mode == BackgroundContract.FONT_FOLLOW) {
            if (saved is Int) {
                view.setTextColor(saved)
                view.removeAdditionalInstanceField(ORIGINAL_TEXT_COLOR)
            }
        } else {
            if (saved !is Int) view.setAdditionalInstanceField(ORIGINAL_TEXT_COLOR, view.currentTextColor)
            TextColorOverride.apply(view, mode)
        }
    }
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) applyTextRecursive(view.getChildAt(i), mode)
    }
}
