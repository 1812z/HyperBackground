package com.ciallo.hyperbackground.ui.navigation

internal data class RouteEntry(val id: Long, val route: String, val restored: Boolean = false)

internal class RouteStack private constructor(val entries: List<RouteEntry>, private val sequence: Long) {
    constructor() : this(emptyList(), 0)

    // Outgoing pages are still composed and may dispatch input while the foreground slides.
    fun push(owner: Long?, route: String): RouteStack {
        val top = entries.lastOrNull()
        if (owner != top?.id || route == top?.route) return this
        val id = sequence + 1
        return RouteStack(entries + RouteEntry(id, route), id)
    }

    fun pop(owner: Long): RouteStack =
        if (entries.lastOrNull()?.id == owner) RouteStack(entries.dropLast(1), sequence) else this

    companion object {
        fun restore(routes: List<String>): RouteStack = RouteStack(
            routes.mapIndexed { index, route -> RouteEntry(index + 1L, route, restored = true) },
            routes.size.toLong(),
        )
    }
}
