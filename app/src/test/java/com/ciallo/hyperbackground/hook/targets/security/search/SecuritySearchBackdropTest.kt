package com.ciallo.hyperbackground.hook.targets.security.search

import org.junit.Assert.*
import org.junit.Test

class SecuritySearchBackdropTest {
    @Test fun onlyVerifiedOrdinarySearchMayClear() {
        val host = SearchMaskPolicy.APP_MANAGER
        assertTrue(SearchMaskPolicy.eligible(host, "search_mask", false, true, true))
        assertFalse(SearchMaskPolicy.eligible("com.miui.permcenter.permissions.PermissionsEditorActivity", "search_mask", false, true, true))
        assertFalse(SearchMaskPolicy.eligible(host, "content_mask", false, true, true))
        assertFalse(SearchMaskPolicy.eligible(host, "search_mask", true, true, true))
        assertFalse(SearchMaskPolicy.eligible(host, "search_mask", false, false, true))
        assertFalse(SearchMaskPolicy.eligible(host, "search_mask", false, true, false))
    }

    @Test fun dimAndAccentAreNotSearchFill() {
        assertTrue(SearchMaskPolicy.plainSearchColor(-1))
        assertTrue(SearchMaskPolicy.plainSearchColor(0xff000000.toInt()))
        assertFalse(SearchMaskPolicy.plainSearchColor(0x66000000))
        assertFalse(SearchMaskPolicy.plainSearchColor(0xff3482ff.toInt()))
        assertFalse(SearchMaskPolicy.plainSearchColor(null))
    }

    @Test fun repeatedGetterAndTeardownRestoreOnlyOurOwnWrite() {
        var paint: String? = "native"
        val lease = SearchMaskLease<String>()
        fun clear() = lease.clear(paint, { it == "native" }) { paint = it }
        fun restore() = lease.restore(paint) { paint = it }
        clear(); clear(); assertNull(paint)
        restore(); assertEquals("native", paint)
        clear(); paint = "new host paint"; restore()
        assertEquals("new host paint", paint)
        paint = "native"; clear(); paint = "accent"; clear()
        paint = null; restore(); assertNull(paint)
    }
}
