package com.ciallo.hyperbackground.hook.targets.messaging

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layer.MMS_ADAPT_AT
import com.ciallo.hyperbackground.hook.background.layer.MMS_ADAPT_DIRTY
import com.ciallo.hyperbackground.hook.background.layer.MMS_CHAT_SESSION
import com.ciallo.hyperbackground.hook.background.layer.MMS_RESCAN
import com.ciallo.hyperbackground.hook.background.layer.MMS_SESSION
import com.ciallo.hyperbackground.hook.background.layer.applyLayer
import com.ciallo.hyperbackground.hook.background.layer.removeLayer
import com.ciallo.hyperbackground.hook.background.layer.stopLayer
import com.ciallo.hyperbackground.hook.background.log
import com.ciallo.hyperbackground.hook.background.surface.adaptOpaqueSurfaces
import com.ciallo.hyperbackground.hook.background.surface.sampledSurfaceColors
import com.ciallo.hyperbackground.hook.background.surface.findActivity
import com.ciallo.hyperbackground.hook.background.surface.isDescendant
import com.ciallo.hyperbackground.hook.background.surface.isOpaqueNeutralSurface
import com.ciallo.hyperbackground.hook.background.surface.makeTransparent
import com.ciallo.hyperbackground.hook.background.surface.resolveId
import com.ciallo.hyperbackground.hook.background.surface.isTransientPopup
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

// 短信（com.android.mms）两条背景通道：
// 主页 MMS：会话列表、验证码/推广分类列表、短信内部各设置页共用；
// 聊天 MMS_CHAT：会话详情页（单/多收件人、RCS 机器人、拦截会话）与新建短信页独立。
internal fun applyMmsHome(activity: Activity?) {
    if (activity == null) return
    removeMmsChat(activity)
    applyLayer(activity, BackgroundContract.MMS, MMS_SESSION, false)
    if (activity.getAdditionalInstanceField(MMS_SESSION) == null) {
        removeMmsSurfaceRescan(activity)
    } else if (isMmsListActivity(activity.javaClass.name)) {
        adaptMmsListSurfaces(activity, false)
        installMmsSurfaceRescan(activity)
    }
}

internal fun applyMmsChat(activity: Activity?) {
    if (activity == null) return
    removeMmsHome(activity)
    // DEFAULT is intentionally empty; the resolver alone decides when to inherit.
    applyLayer(activity, BackgroundContract.MMS_CHAT, MMS_CHAT_SESSION, false)
    MmsComposerSurface.apply(activity)
}

// 列表类主页：列表项 selector 是纯白实底，需要中性色递归清除 + 重扫监听。
private fun isMmsListActivity(className: String?) = className in MMS_LIST_ACTIVITIES

private val MMS_LIST_ACTIVITIES = hashSetOf(
    "com.android.mms.ui.MmsTabActivity",
    // 验证码/推广/通知分类列表（y2 Fragment 宿主），列表项同为白底 ConversationListItem。
    "com.android.mms.ui.FlatMessageListActivity",
)

// 会话列表页：ConversationListItem 的 selector 底是纯白实底（miuix_appcompat_white），
// 复用联系人的不透明中性色递归清除方案（colorFilter 透明，不替换 background 保留 selector/padding），
// 但跳过 FAB 子树。仅作用于列表页；聊天页绝不走这里——收件气泡本身就是中性白（#ffffff/#f2f2f2）。
private fun adaptMmsListSurfaces(activity: Activity, throttled: Boolean) {
    try {
        if (throttled) {
            val last = activity.getAdditionalInstanceField(MMS_ADAPT_AT) as? Long
            val now = SystemClock.uptimeMillis()
            if (last != null && now - last < 200L) return
            activity.setAdditionalInstanceField(MMS_ADAPT_AT, now)
        }
        sampledSurfaceColors.clear()
        val content = activity.findViewById<View>(android.R.id.content) ?: return
        val fabId = resolveId(activity, "fab")
        val fab = if (fabId == 0) null else activity.findViewById<View>(fabId)
        adaptOpaqueSurfaces(content, true, content, fab)
    } catch (error: Throwable) {
        log("adaptMmsListSurfaces", error)
    }
}

