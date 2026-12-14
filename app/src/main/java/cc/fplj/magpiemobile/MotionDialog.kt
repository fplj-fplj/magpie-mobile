package cc.fplj.magpiemobile

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MotionDialog(
    visible: Boolean,
    dismissEnabled: Boolean = true,
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    val latestVisible by rememberUpdatedState(visible)
    val latestDismissEnabled by rememberUpdatedState(dismissEnabled)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val dialogImeVisible = remember { mutableStateOf(false) }
    var windowVisible by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) windowVisible = true
    }
    if (!windowVisible) return

    Dialog(
        onDismissRequest = {
            if (!dialogImeVisible.value && latestVisible && latestDismissEnabled) latestDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            securePolicy = properties.securePolicy,
            usePlatformDefaultWidth = properties.usePlatformDefaultWidth,
            decorFitsSystemWindows = properties.decorFitsSystemWindows,
        ),
    ) {
        val view = LocalView.current
        val dispatcherOwner = view.findViewTreeOnBackPressedDispatcherOwner()
            ?: LocalOnBackPressedDispatcherOwner.current
        val lifecycleOwner = view.findDialogWindow()?.callback as? LifecycleOwner
            ?: view.findViewTreeLifecycleOwner()
            ?: LocalLifecycleOwner.current
        val imeVisible = WindowInsets.isImeVisible
        SideEffect { dialogImeVisible.value = imeVisible }
        SideEffect {
            view.findDialogWindow()?.setWindowAnimations(0)
        }
        val motionContent: @Composable () -> Unit = {
            PageMotionHost(
                targetState = latestVisible,
                backTarget = false,
                backEnabled = dispatcherOwner != null && !imeVisible,
                canNavigateBack = latestVisible && latestDismissEnabled && properties.dismissOnBackPress,
                initialState = false,
                fillContainer = false,
                contentAlignment = Alignment.Center,
                motion = { _, entering ->
                    if (entering) PageMotionDirection.DialogEnter else PageMotionDirection.DialogExit
                },
                onBack = { latestDismiss(); true },
                onSettled = { showing ->
                    if (!showing && !latestVisible) windowVisible = false
                },
            ) { showing ->
                if (showing) content()
            }
        }
        if (dispatcherOwner != null) {
            CompositionLocalProvider(
                LocalOnBackPressedDispatcherOwner provides dispatcherOwner,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                motionContent()
            }
        } else {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                motionContent()
            }
        }
    }
}
