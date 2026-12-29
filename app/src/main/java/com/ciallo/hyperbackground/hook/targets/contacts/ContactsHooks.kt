package com.ciallo.hyperbackground.hook.targets.contacts

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import java.lang.reflect.Method
import java.lang.reflect.Modifier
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
        BusinessHallTabs.install(classLoader)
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

    private fun hookDialpadLayout(classLoader: ClassLoader) {
        val name = "com.android.contacts.dialer.view.DialpadLayout"
        try {
            val type = Class.forName(name, false, classLoader)
            // Never let a missing OEM override turn this into a framework View hook.
            type.getDeclaredMethod("onFinishInflate")
            hookMethod(type, "onFinishInflate", after = {
                val host = thisObject as? ViewGroup ?: return@hookMethod
                DialpadBackgroundController.onInflated(host)
            })
            val flag = Boolean::class.javaPrimitiveType!!
            type.getDeclaredMethod("setBackgroundAnimating", flag)
            hookMethod(type, "setBackgroundAnimating", flag, after = {
                val host = thisObject as? ViewGroup ?: return@hookMethod
                DialpadBackgroundController.setAnimating(host, args[0] == true)
            })
        } catch (error: Throwable) {
            logHookError(name, error)
        }
    }

    private fun headerDraw(type: Class<*>): Method? = type.declaredMethods.singleOrNull { method ->
        !Modifier.isStatic(method.modifiers) &&
            method.returnType == Void.TYPE &&
            method.parameterTypes.map { it.name } == listOf(
                "androidx.recyclerview.widget.RecyclerView", Canvas::class.java.name,
                View::class.java.name, Rect::class.java.name)
    }

    private fun hookContactsPinnedHeaders(classLoader: ClassLoader) {
        VerifiedMethodCache.resolveOwner("contacts-pinned-draw-v1", classLoader,
            { HookRuntime.targetPackage == BackgroundContract.PACKAGE_CONTACTS },
            { headerDraw(it) != null }, {
                System.loadLibrary("dexkit")
                DexKitBridge.create(classLoader, false).use { bridge ->
                    bridge.findMethod(FindMethod.create().searchPackages(BackgroundContract.PACKAGE_CONTACTS)
                        .matcher {
                            returnType("void")
                            paramTypes("androidx.recyclerview.widget.RecyclerView",
                                "android.graphics.Canvas", "android.view.View", "android.graphics.Rect")
                        })
                        .filter { data ->
                            val canvasCalls = data.invokes.filter { it.className == "android.graphics.Canvas" }.map { it.name }.toSet()
                            canvasCalls.containsAll(listOf("save", "clipRect", "translate", "restore")) &&
                                data.invokes.any { it.className == "android.view.View" && it.name == "draw" }
                        }
                        .mapNotNull { data -> runCatching { data.getMethodInstance(classLoader).declaringClass }.getOrNull() }
                        .distinct().singleOrNull()
                }
            }) { owner ->
                val draw = headerDraw(owner) ?: return@resolveOwner
                hookMethod(draw, before = {
                    (args[2] as? View)?.let(::adaptContactsPinnedHeader)
                })
            }
    }
}
