package com.ciallo.hyperbackground.hook.materials

import com.ciallo.hyperbackground.hook.materials.popup.PopupLayoutPolicy
import org.junit.Assert.*
import org.junit.Test

class PopupLayoutPolicyTest {
    @Test fun independentMenusRemainNativeOnlyInVerifiedAffectedPackages() {
        assertTrue(PopupLayoutPolicy.leaveIndependentMenusNative("com.android.mms"))
        assertTrue(PopupLayoutPolicy.leaveIndependentMenusNative("com.android.contacts"))
        assertFalse(PopupLayoutPolicy.leaveIndependentMenusNative("com.android.calendar"))
        assertFalse(PopupLayoutPolicy.leaveIndependentMenusNative("com.miui.notes"))
        assertEquals(setOf("miuix_appcompat_popup_menu_view"),
            PopupLayoutPolicy.menuLayoutsFor("com.android.mms"))
        assertEquals(setOf("miuix_appcompat_popup_menu_view"),
            PopupLayoutPolicy.menuLayoutsFor("com.android.contacts"))
        assertEquals(PopupLayoutPolicy.menus, PopupLayoutPolicy.menuLayoutsFor("com.miui.notes"))
    }
    @Test fun onlyVerifiedLiveActivityMenuCanUseOverlaySampling() {
        assertTrue(PopupLayoutPolicy.sameWindowMenu(true,true,true,true))
        assertFalse(PopupLayoutPolicy.sameWindowMenu(false,true,true,true))
        assertFalse(PopupLayoutPolicy.sameWindowMenu(true,false,true,true))
        assertFalse(PopupLayoutPolicy.sameWindowMenu(true,true,false,true))
        assertFalse(PopupLayoutPolicy.sameWindowMenu(true,true,true,false))
    }
    @Test fun noMenuItemScrimOrEditorIsAnOwner() {
        assertTrue("miuix_appcompat_popup_menu_view" in PopupLayoutPolicy.menus)
        assertTrue("miuix_bottom_sheet_dialog" in PopupLayoutPolicy.sheets)
        assertFalse("miuix_appcompat_popup_menu_item" in PopupLayoutPolicy.menus)
        assertFalse("fragment_edit_event" in PopupLayoutPolicy.sheets)
        assertFalse("miuix_appcompat_action_sheet_dim_bg" in PopupLayoutPolicy.sheets)
    }
    @Test fun clearOnlyOpaqueNeutralCoversAndKeepControlColors() {
        assertTrue(PopupLayoutPolicy.plainCover(0xfff6f7f8.toInt()))
        assertFalse(PopupLayoutPolicy.plainCover(0xff3282ff.toInt()))
        assertFalse(PopupLayoutPolicy.plainCover(0x66ffffff))
    }
    @Test fun headerButtonsAndUnroundedListsAreNotSheetCards() {
        assertTrue(PopupLayoutPolicy.isCard(331,360,110,48,20f))
        assertFalse(PopupLayoutPolicy.isCard(120,360,65,48,20f))
        assertFalse(PopupLayoutPolicy.isCard(330,360,24,48,20f))
        assertFalse(PopupLayoutPolicy.isCard(350,360,144,48,0f))
    }
}
