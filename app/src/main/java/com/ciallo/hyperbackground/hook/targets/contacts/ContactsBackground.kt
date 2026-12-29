package com.ciallo.hyperbackground.hook.targets.contacts

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadBackdropView
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadBackgroundController
import com.ciallo.hyperbackground.hook.background.layer.CONTACTS_ADAPT_AT
import com.ciallo.hyperbackground.hook.background.layer.CONTACTS_ADAPT_DIRTY
import com.ciallo.hyperbackground.hook.background.layer.CONTACTS_BG_SAVED
import com.ciallo.hyperbackground.hook.background.layer.CONTACTS_RESCAN
import com.ciallo.hyperbackground.hook.background.layer.CONTACTS_SESSION
import com.ciallo.hyperbackground.hook.background.layer.LayerSession
import com.ciallo.hyperbackground.hook.background.layer.applyLayer
import com.ciallo.hyperbackground.hook.background.layer.removeLayer
import com.ciallo.hyperbackground.hook.background.layer.stopLayer
import com.ciallo.hyperbackground.hook.background.log
import com.ciallo.hyperbackground.hook.background.matchesContactsSettings
import com.ciallo.hyperbackground.hook.background.surface.adaptOpaqueSurfaces
import com.ciallo.hyperbackground.hook.background.surface.sampledSurfaceColors
import com.ciallo.hyperbackground.hook.background.surface.findActivity
import com.ciallo.hyperbackground.hook.background.surface.isDescendant
import com.ciallo.hyperbackground.hook.background.surface.isOpaqueNeutralSurface
import com.ciallo.hyperbackground.hook.background.surface.makeTransparent
import com.ciallo.hyperbackground.hook.background.surface.resolveFrameworkId
import com.ciallo.hyperbackground.hook.background.surface.resolveId
import com.ciallo.hyperbackground.hook.background.surface.isTransientPopup
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import com.ciallo.hyperbackground.hook.runtime.bridge.setAdditionalInstanceField

// 缓存联系人进程内的资源 id（进程内固定），避免每次布局回调都走 getIdentifier 慢查询。-1=未解析。
private var contactsBgViewId = -1

// 通讯录与拨号主界面（PeopleActivity，拨号盘/联系人共用同一 Activity）独立背景通道。
internal fun applyContacts(activity: Activity?) {
    if (activity == null) return
    if (!matchesContactsSettings(activity.javaClass.name)) {
        removeContacts(activity)
        return
    }
    applyLayer(activity, BackgroundContract.CONTACTS, CONTACTS_SESSION, false)
    DialpadBackgroundController.refresh(activity)
    adaptContactsSurfaces(activity, false)
    installContactsSurfaceRescan(activity)
}

