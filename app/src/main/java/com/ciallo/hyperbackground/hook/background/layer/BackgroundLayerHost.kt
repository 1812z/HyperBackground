package com.ciallo.hyperbackground.hook.background.layer

import com.ciallo.hyperbackground.hook.background.config.HookBackgroundSource

import com.ciallo.hyperbackground.hook.targets.settings.DeviceShader
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.FrameLayout
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.background.log
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.removeAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

internal fun applyLayer(activity: Activity, slot: String, fieldKey: String, home: Boolean) {
    try {
        val source = HookBackgroundSource.query(activity, slot)
        val old = activity.getAdditionalInstanceField(fieldKey) as? LayerSession
        if (!source.exists) {
            if (BackgroundContract.GLOBAL == slot) {
                diagnostic(activity, "source-missing remote-file=" + BackgroundContract.remoteMediaName(slot))
            }
            if (old != null) removeLayer(activity, fieldKey, old)
            return
        }

        val contentView = activity.findViewById<View>(android.R.id.content)
        if (contentView !is ViewGroup) return
        val content: ViewGroup = contentView
        val host = selectLayerHost(activity, content, home)
        val transparentTopBar = host !== content

        // Keep the media in android.R.id.content. This is the path already verified on
        // device interconnection. Miuix secondary pages are the one deliberate exception:
        // their expanded action bar is a sibling of android.R.id.content, so the media must
        // sit one level higher in the known ActionBarOverlayLayout to continue behind the
        // status bar, back button and large title. We never promote to DecorView.
        if (old != null && !old.media.loadFailed && old.media.sourceKey() == source.cacheKey()
            && old.media.parent === host && (old.observedRoot === host || !old.media.isReady)
        ) {
            old.media.onHostResume()
            old.refresh(activity, home)
            return
        }
        if (old != null) removeLayer(activity, fieldKey, old)
        val originalRoot = if (content.childCount > 0) content.getChildAt(0) else null
        if(com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.isPanelActivity(activity) && originalRoot!=null) {
            // N() must already have padded this native root, not our media. Log only geometry.
            com.ciallo.hyperbackground.hook.runtime.HookRuntime.log("[HyperBackground] Remote native root before wallpaper: class=${originalRoot.javaClass.simpleName} topPadding=${originalRoot.paddingTop} actionBarHeight=${activity.actionBar?.height ?: 0}")
        }
        val media = BackgroundMediaView(activity, source)
        val mediaParams: ViewGroup.LayoutParams = if (host is FrameLayout)
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        else
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val session = LayerSession(media)
        host.addView(media, 0, mediaParams)
        activity.setAdditionalInstanceField(fieldKey, session)
        if (fieldKey == GLOBAL_SESSION && activity.packageName == BackgroundContract.PACKAGE_SETTINGS) {
            DeviceShader.wallpaperChanged(activity, media)
        }
        media.onReady = onReady@{
            if (!activity.isDestroyed && media.parent === host) {
                val applyStarted = com.ciallo.hyperbackground.hook.runtime.StartupTiming.start()
                com.ciallo.hyperbackground.hook.runtime.StartupTiming.backgroundReady()
                if (host !== content) session.clear(host)
                session.clear(content)
                if (originalRoot != null) session.clear(originalRoot)
                // Calendar owns its month/week/year surfaces. Never strip them with generic names.
                if (activity.packageName == BackgroundContract.PACKAGE_CALENDAR) {
                    session.attach(activity, host, home, transparentTopBar)
                    com.ciallo.hyperbackground.hook.targets.calendar.CalendarHooks.onBackgroundReady(activity)
                    com.ciallo.hyperbackground.hook.runtime.StartupTiming.backgroundApplied(applyStarted)
                    return@onReady
                }
                if (fieldKey == GLOBAL_SESSION && activity.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER) {
                    com.ciallo.hyperbackground.hook.targets.security.search.SecuritySearchBackdrop.onReady(activity, session)
                }
                if (com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.isPanelActivity(activity)) {
                    session.attach(activity,host,home,false)
                    com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.refresh()
                    com.ciallo.hyperbackground.hook.runtime.StartupTiming.backgroundApplied(applyStarted)
                    return@onReady
                }
                clearNamed(activity, session, "nestedheaderlayout")
                clearNamed(activity, session, "nested_header_layout")
                clearNamed(activity, session, "scroll_headers")
                clearNamed(activity, session, "main_content")
                if (!home) {
                    clearNamed(activity, session, "prefs_container")
                    clearNamed(activity, session, "preference_recyclerview")
                    clearNamed(activity, session, "recycler_view")
                    clearNamed(activity, session, "content")
                    clearNamed(activity, session, "content_view")
                    clearNamed(activity, session, "content_wrapper")
                    clearNamed(activity, session, "action_bar_activity_content")
                    clearNamed(activity, session, "area_content")
                    clearNamed(activity, session, "auto_content")
                    // 联系人详情页（PeopleDetailActivity）专用容器：头像模糊底 / 滚动容器 / 内容容器，
                    // 其背景可能是头像虚化或主题色而非中性色，通用中性底扫描清不掉，这里强制透明。
                    clearNamed(activity, session, "container_layout")
                    clearNamed(activity, session, "zoom_scrollview")
                    clearNamed(activity, session, "content_container")
                }
                session.attach(activity, host, home, transparentTopBar)
                com.ciallo.hyperbackground.hook.runtime.StartupTiming.backgroundApplied(applyStarted)
            }
        }
        if (BackgroundContract.GLOBAL == slot) {
            diagnostic(activity, "applied host=" + host.javaClass.name
                + " root=" + (if (originalRoot == null) "none" else originalRoot.javaClass.name)
                + " topBar=" + (if (transparentTopBar) "transparent" else "content-only")
                + " activity=" + activity.javaClass.name)
        }
    } catch (error: Throwable) {
        log("applyLayer/$slot", error)
    }
}

