package com.ciallo.hyperbackground.hook.targets.settings.home

internal class HomeTilePlan private constructor(val spans: IntArray, val columns: IntArray) {
    companion object {
        fun build(groups: List<Int?>): HomeTilePlan {
            val spans = IntArray(groups.size) { 2 }
            val columns = IntArray(groups.size)
            var i = 0
            while (i + 1 < groups.size) {
                if (groups[i] != null && groups[i] == groups[i + 1]) {
                    spans[i] = 1; spans[i + 1] = 1; columns[i + 1] = 1
                    i += 2
                } else i++
            }
            return HomeTilePlan(spans, columns)
        }
    }
}
