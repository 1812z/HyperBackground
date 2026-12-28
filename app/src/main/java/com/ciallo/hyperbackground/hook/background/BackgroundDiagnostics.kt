package com.ciallo.hyperbackground.hook.background



internal fun log(stage: String, error: Throwable) {
    com.ciallo.hyperbackground.hook.runtime.bridge.log("[HyperBackground] " + stage + " failed: " + error)
    com.ciallo.hyperbackground.hook.runtime.bridge.log(error)
}
