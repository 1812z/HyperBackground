package com.ciallo.hyperbackground.hook.lifecycle

import android.graphics.drawable.Drawable
import android.view.View
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod

internal object ViewBackgroundChanges {
    // Ignore the transparent placeholder installed by our own after-hook.
    fun install(onBackgroundChanged: (View) -> Unit) {
        try {
            val callback: HookRuntime.LegacyHookParam.() -> Unit = cb@{
                val view = thisObject as? View ?: return@cb
                val newBg = args[0]
                if (newBg is android.graphics.drawable.ColorDrawable &&
                    newBg.color == android.graphics.Color.TRANSPARENT
                ) return@cb
                onBackgroundChanged(view)
            }
            hookMethod(View::class.java, "setBackground", Drawable::class.java, after = callback)
            hookMethod(
                View::class.java,
                "setBackgroundDrawable",
                Drawable::class.java,
                after = callback
            )
        } catch (_: Throwable) {
        }
    }
}
