package com.ciallo.hyperbackground.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics

/** Settings rows follow the same top-aligned reveal used by HyperIsland's conditional preferences. */
@Composable
internal fun PreferenceVisibility(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    // Outgoing controls remain drawn during collapse but cannot receive new touch/accessibility actions.
    val exitGuard = if (visible) Modifier else Modifier
        .clearAndSetSemantics {}
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    AnimatedVisibility(
        visible = visible,
        modifier = exitGuard,
        enter = expandVertically(
            animationSpec = tween(LAYER_ENTER_DURATION, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top,
        ) + slideInVertically(
            animationSpec = tween(LAYER_ENTER_DURATION, easing = FastOutSlowInEasing),
            initialOffsetY = { -it / 4 },
        ) + fadeIn(tween(LAYER_ENTER_DURATION / 2)),
        exit = shrinkVertically(
            animationSpec = tween(LAYER_EXIT_DURATION, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top,
        ) + slideOutVertically(
            animationSpec = tween(LAYER_EXIT_DURATION, easing = FastOutSlowInEasing),
            targetOffsetY = { -it / 4 },
        ) + fadeOut(tween(LAYER_EXIT_DURATION / 2)),
    ) {
        Column { content() }
    }
}
