package com.ciallo.hyperbackground.hook.common

import com.ciallo.hyperbackground.hook.runtime.HookRuntime

internal fun logHookError(target: String, error: Throwable) {
    HookRuntime.log("[HyperBackground] Could not hook $target: $error")
    HookRuntime.log(error.toString(), error)
}
