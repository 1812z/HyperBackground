package com.ciallo.hyperbackground.hook.targets.contacts

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.background.rotation.PageRandomRefreshHook
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadBackgroundController
import com.ciallo.hyperbackground.hook.common.logHookError
import com.ciallo.hyperbackground.hook.lifecycle.ViewBackgroundChanges
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

internal object ContactsHooks {
    fun install(classLoader: ClassLoader) {
        hookContactsActivity(classLoader)
        hookDialpadLayout(classLoader)
        ViewBackgroundChanges.install(::onViewBackgroundChanged)
        hookContactsPinnedHeaders(classLoader)
    }

    private fun hookContactsActivity(classLoader: ClassLoader) {
        // 通讯录主界面（PeopleActivity）与联系人详情页（SubActivity / PeopleDetailActivity）共用 contacts 背景通道。
        val classNames = arrayOf(
            "com.android.contacts.activities.PeopleActivity",
            "com.android.contacts.activities.SubActivity",
            "com.android.contacts.activities.PeopleDetailActivity",
        )
        classNames.forEach { className ->
            try {
                hookMethod(className, classLoader, "onCreate", Bundle::class.java) {
                    val activity = thisObject as? Activity ?: return@hookMethod
                    applyContacts(activity)
                }
                hookMethod(className, classLoader, "onResume") {
                    val activity = thisObject as? Activity ?: return@hookMethod
                    applyContacts(activity)
                    PageRandomRefreshHook.requestContacts(activity)
                }
                hookMethod(className, classLoader, "onContentChanged") {
                    val activity = thisObject as? Activity ?: return@hookMethod
                    applyContacts(activity)
                }
                hookMethod(className, classLoader, "onStop") {
                    val activity = thisObject as? Activity ?: return@hookMethod
                    stopContacts(activity)
                }
                hookMethod(className, classLoader, "onDestroy") {
                    val activity = thisObject as? Activity ?: return@hookMethod
                    destroyContacts(activity)
                }
                HookRuntime.log("[HyperBackground] Installed contacts $className background hooks")
            } catch (error: Throwable) {
                logHookError(className, error)
            }
        }
    }

    // 拨号盘键盘容器 DialpadLayout 在 onFinishInflate 时（其子 view 已 findViewById 完毕、绘制第一帧之前）
    // 同步处理拨号盘背景（默认设 alpha / 自定义叠加独立背景图），根除“先露原生底色再变透”的先灰后透闪烁。
    private fun hookDialpadLayout(classLoader: ClassLoader) {
        val className = "com.android.contacts.dialer.view.DialpadLayout"
        try {
            hookMethod(className, classLoader, "onFinishInflate") {
                val view = thisObject as? View ?: return@hookMethod
                if (view.javaClass.name != className) return@hookMethod
                DialpadBackgroundController.apply(view)
            }
            HookRuntime.log("[HyperBackground] Installed DialpadLayout background hook")
        } catch (error: Throwable) {
            logHookError("DialpadLayout", error)
        }
        try {
            hookMethod(className, classLoader, "onAttachedToWindow") {
                val view = thisObject as? View ?: return@hookMethod
                // The resolved method may belong to View; guard before touching another view.
                if (view.javaClass.name == className) DialpadBackgroundController.apply(view)
            }
        } catch (error: Throwable) {
            logHookError("DialpadLayout attach", error)
        }
    }

    private fun hookContactsPinnedHeaders(classLoader: ClassLoader) {
        try {
            val renderer = Class.forName(
                "com.android.contacts.widget.recyclerView.stickyheaders.rendering.HeaderRenderer",
                false, classLoader,
            )
            // 厂商方法名可能被混淆；只匹配绘制标题的参数签名。
            val draw = renderer.declaredMethods.single { method ->
                method.returnType == Void.TYPE && method.parameterTypes.size == 4 &&
                    method.parameterTypes[0].name == "androidx.recyclerview.widget.RecyclerView" &&
                    Canvas::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                    View::class.java.isAssignableFrom(method.parameterTypes[2]) &&
                    method.parameterTypes[3] == Rect::class.java
            }
            hookMethod(draw, before = {
                (args[2] as? View)?.let { adaptContactsPinnedHeader(it) }
            })
        } catch (error: Throwable) {
            logHookError("contacts pinned headers", error)
        }
    }
}
