package com.ciallo.hyperbackground.hook.background

import android.app.Activity
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.layer.GLOBAL_SESSION
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layer.applyLayer
import com.ciallo.hyperbackground.hook.background.layer.diagnostic
import com.ciallo.hyperbackground.hook.background.layer.removeLayer
import com.ciallo.hyperbackground.hook.background.layer.stopLayer
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField

internal fun applyGlobal(activity: Activity?) {
    if (activity == null) return
    if (shouldSkipGlobal(activity)) {
        diagnostic(activity, "skip " + activity.javaClass.name)
        removeGlobal(activity)
        return
    }
    applyLayer(activity, BackgroundContract.GLOBAL, GLOBAL_SESSION, false)
}

/** True when this Activity is actually rendered by the generic/global background channel. */
internal fun usesGlobalBackground(activity: Activity?): Boolean =
    activity != null && !shouldSkipGlobal(activity)

/** Fast path used after the first frame to avoid repeating structural page detection. */
internal fun hasGlobalBackground(activity: Activity?): Boolean {
    if (activity == null) return false
    val session = activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession
        ?: return false
    return !session.media.isDisposed && session.media.parent != null
}

internal fun stopGlobal(activity: Activity?) {
    stopLayer(activity, GLOBAL_SESSION)
}

internal fun destroyGlobal(activity: Activity?) {
    removeGlobal(activity)
}

internal fun removeGlobal(activity: Activity?) {
    if (activity == null) return
    try {
        val old = activity.getAdditionalInstanceField(GLOBAL_SESSION) as? LayerSession
        if (old != null) removeLayer(activity, GLOBAL_SESSION, old)
    } catch (error: Throwable) {
        log("removeGlobal", error)
    }
}
