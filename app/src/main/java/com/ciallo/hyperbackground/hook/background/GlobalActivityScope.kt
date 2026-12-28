package com.ciallo.hyperbackground.hook.background

import android.app.Activity
import android.content.res.TypedArray
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.hook.background.layer.DEVICE_ACTIVE
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField

internal fun shouldSkipGlobal(activity: Activity): Boolean {
    val packageName = activity.packageName
    val className = activity.javaClass.name

    // Keep permission / authorization / transient confirmation windows fully native.
    if (isSensitiveTransientActivity(className) || isSensitiveTransientWindow(activity)) return true

    // 「全局壁纸」总控整条 GLOBAL 通道：组件作用域一处（全局）、软件作用域每包一处。
    // 关闭即该包所有大页面退回原生底；默认开启，所以默认行为与之前一致。
    if (!globalWallpaperAllowedFor(packageName)) return true

    if (BackgroundContract.PACKAGE_SETTINGS == packageName) {
        if ("com.android.settings.MiuiSettings" == className) return true
        return activity.getAdditionalInstanceField(DEVICE_ACTIVE) == true
    }

    // Only known full-screen settings surfaces are accepted in cross-package processes.
    // Pairing, login, permission, payment and other transient/sensitive windows stay native.
    if (BackgroundContract.PACKAGE_MILINK == packageName) {
        return !(className.contains(".ui.connectivitysettings.")
            || className == "com.milink.ui.setting.SettingActivity"
            || className.endsWith(".NetWorkingActivity"))
    }

    if (BackgroundContract.PACKAGE_PHONE == packageName) {
        return !matchesPhoneSettings(className)
    }

    if (BackgroundContract.PACKAGE_ACCOUNT == packageName) {
        return !matchesAccountSettings(className)
    }

    if (BackgroundContract.PACKAGE_THEME_MANAGER == packageName) {
        return !matchesThemeSettings(className)
    }

    if (BackgroundContract.PACKAGE_HOME == packageName) {
        return !matchesHomeSettings(className)
    }

    if (BackgroundContract.PACKAGE_SECURITY_CENTER == packageName) {
        return !matchesSecurityCenterSettings(className)
    }

    if (BackgroundContract.PACKAGE_POWER_KEEPER == packageName) {
        // PowerKeeper is scoped only after the full-screen/transient-window checks above.
        return false
    }

    if (BackgroundContract.PACKAGE_MI_SETTINGS == packageName) {
        return !matchesMiSettings(className)
    }

    // 通讯录与拨号由独立的 contacts 通道处理，global 一律跳过。
    if (BackgroundContract.PACKAGE_CONTACTS == packageName) {
        return true
    }

    // 短信由独立的 mms 通道处理，global 一律跳过。
    if (BackgroundContract.PACKAGE_MMS == packageName || BackgroundContract.PACKAGE_CALENDAR == packageName) {
        return true
    }

    // 通用通道：以上「单独适配过规则」的进程之外，一律交给结构判定——只要当前窗口是
    // 全屏且已承载内容的大页面就套用全局背景（见 isGenericFullScreenPage）。
    // 这是 dynamic 那套「不看包名、只看结构」的思路在背景通道上的落地：新增一个应用
    // 不必再往这里补关键词表，把它加进 LSPosed 作用域即可。
    return !isGenericFullScreenPage(activity)
}

/**
 * 通用页面判定：与 dynamic 的 CardSurfaceDetector 同源——不看包名、不看资源 id，
 * 只看窗口结构本身。这里判的是「当前 Activity 是不是一个全屏、已承载内容的大页面」：
 *
 *  1. 窗口必须是不透明的全屏窗口（宽高均为 MATCH_PARENT）。浮窗、半透明、对话框形态
 *     （权限 / 支付 / 登录 / 凭据 / 选择器）在 [isSensitiveTransientWindow] 里已排除，
 *     这里再兜一次，保证本判定自成闭环、可独立复用。
 *  2. 内容层 android.R.id.content 存在，且至少有一个可见子视图——空窗口、纯骨架、
 *     无内容的中转 Activity 不挂。
 *
 * 刻意不卡「内容量出来多大」：onContentChanged 时尺寸还是 0，卡尺寸会让首帧挂不上、
 * 退化成 post 异步补挂，于是先绘制原生底色再补背景、闪一下。宁可让空页面也挂上背景
 * （随后 inflate 的内容会盖住它，无副作用），也不牺牲首帧无闪。
 */
private fun isGenericFullScreenPage(activity: Activity?): Boolean {
    if (activity == null) return false
    try {
        val lp = activity.window?.attributes ?: return false
        if (lp.width != WindowManager.LayoutParams.MATCH_PARENT
            || lp.height != WindowManager.LayoutParams.MATCH_PARENT
        ) {
            return false
        }
    } catch (_: Throwable) {
        return false
    }
    val content = activity.findViewById<View>(android.R.id.content) as? ViewGroup ?: return false
    for (i in 0 until content.childCount) {
        if (content.getChildAt(i).visibility == View.VISIBLE) return true
    }
    return false
}