// 拨号盘 / 列表适配：
//  1) 拨号盘背景板（dialer_background_view，背景是 dialer_background_new 9-patch，浅/深色都不透明）
//     整体设 alpha 让背景透出，同时不碰装数字键的 dialpad_container，保证按键清晰可读。
//  2) 联系人列表遮挡背景的不透明中性色（黑/白/灰）背景层——深色下现有逻辑已透出，但浅色下列表
//     条目（HyperCellLayout content_layout）、列表容器（drawer_layout）等会铺满不透明白，挡住背景。
//     遍历视图树，对「不透明中性色」背景的 View 清除背景（深浅通吃），保留半透明卡片/渐变遮罩不动。
//     列表条目随 RecyclerView 滚动复用重建，靠常驻布局监听持续补清。
// throttled=true 时对高频布局回调做 200ms 节流，避免滚动列表时反复无谓执行。
private fun adaptContactsSurfaces(activity: Activity, throttled: Boolean) {
    try {
        if (throttled) {
            val last = activity.getAdditionalInstanceField(CONTACTS_ADAPT_AT) as? Long
            val now = SystemClock.uptimeMillis()
            if (last != null && now - last < 200L) return
            activity.setAdditionalInstanceField(CONTACTS_ADAPT_AT, now)
        }
        sampledSurfaceColors.clear()

        val enabled = HookRuntime.preferences().getBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, true)

        // 资源 id 进程内固定，只解析一次后缓存复用。
        if (contactsBgViewId == -1) contactsBgViewId = resolveId(activity, "dialer_background_view")

        // 拨号盘的透明度 / 自定义背景全部由 DialpadBackgroundController（Hook DialpadLayout.onFinishInflate）
        // 在首帧前一次性处理，这里不再逐帧 setAlpha——否则会与 inflate 时的设置反复抢夺、造成闪屏，
        // 且逐帧 setAlpha 也会把自定义模式下归零的原生底又冒出来盖住自定义图。此处仅取 bgView 句柄用于
        // 下面遍历清除时跳过它及其整棵子树（含自定义 media / 9-patch 原生底）。
        val bgView = if (contactsBgViewId == 0) null else activity.findViewById<View>(contactsBgViewId)

        // 只从内容层（android.R.id.content）往下清，绝不碰 DecorView / content_parent 等窗口级
        // 顶层容器——那些不透明中性底是整个窗口的“实底”，抹成透明会让多任务缩放动画时穿透看到
        // 底层桌面/上个应用（频闪），且破坏页面明度层次（观感变暗变平）。
        // 同时跳过拨号盘背景板 bgView 及其子树：它由上面的 setAlpha 专门调透明度，若被通用中性底
        // 清除逻辑把背景换成透明，setAlpha 滑块就再无视觉效果（键盘恒定透明），即透明度调节失效。
        val content = activity.findViewById<View>(android.R.id.content)
        if (content != null) adaptOpaqueSurfaces(content, enabled, content, bgView)

        // 联系人详情页（PeopleDetailActivity）的头像虚化底 / 滚动 / 内容容器背景是非中性色
        // （头像模糊或主题色），通用中性底扫描清不掉；这里随重扫描一并清成透明，让模块背景透出。
        if (enabled) {
            clearContactsDetailSurface(activity, "container_layout")
            clearContactsDetailSurface(activity, "zoom_scrollview")
            clearContactsDetailSurface(activity, "content_container")
        }

        // 搜索是 Miuix SearchActionMode 拉起的覆盖层（ContactsSearchFragment 的 DispatchFrameLayout），
        // 挂在 DecorView 下、android.R.id.content 之外，故上面按 content 收窄的遍历扫不到它——搜索后
        // 结果列表里某层不透明白容器会挡住背景（上半白、下半透出的分界即源于此）。这里按 Miuix 框架
        // id search_mask 从 DecorView 定位该覆盖层，只清其内部子树（跳过 mask 自身：那是设计用的搜索
        // 遮罩层，且清它无意义），把搜索结果列表里的不透明中性底一并透出。search_mask 未出现时（未进入
        // 搜索）findViewById 返回 null，直接跳过。
        val decor = activity.window?.decorView
        if (decor != null) {
            val maskId = resolveFrameworkId(activity, "search_mask")
            val searchMask = if (maskId == 0) null else decor.findViewById<View>(maskId)
            if (searchMask is ViewGroup) {
                for (i in 0 until searchMask.childCount) {
                    adaptOpaqueSurfaces(searchMask.getChildAt(i), enabled, null, bgView)
                }
            }
        }
    } catch (error: Throwable) {
        log("adaptContactsSurfaces", error)
    }
}

internal fun adaptContactsPinnedHeader(header: View) {
    // The semantic renderer may also draw other sticky views. Verify our native
    // single-TextView LinearLayout with the three-argument header constructor.
    if (header !is android.widget.LinearLayout || header.childCount != 1 ||
        header.getChildAt(0) !is android.widget.TextView ||
        header.javaClass.declaredConstructors.none { ctor ->
            ctor.parameterTypes.contentEquals(arrayOf(android.content.Context::class.java,
                android.util.AttributeSet::class.java, View::class.java))
        }) return
    val activity = findActivity(header.context) ?: return
    if (activity.packageName != BackgroundContract.PACKAGE_CONTACTS ||
        !matchesContactsSettings(activity.javaClass.name)) return
    val enabled = HookRuntime.preferences().getBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, true)
    // 只处理该标题自身及其文字底色，不触及 RecyclerView 或其它悬浮窗。
    adaptOpaqueSurfaces(header, enabled, null, null)
}

// 供 View.setBackground hook 回调调用：item 重绑时一定会 setBackground，在调用后立即清除
// 不透明中性色底色，避免等全局布局/绘制前扫描的延迟白块。只处理联系人 content 子树内、且非
// 拨号盘背景板的 view；它由独立的拨号盘控制器管理，不参与列表背景透明化。
internal fun onViewBackgroundChanged(view: View?) {
    if (view == null || BusinessHallTabs.owns(view) || view.getAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD) == true) return
    try {
        if (!HookRuntime.preferences().getBoolean(BackgroundContract.CONTACTS_SURFACE_ADAPT, true)) return
        val activity = findActivity(view.context) ?: return
        if (!matchesContactsSettings(activity.javaClass.name)) return
        val content = activity.findViewById<View>(android.R.id.content) ?: return
        if (!isDescendant(view, content) || isTransientPopup(view)) return
        // 跳过拨号盘背景板及其子树（由 setAlpha 专门处理）。
        val bgViewId = resolveId(activity, "dialer_background_view")
        if (bgViewId != 0) {
            val bgView = activity.findViewById<View>(bgViewId)
            if (bgView != null && isDescendant(view, bgView)) return
        }
        val bg = view.background
        if (bg != null && isOpaqueNeutralSurface(bg)) {
            makeTransparent(bg)
            view.invalidate()
        }
    } catch (_: Throwable) {
    }
}

