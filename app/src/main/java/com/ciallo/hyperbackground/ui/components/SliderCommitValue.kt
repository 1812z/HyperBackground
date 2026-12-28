package com.ciallo.hyperbackground.ui.components

/** Captures the last input event rather than waiting for Compose to recompose the row. */
internal class SliderCommitValue(initial: Float) {
    private var current = initial

    fun change(value: Float, onChange: (Float) -> Unit) {
        current = value
        onChange(value)
    }

    fun finish(onCommit: (Float) -> Unit) = onCommit(current)
}
