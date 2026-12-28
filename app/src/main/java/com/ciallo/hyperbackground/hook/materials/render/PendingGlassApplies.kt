package com.ciallo.hyperbackground.hook.materials.render

import java.util.WeakHashMap

/** New apply and teardown both invalidate queued work from previous generations. */
internal class PendingGlassApplies<K : Any, T : Any> {
    private val requests = WeakHashMap<K, T>()
    fun replace(key: K, token: T) { requests[key] = token }
    fun remove(key: K): T? = requests.remove(key)
    fun isCurrent(key: K, token: T): Boolean = requests[key] === token
}
