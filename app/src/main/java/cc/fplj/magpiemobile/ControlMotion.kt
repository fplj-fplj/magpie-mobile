package cc.fplj.magpiemobile

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cc.fplj.magpiemobile.theme.UiMotion
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter

/** Use Android's own feedback policy, including the user's touch feedback preference. */
internal fun View.selectionTick() {
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

/** Only transform the artwork. Material still owns hit testing, ripples, keyboard and cancellation. */
@Composable
internal fun PressFeedback(source: InteractionSource, content: @Composable () -> Unit) {
    val scale = remember(source) { Animatable(1f) }
    LaunchedEffect(source) {
        source.interactions.filter { it is PressInteraction }.collectLatest { interaction ->
            when (interaction) {
                is PressInteraction.Press -> scale.animateTo(0.87f, tween(UiMotion.press, easing = UiMotion.easing))
                is PressInteraction.Release -> {
                    // A quick tap inside a scrolling list can emit Press and Release on the same frame.
                    if (scale.value > 0.95f) scale.animateTo(0.94f, tween(UiMotion.tap))
                    scale.animateTo(1f, tween(UiMotion.release, easing = UiMotion.easing))
                }
                is PressInteraction.Cancel -> scale.animateTo(1f, tween(UiMotion.press))
                else -> Unit
            }
        }
    }
    Box(Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }) { content() }
}

@Composable
internal fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick, modifier = modifier, enabled = enabled,
        colors = colors, interactionSource = interactions,
    ) { PressFeedback(interactions, content) }
}

@Composable
internal fun CopyResultIcon(copied: Boolean, description: String) {
    // Expose one current description even while the departing glyph is still visible.
    AnimatedContent(
        targetState = copied,
        modifier = Modifier.semantics { contentDescription = description },
        transitionSpec = {
            (scaleIn(tween(UiMotion.release, easing = UiMotion.easing), initialScale = 0.72f) +
                fadeIn(tween(UiMotion.press))) togetherWith
                (scaleOut(tween(UiMotion.press), targetScale = 0.8f) + fadeOut(tween(UiMotion.press)))
        },
        label = "copy-result",
    ) { done ->
        AppIcon(if (done) AppSymbol.CHECK else AppSymbol.COPY)
    }
}

@Composable
internal fun DisclosureIcon(expanded: Boolean, sideways: Boolean = false) {
    val angle = animateFloatAsState(
        targetValue = if (sideways) {
            if (expanded) 90f else 0f
        } else if (expanded) 180f else 0f,
        animationSpec = tween(UiMotion.release, easing = UiMotion.easing),
        label = "disclosure",
    )
    AppIcon(
        if (sideways) AppSymbol.NEXT else AppSymbol.DOWN,
        Modifier.graphicsLayer { rotationZ = angle.value },
    )
}
