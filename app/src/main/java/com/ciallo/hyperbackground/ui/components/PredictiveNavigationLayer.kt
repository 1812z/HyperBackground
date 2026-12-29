package com.ciallo.hyperbackground.ui.components

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Stable
internal class PredictiveNavigationLayerState internal constructor(internal val initiallyVisible: Boolean) {
    private enum class BackPhase { Idle, Tracking, Committing, RemovingLayer }

    private var backPhase by mutableStateOf(BackPhase.Idle)

    val isBackActive: Boolean get() = backPhase != BackPhase.Idle
    val isCommitting: Boolean get() = backPhase == BackPhase.Committing || isRemovingLayer
    internal val isRemovingLayer: Boolean get() = backPhase == BackPhase.RemovingLayer

    private var startOffset = 0f
    private var startDepth = 1f
    private var startIntensity = 1f
    val progress = Animatable(if (initiallyVisible) 0f else 1f)
    val backdropIntensity = Animatable(if (initiallyVisible) 1f else 0f)
    val backgroundDepth = Animatable(if (initiallyVisible) 1f else 0f)
    internal var isLayerComposed by mutableStateOf(false)

    private val motion = PredictiveBackMotionTracker()
    private var trackingToken: Long? = null

    internal suspend fun animateVisibility(visible: Boolean) {
        if (isBackActive) return
        val target = if (visible) 1f else 0f
        val duration = if (visible) LAYER_ENTER_DURATION else LAYER_EXIT_DURATION
        coroutineScope {
            launch {
                progress.animateTo(1f - target, tween(duration, easing = FastOutSlowInEasing))
            }
            launch {
                backdropIntensity.animateTo(
                    target,
                    tween(duration, easing = FastOutSlowInEasing),
                )
            }
            launch {
                backgroundDepth.animateTo(
                    target,
                    tween(duration, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    internal suspend fun trackBack(token: Long, progress: Float, maxTranslationPercent: Long) {
        if (isCommitting) return
        if (!isBackActive || trackingToken != token) {
            trackingToken = token
            startOffset = this.progress.value
            startDepth = backgroundDepth.value
            startIntensity = backdropIntensity.value
            motion.reset(progress)
        } else {
            motion.update(progress)
        }
        backPhase = BackPhase.Tracking
        // Continue from the current slide position if back interrupts entry or cancellation.
        val travel = progress * predictiveTranslationFraction(maxTranslationPercent)
        this.progress.snapTo(startOffset + (1f - startOffset) * travel)
        val smoothProgress = smootherStep(progress)
        backdropIntensity.snapTo(startIntensity * predictiveEffectIntensity(smoothProgress))
        backgroundDepth.snapTo(startDepth * (1f - smoothProgress))
    }

    internal suspend fun cancelBack(token: Long) {
        if (backPhase != BackPhase.Tracking || trackingToken != token) return
        try {
            coroutineScope {
                launch { progress.animateTo(0f, tween(PREDICTIVE_CANCEL_DURATION, easing = FastOutSlowInEasing)) }
                launch { backdropIntensity.animateTo(1f, tween(PREDICTIVE_CANCEL_DURATION, easing = FastOutSlowInEasing)) }
                launch { backgroundDepth.animateTo(1f, tween(PREDICTIVE_CANCEL_DURATION, easing = FastOutSlowInEasing)) }
            }
        } finally {
            // The callback scope can be cancelled during a task switch. Do not leave
            // the next ordinary back in Tracking, or reset a newer gesture's progress.
            if (trackingToken == token && backPhase == BackPhase.Tracking) {
                withContext(NonCancellable) {
                    progress.snapTo(0f)
                    motion.reset()
                    trackingToken = null
                    backPhase = BackPhase.Idle
                }
            }
        }
    }

    internal suspend fun commitBack(
        maxTranslationPercent: Long,
        additionalAnimation: suspend (durationMillis: Int, easing: Easing) -> Unit,
        onDismiss: () -> Unit,
    ) {
        if (isCommitting) return
        backPhase = BackPhase.Committing
        try {
            val fraction = predictiveTranslationFraction(maxTranslationPercent)
            val gestureProgress = progress.value / fraction
            val targetProgress = predictiveExitProgress(maxTranslationPercent)
            val duration = predictiveSettleDuration(
                progress = gestureProgress,
                maxTranslationPercent = maxTranslationPercent,
            )
            val settleEasing = predictiveSettleEasing(
                releaseVelocity = motion.releaseVelocity() * (1f - startOffset),
                currentProgress = gestureProgress,
                targetProgress = targetProgress,
                durationMillis = duration,
            )
            coroutineScope {
                launch {
                    progress.animateTo(
                        1f,
                        tween(duration, easing = settleEasing),
                    )
                }
                launch {
                    backdropIntensity.animateTo(0f, tween(duration, easing = settleEasing))
                }
                launch {
                    backgroundDepth.animateTo(0f, tween(duration, easing = settleEasing))
                }
                launch { additionalAnimation(duration, settleEasing) }
            }
            backPhase = BackPhase.RemovingLayer
            onDismiss()
        } finally {
            withContext(NonCancellable) {
                // Keep the foreground offscreen until its composition has been disposed.
                if (isRemovingLayer) snapshotFlow { !isLayerComposed }.first { it }
                progress.snapTo(if (isRemovingLayer) 1f else 0f)
                motion.reset()
                backPhase = BackPhase.Idle
            }
        }
    }
}

@Composable
internal fun rememberPredictiveNavigationLayerState(initiallyVisible: Boolean): PredictiveNavigationLayerState =
    remember { PredictiveNavigationLayerState(initiallyVisible) }

@Composable
internal fun PredictiveNavigationBackHandler(
    visible: Boolean,
    enabled: Boolean,
    state: PredictiveNavigationLayerState,
    maxTranslationPercent: Long,
    onDismiss: () -> Unit,
    additionalCommitAnimation: suspend (durationMillis: Int, easing: Easing) -> Unit = { _, _ -> },
) {
    LaunchedEffect(visible, state.isBackActive) {
        state.animateVisibility(visible)
    }

    val dispatch = remember(state) { NavigationBackDispatch() }
    SideEffect { dispatch.update(visible && enabled) }
    PredictiveBackHandler(enabled = visible && enabled) { events ->
        val token = dispatch.begin()
        var hadProgress = false
        try {
            events.collect { event ->
                if (token != null && dispatch.accepts(token)) {
                    hadProgress = true
                    state.trackBack(token, event.progress, maxTranslationPercent)
                }
            }
        } catch (cancelled: CancellationException) {
            if (token != null && hadProgress) state.cancelBack(token)
            throw cancelled
        }
        when (dispatch.complete(token, hadProgress)) {
            NavigationBackDispatch.Exit.Ignore -> Unit
            // Key back / first back after Recents may have no progress samples. Let
            // the route's normal exit own the slide instead of starting a second one.
            NavigationBackDispatch.Exit.Visibility -> onDismiss()
            NavigationBackDispatch.Exit.Predictive -> try {
                state.commitBack(maxTranslationPercent, additionalCommitAnimation, onDismiss)
            } catch (cancelled: CancellationException) {
                dispatch.interrupted(token)
                throw cancelled
            }
        }
    }

    BackHandler(enabled = state.isCommitting) {
        // Consume additional back events until the committed transition finishes.
    }
}

@Composable
internal fun PredictiveNavigationLayer(
    visible: Boolean,
    state: PredictiveNavigationLayerState,
    modifier: Modifier = Modifier,
    backgroundState: PredictiveNavigationLayerState? = null,
    content: @Composable () -> Unit,
) {
    if (state.isRemovingLayer) return
    val onScreen by remember(state) { derivedStateOf { state.progress.value < 1f } }
    if (!visible && !onScreen) return
    Box(modifier.fillMaxSize().predictiveNavigationTransform(state, backgroundState)) {
        DisposableEffect(state) {
            state.isLayerComposed = true
            onDispose { state.isLayerComposed = false }
        }
        content()
    }
}

@Composable
internal fun PredictiveNavigationBackdrop(
    state: PredictiveNavigationLayerState,
    modifier: Modifier = Modifier,
) {
    PredictiveBackBackdrop(
        intensity = state.backdropIntensity.value,
        visible = state.backdropIntensity.value > EFFECT_VISIBILITY_THRESHOLD,
        modifier = modifier,
    )
}

internal fun PredictiveNavigationLayerState.requiresBackdropCapture(visible: Boolean): Boolean =
    visible || isBackActive || backdropIntensity.value > EFFECT_VISIBILITY_THRESHOLD

internal fun Modifier.predictiveNavigationBackground(
    state: PredictiveNavigationLayerState,
): Modifier = graphicsLayer {
    val depth = state.backgroundDepth.value.coerceIn(0f, 1f)
    scaleX = 1f - depth * BACKGROUND_SCALE_REDUCTION
    scaleY = scaleX
    translationX = -size.width * depth * BACKGROUND_PARALLAX
}

private fun Modifier.predictiveNavigationTransform(
    foregroundState: PredictiveNavigationLayerState,
    backgroundState: PredictiveNavigationLayerState?,
): Modifier = graphicsLayer {
    // Cropped wallpaper can draw outside the moving page and cover the previous route.
    clip = true
    val progress = foregroundState.progress.value.coerceAtLeast(0f)
    val depth = backgroundState?.backgroundDepth?.value?.coerceIn(0f, 1f) ?: 0f
    translationX = -size.width * depth * BACKGROUND_PARALLAX +
        size.width * progress
    scaleX = 1f - depth * BACKGROUND_SCALE_REDUCTION
    scaleY = scaleX
}