// 联系人详情页（SubActivity / PeopleDetailActivity）的头像虚化底、滚动容器、内容容器，
// 其背景往往是头像虚化或主题色而非中性色，通用中性底扫描清不掉；按 id 定位后强制置透明，
// 首次记录原始背景供适配关闭时还原。
private fun clearContactsDetailSurface(activity: Activity, name: String) {
    val id = activity.resources.getIdentifier(name, "id", activity.packageName)
    if (id == 0) return
    val view = activity.findViewById<View>(id) ?: return
    val bg = view.background
    if (bg == null) return
    val saved = view.getAdditionalInstanceField(CONTACTS_BG_SAVED + "_" + name)
    if (saved == null) view.setAdditionalInstanceField(CONTACTS_BG_SAVED + "_" + name, bg)
    view.background = ColorDrawable(Color.TRANSPARENT)
}

// 双监听器配合：
//   OnGlobalLayoutListener：布局变化时只设一个 dirty 标记（极轻量，带 16ms 节流防抖）。
//   OnPreDrawListener：每帧只检查 dirty 标记，为 true 才真正遍历清除，并在绘制前一帧生效
//   （无闪烁），随后重置标记——没有布局变化时每帧只做一次 boolean 判断，几乎零开销。
// 拨号盘键盘是点击后异步 inflate 的，Activity 生命周期回调抓不到它出现的那一刻；需要在其出现后
// 补设 alpha / 清一次列表底。列表项随 RecyclerView 回收重绑会恢复不透明底色，必须在绘制前清除
// 否则会闪白块；但每帧遍历整棵树又会卡。
//
private fun installContactsSurfaceRescan(activity: Activity) {
    try {
        if (activity.getAdditionalInstanceField(CONTACTS_RESCAN) == true) return
        val decor = activity.window?.decorView
        if (decor !is ViewGroup) return
        val observer = decor.viewTreeObserver
        if (!observer.isAlive) return

        val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            if (activity.isFinishing || activity.isDestroyed) return@OnGlobalLayoutListener
            val now = SystemClock.uptimeMillis()
            val last = activity.getAdditionalInstanceField(CONTACTS_ADAPT_AT) as? Long ?: 0L
            if (now - last >= 16L) {
                activity.setAdditionalInstanceField(CONTACTS_ADAPT_AT, now)
                activity.setAdditionalInstanceField(CONTACTS_ADAPT_DIRTY, true)
            }
        }
        val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            if (activity.isFinishing || activity.isDestroyed) return@OnPreDrawListener true
            val dirty = activity.getAdditionalInstanceField(CONTACTS_ADAPT_DIRTY) == true
            if (dirty) {
                activity.setAdditionalInstanceField(CONTACTS_ADAPT_DIRTY, false)
                adaptContactsSurfaces(activity, false)
            }
            true
        }
        observer.addOnGlobalLayoutListener(globalLayoutListener)
        observer.addOnPreDrawListener(preDrawListener)
        // 用数组保存两个监听器引用，便于销毁时一并摘除。
        activity.setAdditionalInstanceField(CONTACTS_RESCAN, arrayOf(globalLayoutListener, preDrawListener))
    } catch (error: Throwable) {
        log("installContactsSurfaceRescan", error)
    }
}

private fun removeContactsSurfaceRescan(activity: Activity) {
    try {
        val saved = activity.getAdditionalInstanceField(CONTACTS_RESCAN)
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
        activity.setAdditionalInstanceField(CONTACTS_RESCAN, null)
        activity.setAdditionalInstanceField(CONTACTS_ADAPT_DIRTY, null)
    } catch (_: Throwable) {
    }
}

internal fun stopContacts(activity: Activity?) {
    stopLayer(activity, CONTACTS_SESSION)
}

internal fun destroyContacts(activity: Activity?) {
    removeContacts(activity)
}

private fun removeContacts(activity: Activity?) {
    if (activity == null) return
    try {
        removeContactsSurfaceRescan(activity)
        val old = activity.getAdditionalInstanceField(CONTACTS_SESSION) as? LayerSession
        if (old != null) removeLayer(activity, CONTACTS_SESSION, old)
    } catch (error: Throwable) {
        log("removeContacts", error)
    }
}
