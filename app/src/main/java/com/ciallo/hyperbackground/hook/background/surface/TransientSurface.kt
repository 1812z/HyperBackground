package com.ciallo.hyperbackground.hook.background.surface

import android.view.View
import android.view.ViewGroup

internal fun isTransientPopup(view: View): Boolean {
    // PopupWindow and Dialog have their own window, but can share the Activity Context.
    // Some MIUIX panels are hosted in the Activity window instead; exclude those too.
    var node: View? = view
    while (node != null) {
        val type = node.javaClass.name
        if (type == "miuix.appcompat.internal.widget.DialogParentPanel2" ||
            type == "miuix.popupwidget.widget.PopupView" ||
            type == "android.widget.PopupWindow\$PopupDecorView" ||
            (type == "miuix.smooth.SmoothFrameLayout2" && isMmsListPopup(node))
        ) return true
        node = node.parent as? View
    }
    return false
}

private fun isMmsListPopup(frame: View): Boolean {
    val group = frame as? ViewGroup ?: return false
    for (i in 0 until group.childCount) {
        val spring = group.getChildAt(i) as? ViewGroup ?: continue
        if (spring.javaClass.name != "miuix.springback.view.SpringBackLayout") continue
        for (j in 0 until spring.childCount) {
            if (spring.getChildAt(j) is android.widget.ListView) return true
        }
    }
    return false
}