private fun selectLayerHost(activity: Activity?, content: ViewGroup, home: Boolean): ViewGroup {
    // MobileNetworkSettings uses MIUIX ActionBarOverlayLayout for page animation.
    // Keep the custom background outside that animated container so it does not
    // slide together with the page and create a ghost/double-background frame.
    if (activity != null
        && "com.android.phone" == activity.packageName
        && "com.android.phone.settings.MobileNetworkSettings" == activity.javaClass.name
    ) {
        try {
            val windowContent = activity.findViewById<View>(android.R.id.content)
            if (windowContent is ViewGroup) {
                val windowHost: ViewGroup = windowContent
                val parent: ViewParent? = windowHost.parent

                if (parent is ViewGroup
                    && parent.javaClass.name.contains("ActionBarOverlayLayout")
                ) {
                    return parent
                }
                return windowHost
            }
        } catch (error: Throwable) {
            log("selectLayerHost/MobileNetworkSettings", error)
        }
    }

    if (home || activity == null || com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.isPanelActivity(activity)) return content
    try {
        val parent = content.parent
        if (parent is ViewGroup && isMiuixActionBarHost(activity, parent)) {
            return parent
        }

        val id = activity.resources.getIdentifier(
            "action_bar_overlay_layout", "id", activity.packageName)
        val candidate = if (id == 0) null else activity.findViewById<View>(id)
        if (candidate is ViewGroup
            && candidate !== activity.window?.decorView
            && isAncestor(candidate, content)
            && isMiuixActionBarHost(activity, candidate)
        ) {
            return candidate
        }
    } catch (_: Throwable) {
    }
    return content
}

private fun isMiuixActionBarHost(activity: Activity?, view: ViewGroup?): Boolean {
    if (view == null) return false
    val cls = view.javaClass.name.lowercase()
    val idName = resourceEntryName(activity, view)
    return cls.contains("miuix.appcompat.internal.app.widget.actionbaroverlaylayout")
        || cls.contains("miuix.appcompat.internal.app.widget.actionbarmovablelayout")
        || "action_bar_overlay_layout" == idName
}

private fun isAncestor(ancestor: ViewGroup, child: View?): Boolean {
    var current: View? = child
    while (current != null) {
        if (current === ancestor) return true
        val parent: ViewParent? = current.parent
        current = if (parent is View) parent else null
    }
    return false
}

internal fun resourceEntryName(activity: Activity?, view: View?): String {
    if (activity == null || view == null || view.id == View.NO_ID || view.id == 0) return ""
    return try {
        activity.resources.getResourceEntryName(view.id).lowercase()
    } catch (_: Throwable) {
        ""
    }
}

internal fun diagnostic(activity: Activity, message: String) {
    try {
        val previous = activity.getAdditionalInstanceField(GLOBAL_DIAGNOSTIC)
        if (message == previous) return
        activity.setAdditionalInstanceField(GLOBAL_DIAGNOSTIC, message)
        com.ciallo.hyperbackground.hook.runtime.bridge.log("[HyperBackground] " + activity.packageName + " " + message)
        HookBackgroundSource.reportDiagnostic(message)
    } catch (_: Throwable) {
    }
}

internal fun stopLayer(activity: Activity?, fieldKey: String) {
    if (activity == null) return
    try {
        val s = activity.getAdditionalInstanceField(fieldKey) as? LayerSession
        if (s != null) s.media.onHostStop()
    } catch (error: Throwable) {
        log("stopLayer", error)
    }
}

internal fun removeLayer(activity: Activity, fieldKey: String, session: LayerSession) {
    if (fieldKey == GLOBAL_SESSION && activity.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER) {
        com.ciallo.hyperbackground.hook.targets.security.search.SecuritySearchBackdrop.onRemoved(activity, session)
    }
    if (fieldKey == GLOBAL_SESSION && activity.packageName == BackgroundContract.PACKAGE_SETTINGS) {
        DeviceShader.wallpaperChanged(activity, null)
    }
    activity.removeAdditionalInstanceField(fieldKey)
    val parent = session.media.parent as? ViewGroup
    if (parent != null) parent.removeView(session.media)
    session.media.dispose()
    session.detach()
    session.restore()
}

private fun clearNamed(activity: Activity, session: LayerSession, name: String) {
    val id = activity.resources.getIdentifier(name, "id", activity.packageName)
    if (id == 0) return
    val view = activity.findViewById<View>(id) ?: return
    session.clear(view)
}
