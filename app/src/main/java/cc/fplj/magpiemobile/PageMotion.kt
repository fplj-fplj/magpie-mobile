package cc.fplj.magpiemobile

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import cc.fplj.magpiemobile.theme.UiMotion
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

internal enum class PageMotionDirection {
    Forward, Backward, TabForward, TabBackward, DialogEnter, DialogExit,
}

private data class BackCommit<T>(val origin: T)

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
    var gestureGeneration by remember { mutableLongStateOf(0L) }
    var pendingCommit by remember { mutableStateOf<BackCommit<T>?>(null) }
    val distance = with(LocalDensity.current) { UiSpacing.large.roundToPx() }

    LaunchedEffect(targetState, predicting) {
        if (!predicting) {
            val pending = pendingCommit
            if (pending == null || targetState != pending.origin) {
                pendingCommit = null
                state.animateTo(targetState)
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
            try {
                state.snapTo(origin)
                progress.collect { event ->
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
        transitionSpec = { pageTransform(motion(this.initialState, this.targetState), distance).using(null) },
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

private fun pageTransform(direction: PageMotionDirection, distance: Int): ContentTransform {
    val duration = when (direction) {
        PageMotionDirection.TabForward, PageMotionDirection.TabBackward -> UiMotion.fast
        else -> UiMotion.normal
    }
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
            (fadeIn + slideInHorizontally(slideSpec) { sign * distance })
                .togetherWith(fadeOut + slideOutHorizontally(slideSpec) { -sign * distance })
        }
    }
}