private fun isSensitiveTransientWindow(activity: Activity?): Boolean {
    if (activity == null) return false
    var a: TypedArray? = null
    try {
        val attrs = intArrayOf(android.R.attr.windowIsTranslucent, android.R.attr.windowIsFloating)
        a = activity.obtainStyledAttributes(attrs)
        if (a.getBoolean(0, false) || a.getBoolean(1, false)) return true
    } catch (_: Throwable) {
    } finally {
        try {
            a?.recycle()
        } catch (_: Throwable) {
        }
    }
    try {
        val w: Window? = activity.window
        if (w != null) {
            val lp = w.attributes
            if (lp != null && (lp.width != WindowManager.LayoutParams.MATCH_PARENT
                    || lp.height != WindowManager.LayoutParams.MATCH_PARENT)
                && lp.width > 0 && lp.height > 0
            ) return true
        }
    } catch (_: Throwable) {
    }
    return false
}

private fun isSensitiveTransientActivity(className: String?): Boolean {
    if (className == null) return false
    val n = className.lowercase()
    return n.contains("permissionactivity")
        || n.contains("requirepermission")
        || n.contains("permissiondialog")
        || n.contains("authorization")
        || n.contains("authorize")
        || n.contains("accesscheckactivity")
        || n.contains("confirmcredential")
        || n.contains("credential")
        || n.contains("password")
        || n.contains("pinactivity")
        || n.contains("payment")
        || n.contains("wallet")
        || n.contains("login")
        || n.contains("signin")
        || n.contains("oauth")
        || n.contains("passport")
        || n.contains("emergency")
        || n.contains("dialer")
        || n.contains("incall")
        || n.contains("confirmdialog")
        || n.contains("grant")
        || n.endsWith("ctaactivity")
        || n.contains("transparentactivity")
        || n.contains("dialogactivity")
}

private fun matchesPhoneSettings(className: String?): Boolean {
    val n = className?.lowercase() ?: ""
    return n.startsWith("com.android.phone.settings.")
        || n.contains("setting")
        || n.contains("calloptions")
        || n.contains("callbarringoptions")
        || n.contains("callfeaturessetting")
        || n.contains("callforwardtype")
        || n.contains("callforwardoptions")
        || n.contains("additionalcalloptions")
        || n.endsWith("fivegnrcasettingactivity")
        || n.endsWith("nrdisplayactivity")
}

private fun matchesAccountSettings(className: String?): Boolean {
    val n = className?.lowercase() ?: ""
    return n.contains(".settings.")
        || n.contains("accountsettings")
        || n.contains("accountsecurity")
        || n.contains("agreementandprivacy")
        || n.contains("systemadactivity")
        || n.contains("userdetailinfo")
        || n.contains("userphoneinfo")
        || n.contains("devicesettinglist")
        || n.contains("devicedetailinfo")
        || n.contains("snslistactivity")
        || n.contains("snsaccountactivity")
}

private fun matchesThemeSettings(className: String?): Boolean {
    val n = className?.lowercase() ?: ""
    return n.contains(".settings.")
        || n.contains("themesettings")
        || n.contains("themepreference")
        || n.contains("themeabout")
        || n.endsWith(".activity.themetabactivity")
        || n.contains("themeandwallpaper")
        || n.contains("wallpapersettings")
        || n.contains("wallpapersubsetting")
        || n.contains("wallpapertabactivity")
        || n.contains("wallpapermiuitab")
        || n.contains("privacysettings")
        || n.contains("authoritymanagement")
        || n.contains("supportthemeactivity")
        || n.contains("personalize")
        || n.contains("aifromsettings")
}

private fun matchesHomeSettings(className: String?): Boolean {
    val n = className?.lowercase() ?: ""
    return n.contains(".settings.")
        || n.contains("settingsactivity")
        || n.contains("homesettings")
        || n.contains("launchersettings")
}

private fun matchesSecurityCenterSettings(className: String?): Boolean {
    if (com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHome.isHomeClass(className)) return true
    val n = className?.lowercase() ?: ""
    return n.contains(".settings.")
        || n.contains("setting")
        || n.contains("power")
        || n.contains("battery")
        || n.contains("autostart")
        || n.contains("appmanager")
        || n.contains("privacy")
        || n.contains("permission")
        || n.contains("networkassistant")
        || n.contains("garbage")
    // 优化加速（optimiz）有内存圆环、应用列表等自定义视觉，不注入全局背景。
}

private fun matchesMiSettings(className: String?): Boolean {
    val n = className?.lowercase() ?: ""
    return n.contains("healthy")
        || n.contains("usagestat")
        || n.contains("focusmode")
        || n.contains("devicelimit")
        || n.contains("appusage")
        || n.contains("screen")
        || n.contains("settings")
}

// 通讯录主界面（PeopleActivity）、联系人详情页（SubActivity 承载 ContactDetailAtyFragment /
// PeopleDetailAtyFragment）以及 PeopleDetailActivity 共用同一 contacts 背景通道；
// 来电、快速联系卡、权限弹窗等其它页面不在此列。
internal fun matchesContactsSettings(className: String?): Boolean {
    if (className == null) return false
    return className == "com.android.contacts.activities.PeopleActivity" ||
        className == "com.android.contacts.activities.SubActivity" ||
        className == "com.android.contacts.activities.PeopleDetailActivity"
}
