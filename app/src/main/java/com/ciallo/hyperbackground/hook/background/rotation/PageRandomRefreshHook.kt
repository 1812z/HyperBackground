package com.ciallo.hyperbackground.hook.background.rotation

import com.ciallo.hyperbackground.background.config.BackgroundSources
import com.ciallo.hyperbackground.background.config.BackgroundSourceMode

import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.globalWallpaperAllowedFor
import com.ciallo.hyperbackground.hook.background.hasGlobalBackground
import com.ciallo.hyperbackground.hook.background.usesGlobalBackground
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.PageRandomReceiver

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import java.util.Collections
import java.util.WeakHashMap

/** Runtime bridge used by hooked pages for the "rotate when a page opens" mode. */
object PageRandomRefreshHook {
    private const val REQUEST_DEBOUNCE_MS = 1200L
    private const val REQUEST_DELAY_MS = 350L

    private data class RequestStamp(val slot: String, val uptime: Long)

    private val requestStamps: MutableMap<Any, RequestStamp> =
        Collections.synchronizedMap(WeakHashMap())

    fun requestHome(activity: Activity) =
        request(activity, activity, BackgroundContract.HOME)

    fun requestDevice(activity: Activity, fragment: Any) =
        request(activity, fragment, BackgroundContract.DEVICE)

    fun requestContacts(activity: Activity) =
        request(activity, activity, BackgroundContract.CONTACTS)

    fun requestCalendar(activity: Activity) {
        if (activity.packageName == BackgroundContract.PACKAGE_CALENDAR && globalWallpaperAllowedFor(activity.packageName)) {
            request(activity, activity, BackgroundContract.CALENDAR)
        }
    }

    fun requestMmsHome(activity: Activity) =
        request(activity, activity, BackgroundContract.MMS)

    fun requestMmsChat(activity: Activity) = request(activity, activity, BackgroundContract.MMS_CHAT)

    fun requestGlobal(activity: Activity) {
        if (activity.packageName == BackgroundContract.PACKAGE_CONTACTS ||
            activity.packageName == BackgroundContract.PACKAGE_MMS ||
            activity.packageName == BackgroundContract.PACKAGE_CALENDAR ||
            activity.javaClass.name == "com.android.settings.MiuiSettings"
        ) return
        request(activity, activity, BackgroundContract.GLOBAL) {
            hasGlobalBackground(activity) ||
                usesGlobalBackground(activity)
        }
    }

    private fun request(
        context: Activity,
        target: Any,
        slot: String,
        eligibility: () -> Boolean = { true },
    ) {
        val requested = BackgroundSources.requestSlot(context.packageName, slot)
        val owner = rotationOwner(requested) ?: return
        val now = SystemClock.uptimeMillis()
        synchronized(requestStamps) {
            val previous = requestStamps[target]
            if (previous?.slot == slot && now - previous.uptime < REQUEST_DEBOUNCE_MS) return
            requestStamps[target] = RequestStamp(slot, now)
        }
        val task = Runnable {
            if (!context.isFinishing && !context.isDestroyed && rotationOwner(requested) == owner && eligibility()) sendRequest(context, owner)
        }
        val decor = runCatching { context.window.decorView }.getOrNull()
        if (decor == null || !decor.postDelayed(task, REQUEST_DELAY_MS)) task.run()
    }

    private fun rotationOwner(slot: String): String? {
        val prefs = runCatching { HookRuntime.preferences() }.getOrNull() ?: return null
        if (prefs.getInt(BackgroundContract.UI_RANDOM_BG_MODE, BackgroundContract.RANDOM_BG_MODE_MANUAL)
            != BackgroundContract.RANDOM_BG_MODE_PAGE) return null
        val choice = BackgroundSources.resolve(prefs, slot)
        return choice.owner.takeIf { choice.mode == BackgroundSourceMode.RANDOM && !BackgroundSources.frozen(prefs, it) }
    }

    private fun sendRequest(context: Context, slot: String) {
        val prefs = runCatching { HookRuntime.preferences() }.getOrNull() ?: return
        val token = prefs.getString(BackgroundContract.UI_RANDOM_BG_PAGE_TOKEN, null).orEmpty()
        if (token.isBlank()) return
        val appContext = context.applicationContext
        runCatching {
            appContext.sendBroadcast(
                Intent(BackgroundContract.ACTION_RANDOM_BG_PAGE_REQUEST)
                    .setComponent(ComponentName(BuildConfig.APPLICATION_ID, PageRandomReceiver::class.java.name))
                    .putExtra(BackgroundContract.EXTRA_RANDOM_BG_SLOT, slot)
                    .putExtra(BackgroundContract.EXTRA_RANDOM_BG_TOKEN, token),
            )
        }.onFailure { HookRuntime.log("[HyperBackground] Page random request failed: $it") }
    }
}
