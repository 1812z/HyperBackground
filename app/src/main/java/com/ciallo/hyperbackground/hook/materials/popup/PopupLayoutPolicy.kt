package com.ciallo.hyperbackground.hook.materials.popup

/** Resource identities survive class obfuscation; a recognized layout is still checked for its owner. */
internal object PopupLayoutPolicy {
    val menus = setOf("miuix_appcompat_popup_menu_view", "miuix_appcompat_hyper_popup_list",
        "miuix_appcompat_drop_down_popup_list", "miuix_appcompat_list_popup_list")
    val sheets = setOf("miuix_bottom_sheet_modal_view", "miuix_bottom_sheet_dialog",
        "miuix_anchor_bottom_sheet_modal_view", "design_bottom_sheet_dialog")
    // MIUIX editor layouts use a separate opaque page root inside the modal. The XML
    // identity alone gives no permission to alter it; require a live sheet ancestor.
    val sheetCovers=setOf("fragement_bottom_sheet_tabs_demo","fragment_bottom_sheet_tabs_demo")
    // MMS/Contacts HyperPopupWindow menus use a separate Window and OEM denies
    // backdrop blur. Keep those menus native; do not clear their fill or sample another window.
    fun leaveIndependentMenusNative(packageName: String?): Boolean =
        packageName == "com.android.mms" || packageName == "com.android.contacts"

    fun menuLayoutsFor(packageName: String): Set<String> =
        if (leaveIndependentMenusNative(packageName)) setOf("miuix_appcompat_popup_menu_view") else menus

    fun sameWindowMenu(verifiedLayout: Boolean, attached: Boolean, activityDecor: Boolean, activeRoot: Boolean): Boolean =
        verifiedLayout && attached && activityDecor && activeRoot
    fun plainCover(color: Int): Boolean {
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        return color ushr 24 == 255 && maxOf(r,g,b) - minOf(r,g,b) <= 20
    }
    fun isCard(width: Int, ownerWidth: Int, height: Int, minHeight: Int, radius: Float): Boolean =
        ownerWidth > 0 && width >= ownerWidth * 0.7f && height >= minHeight && radius > 0f
}