// 与 installContactsSurfaceRescan 同构：OnGlobalLayout 只打 dirty 标，OnPreDraw 为 true
// 才真正遍历清除（绘制前一帧生效，无闪白），无布局变化时每帧只有一次 boolean 判断。
private fun installMmsSurfaceRescan(activity: Activity) {
    try {
        if (activity.getAdditionalInstanceField(MMS_RESCAN) == true) return
        val decor = activity.window?.decorView
        if (decor !is ViewGroup) return
        val observer = decor.viewTreeObserver
        if (!observer.isAlive) return

        val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            if (activity.isFinishing || activity.isDestroyed) return@OnGlobalLayoutListener
            val now = SystemClock.uptimeMillis()
            val last = activity.getAdditionalInstanceField(MMS_ADAPT_AT) as? Long ?: 0L
            if (now - last >= 16L) {
                activity.setAdditionalInstanceField(MMS_ADAPT_AT, now)
                activity.setAdditionalInstanceField(MMS_ADAPT_DIRTY, true)
            }
        }
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            if (activity.isFinishing || activity.isDestroyed) return@OnPreDrawListener true
            if (activity.getAdditionalInstanceField(MMS_ADAPT_DIRTY) == true) {
                activity.setAdditionalInstanceField(MMS_ADAPT_DIRTY, false)
                adaptMmsListSurfaces(activity, false)
            }
            true
        }
        observer.addOnGlobalLayoutListener(globalLayoutListener)
        observer.addOnPreDrawListener(preDrawListener)
        activity.setAdditionalInstanceField(MMS_RESCAN, arrayOf(globalLayoutListener, preDrawListener))
    } catch (error: Throwable) {
        log("installMmsSurfaceRescan", error)
    }
}

private fun removeMmsSurfaceRescan(activity: Activity) {
    try {
        val saved = activity.getAdditionalInstanceField(MMS_RESCAN)
        if (saved !is Array<*>) return
        val decor = activity.window?.decorView
        if (decor != null) {
            val observer = decor.viewTreeObserver
            if (observer.isAlive) {
                saved.forEach {
                    when (it) {
                        is ViewTreeObserver.OnGlobalLayoutListener -> observer.removeOnGlobalLayoutListener(it)
                        is ViewTreeObserver.OnPreDrawListener -> observer.removeOnPreDrawListener(it)
                    }
                }
            }
        }
        activity.setAdditionalInstanceField(MMS_RESCAN, null)
        activity.setAdditionalInstanceField(MMS_ADAPT_DIRTY, null)
    } catch (_: Throwable) {
    }
}

internal fun stopMmsHome(activity: Activity?) {
    stopLayer(activity, MMS_SESSION)
}

internal fun stopMmsChat(activity: Activity?) {
    stopLayer(activity, MMS_CHAT_SESSION)
}

internal fun destroyMmsHome(activity: Activity?) {
    removeMmsHome(activity)
}

internal fun destroyMmsChat(activity: Activity?) {
    removeMmsChat(activity)
}

private fun removeMmsHome(activity: Activity?) {
    if (activity == null) return
    try {
        removeMmsSurfaceRescan(activity)
        val old = activity.getAdditionalInstanceField(MMS_SESSION) as? LayerSession
        if (old != null) removeLayer(activity, MMS_SESSION, old)
    } catch (error: Throwable) {
        log("removeMmsHome", error)
    }
}

private fun removeMmsChat(activity: Activity?) {
    if (activity == null) return
    try {
        val old = activity.getAdditionalInstanceField(MMS_CHAT_SESSION) as? LayerSession
        if (old != null) removeLayer(activity, MMS_CHAT_SESSION, old)
    } catch (error: Throwable) {
        log("removeMmsChat", error)
    }
}

// View.setBackground hook 回调（短信进程）：列表项随 RecyclerView 回收重绑会恢复 selector
// 纯白底，在 setBackground 后立即清除，避免等绘制前扫描的延迟白块。
internal fun onMmsViewBackgroundChanged(view: View?) {
    if (view == null) return
    try {
        if(MmsComposerSurface.onBackgroundChanged(view))return
        if (MmsVerificationCards.owns(view)) return
        val activity = findActivity(view.context) ?: return
        if (!isMmsListActivity(activity.javaClass.name) || activity.getAdditionalInstanceField(MMS_SESSION) == null) return
        val content = activity.findViewById<View>(android.R.id.content) ?: return
        if (!isDescendant(view, content) || isTransientPopup(view)) return
        val bg = view.background
        if (bg != null && isOpaqueNeutralSurface(bg)) {
            makeTransparent(bg)
            view.invalidate()
        }
    } catch (_: Throwable) {
    }
}
