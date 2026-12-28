package com.ciallo.hyperbackground.hook.targets.security.search

/** Fail closed: security-center permissions/confirmation screens can share the same MIUIX classes. */
internal object SearchMaskPolicy {
    const val APP_MANAGER = "com.miui.appmanager.AppManagerMainActivity"

    fun eligible(activity: String, id: String, secure: Boolean, ready: Boolean, cleanup: Boolean): Boolean =
        activity == APP_MANAGER && id == "search_mask" && !secure && ready && cleanup

    // The verified MIUIX resource is solid white/light or black/dark. Leave tints and dim scrims native.
    fun plainSearchColor(color: Int?): Boolean = color == -1 || color == 0xff000000.toInt()
}

/** A host repaint wins over our old drawable; only restore a slot we actually cleared. */
internal class SearchMaskLease<T : Any> {
    private var saved: T? = null

    fun clear(current: T?, accepts: (T) -> Boolean, write: (T?) -> Unit) {
        if (current == null) return
        saved = null
        if (!accepts(current)) return
        saved = current
        write(null)
    }

    fun restore(current: T?, write: (T?) -> Unit) {
        val old = saved ?: return
        saved = null
        if (current == null) write(old)
    }
}
