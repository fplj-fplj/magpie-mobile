package cc.fplj.magpiemobile

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.theme.UiMotion
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt

internal enum class PageMotionDirection {
    Forward, Backward, TabForward, TabBackward, DialogEnter, DialogExit,
}

private data class BackCommit<T>(val origin: T)

internal fun predictiveBackTravel(fullSize: Int, edgeSign: Int): Int =
    (fullSize * UiMotion.predictiveBackTravelFraction * edgeSign).roundToInt()

internal fun predictiveBackDialogTravel(contentHeight: Int, screenHeight: Int): Int =
    predictiveBackTravel(maxOf(contentHeight, screenHeight), 1)

@Composable
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
internal fun <T> PageMotionHost(
    targetState: T,
    backTarget: T? = null,
    backEnabled: Boolean = true,
    canNavigateBack: Boolean = true,
    initialState: T = targetState,
    modifier: Modifier = Modifier,
    fillContainer: Boolean = true,
    contentAlignment: Alignment = Alignment.TopCenter,
    motion: (T, T) -> PageMotionDirection,
    onBack: () -> Boolean,
    onSettled: (T) -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    val state = remember { SeekableTransitionState(initialState) }
    val transition = rememberTransition(state, label = "page-motion")
    val currentTarget by rememberUpdatedState(targetState)
    val currentBackTarget by rememberUpdatedState(backTarget)
    val currentBackEnabled by rememberUpdatedState(backEnabled)
    val currentCanNavigateBack by rememberUpdatedState(canNavigateBack)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnSettled by rememberUpdatedState(onSettled)
    var predicting by remember { mutableStateOf(false) }
    var predictiveBackMotion by remember { mutableStateOf(false) }
    var predictiveBackEdgeSign by remember { mutableIntStateOf(1) }
    var gestureGeneration by remember { mutableLongStateOf(0L) }
    var pendingCommit by remember { mutableStateOf<BackCommit<T>?>(null) }
    val distance = with(LocalDensity.current) { UiSpacing.large.roundToPx() }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val dialogTravel = with(LocalDensity.current) {
        screenHeightDp.dp.roundToPx()
    }

    LaunchedEffect(targetState, predicting) {
        if (!predicting) {
            val pending = pendingCommit
            if (pending == null || targetState != pending.origin) {
                pendingCommit = null
                if (predictiveBackMotion) {
                    state.animateTo(
                        targetState,
                        tween(UiMotion.predictiveBackSettle, easing = UiMotion.predictiveBackSettleEasing),
                    )
                    predictiveBackMotion = false
                    predictiveBackEdgeSign = 1
                } else {
                    state.animateTo(targetState)
                }
                currentOnSettled(targetState)
            }
        }
    }

    PredictiveBackHandler(enabled = backEnabled && backTarget != null && backTarget != targetState) { progress ->
        val origin = currentTarget
        val destination = currentBackTarget
        val generation = ++gestureGeneration
        if (destination == null || !currentBackEnabled || !currentCanNavigateBack || pendingCommit != null) {
            progress.collect {}
        } else {
            var valid = true
            predicting = true
            predictiveBackMotion = true
            try {
                state.snapTo(origin)
                progress.collect { event ->
                    predictiveBackEdgeSign = when (event.swipeEdge) {
                        BackEventCompat.EDGE_LEFT -> 1
                        BackEventCompat.EDGE_RIGHT -> -1
                        else -> 1
                    }
                    valid = valid && currentBackEnabled && currentCanNavigateBack && currentTarget == origin &&
                        currentBackTarget == destination
                    if (valid) state.seekTo(event.progress.coerceIn(0f, 1f), destination)
                }
                if (valid && currentBackEnabled && currentCanNavigateBack && currentTarget == origin &&
                    currentBackTarget == destination
                ) {
                    pendingCommit = BackCommit(origin)
                    if (!currentOnBack()) pendingCommit = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (gestureGeneration == generation) predicting = false
            }
        }
    }

    transition.AnimatedContent(
        modifier = modifier.clipToBounds(),
        transitionSpec = {
            val direction = motion(this.initialState, this.targetState)
            if (predictiveBackMotion) {
                predictiveBackTransform(direction, predictiveBackEdgeSign, dialogTravel)
            } else {
                pageTransform(direction, distance).using(null)
            }
        },
        contentAlignment = contentAlignment,
    ) { destination ->
        val interactive = destination == targetState && !predicting && pendingCommit == null
        Box(
            modifier = (if (fillContainer) Modifier.fillMaxSize() else Modifier).then(
                if (interactive) Modifier else Modifier
                    .clearAndSetSemantics {}
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { change ->
                                    change.consume()
                                }
                            }
                        }
                    },
            ),
            contentAlignment = contentAlignment,
        ) {
            content(destination)
        }
    }
}

