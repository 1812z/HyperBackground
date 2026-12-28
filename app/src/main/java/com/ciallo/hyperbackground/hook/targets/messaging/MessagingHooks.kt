package com.ciallo.hyperbackground.hook.targets.messaging

import android.app.Activity
import android.os.Bundle
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.lifecycle.ViewBackgroundChanges
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

internal object MessagingHooks {
    fun install(classLoader: ClassLoader) {
        hookMmsHomeActivities(classLoader)
        hookMmsChatActivities(classLoader)
        ViewBackgroundChanges.install(::onMmsViewBackgroundChanged)
    }

    // 短信主页通道：会话列表、验证码/推广分类列表（FlatMessageListActivity）、短信内部全部设置页。
    private val MMS_HOME_ACTIVITIES = arrayOf(
        "com.android.mms.ui.MmsTabActivity",
        "com.android.mms.ui.FlatMessageListActivity",
        // 短信内部设置页（背景跟随短信主页）
        "com.android.mms.ui.MessagingPreferenceActivity",
        "com.android.mms.ui.MessagingAdvancedPreferenceActivity",
        "com.android.mms.ui.SmartMessagePreferencesActivity",
        "com.android.mms.ui.AdSettingsPreferenceActivity",
        "com.android.mms.ui.AiSummaryPreferenceActivity",
        "com.android.mms.ui.PrivacyPolicyPreferenceActivity",
        "com.android.mms.ui.PrivatePreferenceActivity",
        "com.android.mms.ui.MxPreferenceActivity",
        "com.android.mms.ui.MultiSimPreferenceAcitvity",
        "com.android.mms.ui.SelectCardPreferenceActivity",
        "com.android.mms.ui.SelectCardListPreferenceActivity",
        "com.android.mms.ui.AuthorityManagementActivity",
        "com.android.mms.ui.RcsAuthorityManagementActivity",
        "com.xiaomi.rcs.ui.RcsSettingPreferenceActivity",
        "com.xiaomi.rcs.ui.RcsPrivacyPolicyPreferenceActivity",
        "com.xiaomi.rcs.ui.ChatbotPermissionSettingsActivity",
    )

    // 短信聊天通道：会话详情页（单/多收件人、RCS 机器人、拦截会话）与新建短信页。
    private val MMS_CHAT_ACTIVITIES = arrayOf(
        "com.android.mms.ui.activity.phone.activity.SingleRecipientConversationActivity",
        "com.android.mms.ui.activity.phone.activity.MultipleRecipientsConversationActivityPhone",
        "com.android.mms.ui.activity.phone.activity.RcsChatbotConversationActivityPhone",
        "com.android.mms.ui.activity.phone.activity.NewMessageActivity",
        "com.android.mms.ui.BlockedConversationActivity",
    )

    private fun hookMmsHomeActivities(classLoader: ClassLoader) {
        hookMmsActivityGroup(
            classLoader, MMS_HOME_ACTIVITIES, "home",
            apply = { applyMmsHome(it) },
            request = { PageRandomRefreshHook.requestMmsHome(it) },
            stop = { stopMmsHome(it) },
            destroy = { destroyMmsHome(it) },
        )
    }

    private fun hookMmsChatActivities(classLoader: ClassLoader) {
        hookMmsActivityGroup(
            classLoader, MMS_CHAT_ACTIVITIES, "chat",
            apply = { applyMmsChat(it) },
            request = { PageRandomRefreshHook.requestMmsChat(it) },
            stop = { stopMmsChat(it) },
            destroy = { destroyMmsChat(it) },
        )
    }

    private fun hookMmsActivityGroup(
        classLoader: ClassLoader,
        classNames: Array<String>,
        tag: String,
        apply: (Activity) -> Unit,
        request: (Activity) -> Unit,
        stop: (Activity) -> Unit,
        destroy: (Activity) -> Unit,
    ) {
        classNames.forEach { className ->
            // 大量短信 Activity 不重写生命周期方法，findMethod 会沿继承链解析到共同祖先的同一个 Method，
            // hook 会以拦截器链形式全部挂载。必须用「实例类名 == 当前绑定类名」守卫，
            // 否则主页组/聊天组回调会对同一个 Activity 实例交叉触发，两个通道互相拆图层导致背景串台。
            fun targetOrNull(param: HookRuntime.LegacyHookParam): Activity? {
                val activity = param.thisObject as? Activity ?: return null
                return if (activity.javaClass.name == className) activity else null
            }
            try {
                hookMethod(className, classLoader, "onCreate", Bundle::class.java) {
                    targetOrNull(this)?.let(apply)
                }
                hookMethod(className, classLoader, "onResume") {
                    targetOrNull(this)?.let { activity ->
                        apply(activity)
                        request(activity)
                    }
                }
                hookMethod(className, classLoader, "onContentChanged") {
                    targetOrNull(this)?.let(apply)
                }
                hookMethod(className, classLoader, "onStop") {
                    targetOrNull(this)?.let(stop)
                }
                hookMethod(className, classLoader, "onDestroy") {
                    targetOrNull(this)?.let(destroy)
                }
                HookRuntime.log("[HyperBackground] Installed mms-$tag $className background hooks")
            } catch (error: Throwable) {
                logHookError("mms-$tag $className", error)
            }
        }
    }
}
