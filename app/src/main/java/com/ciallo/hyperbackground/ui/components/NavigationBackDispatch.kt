package com.ciallo.hyperbackground.ui.components

/** One exit owner per visible route. A late callback must never pop the next route. */
internal class NavigationBackDispatch {
    enum class Exit { Ignore, Visibility, Predictive }

    private var epoch = 0L
    private var eligible = false
    private var committed = false

    fun update(eligible: Boolean) {
        if (this.eligible == eligible) return
        this.eligible = eligible
        epoch++
        committed = false
    }

    fun begin(): Long? = if (eligible && !committed) ++epoch else null
    fun accepts(token: Long?): Boolean = token != null && token == epoch && eligible && !committed

    fun complete(token: Long?, hadProgress: Boolean): Exit {
        if (!accepts(token)) return Exit.Ignore
        committed = true
        return if (hadProgress) Exit.Predictive else Exit.Visibility
    }

    fun interrupted(token: Long?) {
        if (token == epoch) committed = false
    }
}