private fun predictiveBackTransform(
    direction: PageMotionDirection,
    edgeSign: Int,
    dialogTravel: Int,
): ContentTransform {
    val duration = UiMotion.predictiveBack
    val fadeSpec = tween<Float>(duration, easing = LinearEasing)
    val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(duration, easing = LinearEasing)
    val underlayScale = UiMotion.predictiveBackUnderlayScale
    val transform = when (direction) {
        PageMotionDirection.Backward, PageMotionDirection.TabBackward -> ContentTransform(
            targetContentEnter = scaleIn(
                animationSpec = fadeSpec,
                initialScale = underlayScale,
            ) + fadeIn(animationSpec = fadeSpec, initialAlpha = underlayScale),
            initialContentExit = slideOutHorizontally(slideSpec) {
                predictiveBackTravel(it, edgeSign)
            } + fadeOut(animationSpec = fadeSpec, targetAlpha = 0.98f),
            targetContentZIndex = -1f,
            sizeTransform = null,
        )
        PageMotionDirection.Forward, PageMotionDirection.TabForward -> ContentTransform(
            targetContentEnter = slideInHorizontally(slideSpec) {
                predictiveBackTravel(it, edgeSign)
            } + fadeIn(animationSpec = fadeSpec, initialAlpha = 0.98f),
            initialContentExit = scaleOut(
                animationSpec = fadeSpec,
                targetScale = underlayScale,
            ) + fadeOut(animationSpec = fadeSpec, targetAlpha = underlayScale),
            targetContentZIndex = 1f,
            sizeTransform = null,
        )
        PageMotionDirection.DialogExit -> ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = slideOutVertically(slideSpec) {
                predictiveBackDialogTravel(it, dialogTravel)
            } + fadeOut(animationSpec = fadeSpec, targetAlpha = 0.98f),
            sizeTransform = null,
        )
        PageMotionDirection.DialogEnter -> ContentTransform(
            targetContentEnter = slideInVertically(slideSpec) {
                predictiveBackDialogTravel(it, dialogTravel)
            } + fadeIn(animationSpec = fadeSpec, initialAlpha = 0.98f),
            initialContentExit = ExitTransition.None,
            sizeTransform = null,
        )
    }
    return transform
}

private fun pageTransform(direction: PageMotionDirection, distance: Int): ContentTransform {
    val tab = direction == PageMotionDirection.TabForward || direction == PageMotionDirection.TabBackward
    val duration = if (tab) UiMotion.fast else UiMotion.normal
    val fadeIn = fadeIn(tween(duration, easing = UiMotion.easing))
    val fadeOut = fadeOut(tween(duration, easing = UiMotion.easing))
    val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(duration, easing = UiMotion.easing)
    return when (direction) {
        PageMotionDirection.DialogEnter ->
            (fadeIn + slideInVertically(slideSpec) { distance })
                .togetherWith(fadeOut)
        PageMotionDirection.DialogExit ->
            fadeIn.togetherWith(fadeOut + slideOutVertically(slideSpec) { distance })
        else -> {
            val sign = when (direction) {
                PageMotionDirection.Backward, PageMotionDirection.TabBackward -> -1
                else -> 1
            }
            val travel = sign * if (tab) distance / 2 else distance
            (fadeIn + slideInHorizontally(slideSpec) { travel })
                .togetherWith(fadeOut + slideOutHorizontally(slideSpec) { -travel / 2 })
        }
    }
}
