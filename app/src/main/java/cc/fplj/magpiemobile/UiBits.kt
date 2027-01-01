package cc.fplj.magpiemobile

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import cc.fplj.magpiemobile.theme.UiSpacing
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * 原生适配技能的 Card / Empty State / 导航图标：暖色面板、统一间距。
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ContentCard(modifier) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Composable
internal fun ContentCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(UiSpacing.medium), verticalArrangement = Arrangement.spacedBy(UiSpacing.inset)) {
            content()
        }
    }
}

@Composable
internal fun PageHeading(title: String, description: String, eyebrow: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = UiSpacing.small),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
    ) {
        eyebrow?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Text(
            title,
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth).semantics { heading() },
        )
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth),
        )
    }
}

@Composable
internal fun EmptyState(title: String, description: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = UiSpacing.large, horizontal = UiSpacing.small),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.medium),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth),
        )
    }
}

/** The caller owns the in-memory query. Clear and IME search work the same across lists. */
@Composable
internal fun ListSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = hint },
        singleLine = true,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { AppIcon(AppSymbol.SEARCH) },
        trailingIcon = if (value.isEmpty()) null else ({
            AppIconButton(onClick = { onValueChange("") }) {
                AppIcon(AppSymbol.CLOSE, description = "清除搜索")
            }
        }),
        shape = MaterialTheme.shapes.extraLarge,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            unfocusedBorderColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
internal fun Modifier.paperAtmosphere(): Modifier {
    val accent = MaterialTheme.colorScheme.primary
    val sage = MaterialTheme.colorScheme.tertiary
    return drawBehind {
        drawRect(
            Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.09f), accent.copy(alpha = 0f)),
                center = Offset(size.width * 0.1f, 0f),
                radius = maxOf(size.width, size.height) * 0.65f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(sage.copy(alpha = 0.06f), sage.copy(alpha = 0f)),
                center = Offset(size.width, size.height * 0.8f),
                radius = maxOf(size.width, size.height) * 0.6f,
            ),
        )
    }
}

/** Full-screen dialogs draw edge to edge; keep system bar icons readable in either theme. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenDialog(
    visible: Boolean = true,
    dismissEnabled: Boolean = true,
    onDismissRequest: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val sourceView = LocalView.current
    val parentComposition = rememberCompositionContext()
    val latestVisible = rememberUpdatedState(visible)
    val latestDismissEnabled = rememberUpdatedState(dismissEnabled)
    val latestDismiss = rememberUpdatedState(onDismissRequest)
    val latestContent = rememberUpdatedState(content)
    val dialogImeVisible = remember(context, sourceView) { mutableStateOf(false) }
    val viewModelStoreOwner = sourceView.findViewTreeViewModelStoreOwner()
    val savedStateRegistryOwner = sourceView.findViewTreeSavedStateRegistryOwner()
    var windowVisible by remember(context, sourceView) { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) windowVisible = true
    }
    if (!windowVisible) return

    val dialog = remember(
        context,
        sourceView,
        parentComposition,
        viewModelStoreOwner,
        savedStateRegistryOwner,
    ) {
        MagpieFullScreenDialog(
            context = context,
            onDismissRequest = {
                if (!dialogImeVisible.value && latestVisible.value && latestDismissEnabled.value) latestDismiss.value()
            },
        ).also { dialog ->
            val composeHost = FullScreenDialogComposeView(
                context = dialog.context,
                window = checkNotNull(dialog.window),
            ).apply {
                id = View.generateViewId()
                setViewTreeLifecycleOwner(dialog)
                setViewTreeViewModelStoreOwner(viewModelStoreOwner)
                setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
                setParentCompositionContext(parentComposition)
                setDialogContent {
                    CompositionLocalProvider(
                        LocalOnBackPressedDispatcherOwner provides dialog,
                        LocalLifecycleOwner provides dialog,
                    ) {
                        FullScreenDialogSystemBars()
                        val imeVisible = WindowInsets.isImeVisible
                        SideEffect { dialogImeVisible.value = imeVisible }
                        PageMotionHost(
                            targetState = latestVisible.value,
                            backTarget = false,
                            backEnabled = !imeVisible,
                            canNavigateBack = latestDismissEnabled.value,
                            initialState = false,
                            modifier = Modifier.fillMaxSize(),
                            motion = { _, entering ->
                                if (entering) PageMotionDirection.DialogEnter else PageMotionDirection.DialogExit
                            },
                            onBack = { latestDismiss.value() },
                            onSettled = { showing ->
                                if (!showing && !latestVisible.value) windowVisible = false
                            },
                        ) { showing ->
                            if (showing) Box(
                                Modifier.fillMaxSize().semantics { this.dialog() },
                            ) {
                                latestContent.value()
                            }
                        }
                    }
                }
            }
            dialog.composeHost = composeHost
            dialog.setContentView(composeHost)
            dialog.setCanceledOnTouchOutside(false)
            dialog.window?.let { window ->
                window.setBackgroundDrawable(
                    ColorDrawable(android.graphics.Color.TRANSPARENT),
                )
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0f)
                window.setGravity(Gravity.TOP or Gravity.START)
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                window.addFlags(
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                )
                WindowCompat.setDecorFitsSystemWindows(window, false)
            }
        }
    }

    DisposableEffect(dialog) {
        if (!dialog.isShowing) dialog.show()
        onDispose {
            dialog.dismiss()
            dialog.disposeComposition()
        }
    }
}

private class MagpieFullScreenDialog(
    context: Context,
    private val onDismissRequest: () -> Unit,
) : ComponentDialog(context, R.style.MagpieFullScreenDialog) {
    lateinit var composeHost: FullScreenDialogComposeView

    override fun cancel() {
        onDismissRequest()
    }

    fun disposeComposition() {
        if (::composeHost.isInitialized) composeHost.disposeComposition()
    }
}

private class FullScreenDialogComposeView(
    context: Context,
    override val window: Window,
) : AbstractComposeView(context), DialogWindowProvider {
    private var dialogContent: @Composable () -> Unit = {}

    fun setDialogContent(content: @Composable () -> Unit) {
        dialogContent = content
    }

    @Composable
    override fun Content() {
        dialogContent()
    }
}

/** Keep a non-floating full-screen dialog aligned to the physical display instead of the app content frame. */
@Composable
internal fun FullScreenDialogSystemBars() {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
        val window = view.findDialogWindow() ?: return@SideEffect
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0f)
        window.decorView.fitsSystemWindows = false
        window.decorView.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.attributes = window.attributes.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.TOP or Gravity.START
            flags = flags or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

internal fun View.findDialogWindow(): Window? {
    var current: View? = this
    while (current != null) {
        if (current is DialogWindowProvider) return current.window
        current = current.parent as? View
    }
    return null
}

/** 单色线框图标以 Icon 的主题 tint 着色，无额外图标依赖。 */
internal enum class AppSymbol(val path: String) {
    BOOK("M12,6 Q8,3 3,4.5 Q2,4.8 2,6 V17 Q2,18 3,17.8 Q8,16.5 12,19.5 Q16,16.5 21,17.8 Q22,18 22,17 V6 Q22,4.8 21,4.5 Q16,3 12,6 V19.5"),
    OUTLINE("M4,6 H5 M9,6 H20 M4,12 H5 M9,12 H20 M4,18 H5 M9,18 H17"),
    TOP("M5,4 H19 M12,20 V8 M6,14 L12,8 L18,14"),
    ADD("M12,5 L12,19 M5,12 L19,12"),
    EXTERNAL("M13,4 L20,4 L20,11 M20,4 L10,14 M9,5 L4,5 L4,20 L19,20 L19,15"),
    GATEWAY("M6,3 H18 Q21,3 21,6 V7 Q21,10 18,10 H6 Q3,10 3,7 V6 Q3,3 6,3 Z M6,14 H18 Q21,14 21,17 V18 Q21,21 18,21 H6 Q3,21 3,18 V17 Q3,14 6,14 Z M7,6.5 H7.3 M7,17.5 H7.3 M14,6.5 H17 M14,17.5 H17 M12,10 V14"),
    PROVIDERS("M15,5.5 A3,3 0,1 1,9,5.5 A3,3 0,1 1,15,5.5 Z M8,18 A3,3 0,1 1,2,18 A3,3 0,1 1,8,18 Z M22,18 A3,3 0,1 1,16,18 A3,3 0,1 1,22,18 Z M10.5,8.1 L6.5,15.4 M13.5,8.1 L17.5,15.4 M8,18 H16"),
    CHAT("M8,3.5 H16 Q21.5,3.5 21.5,9 V12 Q21.5,17.5 16,17.5 H11 L5,21 V16.6 Q2.5,15.3 2.5,12 V9 Q2.5,3.5 8,3.5 Z M7.5,8.8 H16.5 M7.5,12.4 H13"),
    MORE("M5,3.5 H8.5 Q10,3.5 10,5 V8.5 Q10,10 8.5,10 H5 Q3.5,10 3.5,8.5 V5 Q3.5,3.5 5,3.5 Z M15.5,3.5 H19 Q20.5,3.5 20.5,5 V8.5 Q20.5,10 19,10 H15.5 Q14,10 14,8.5 V5 Q14,3.5 15.5,3.5 Z M5,14 H8.5 Q10,14 10,15.5 V19 Q10,20.5 8.5,20.5 H5 Q3.5,20.5 3.5,19 V15.5 Q3.5,14 5,14 Z M17.25,14 V20.5 M14,17.25 H20.5"),
    TUNE("M3,7 H7 M12,7 H21 M3,17 H12 M17,17 H21 M12,7 A2.5,2.5 0,1 1,7,7 A2.5,2.5 0,1 1,12,7 Z M17,17 A2.5,2.5 0,1 1,12,17 A2.5,2.5 0,1 1,17,17 Z"),
    BACK("M14,5 L7,12 L14,19 M7,12 L21,12"),
    PREVIOUS("M15,5 L8,12 L15,19"),
    NEXT("M9,5 L16,12 L9,19"),
    KEY("M10,9 A4,4 0,1 1,2,9 A4,4 0,1 1,10,9 M10,9 L21,9 L21,13 M17,9 L17,12"),
    USAGE("M4,19 L4,5 M4,19 L21,19 M8,15 L8,11 M13,15 L13,7 M18,15 L18,3"),
    ROUTE("M5,4 L5,14 Q5,19 10,19 L19,19 M5,9 L15,9 Q19,9 19,4 M16,6 L19,3 L22,6 M16,16 L19,19 L16,22"),
    PLUGIN("M8,3 L8,8 M16,3 L16,8 M5,8 L19,8 L19,11 Q19,17 12,17 Q5,17 5,11 Z M12,17 L12,22"),
    DEVICE("M8,2 H16 Q19,2 19,5 V19 Q19,22 16,22 H8 Q5,22 5,19 V5 Q5,2 8,2 Z M10,18.5 H14"),
    MODELS("M12,2 L22,7 L12,12 L2,7 Z M2,12 L12,17 L22,12 M2,17 L12,22 L22,17"),
    SEARCH("M10.5,4 A6.5,6.5 0,1 1,10.5,17 A6.5,6.5 0,1 1,10.5,4 M15.5,15.5 L21,21"),
    CLOSE("M6,6 L18,18 M6,18 L18,6"),
    OPTIONS("M5,12 L5.3,12 M12,12 L12.3,12 M19,12 L19.3,12"),
    EDIT("M4,16 L16,4 Q17,3 18,4 L20,6 Q21,7 20,8 L8,20 L3,21 Z M14,6 L18,10"),
    DELETE("M3,6 L21,6 M9,6 L9,3 L15,3 L15,6 M6,6 L7,21 L17,21 L18,6 M10,10 L10,17 M14,10 L14,17"),
    COPY("M10.5,8 H18.5 Q21,8 21,10.5 V18.5 Q21,21 18.5,21 H10.5 Q8,21 8,18.5 V10.5 Q8,8 10.5,8 Z M4.5,15.5 Q3,15 3,13 V5.5 Q3,3 5.5,3 H13 Q15,3 15.5,4.5"),
    CHECK("M4,12 L10,18 L20,6"),
    HISTORY("M3,5 L3,10 L8,10 M3,10 A9,9 0,1 1,4,16 M12,7 L12,12 L15,14"),
    REFRESH("M3,5 L3,10 L8,10 M21,19 L21,14 L16,14 M3,10 A9,9 0,0 1,20,8 M21,14 A9,9 0,0 1,4,16"),
    SEND("M12,20 V4 M4.5,11.5 L12,4 L19.5,11.5"),
    STOP("M8,6 H16 Q18,6 18,8 V16 Q18,18 16,18 H8 Q6,18 6,16 V8 Q6,6 8,6 Z"),
    DOWN("M5,9 L12,16 L19,9"),
    UP("M5,15 L12,8 L19,15"),
}

@Composable
internal fun AppIcon(
    symbol: AppSymbol,
    modifier: Modifier = Modifier,
    description: String? = null,
    selected: Boolean = false,
) {
    val vector = remember(symbol, selected) {
        ImageVector.Builder(symbol.name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(
                pathData = PathParser().parsePathString(symbol.path).toNodes(),
                fill = if (symbol == AppSymbol.STOP || selected) SolidColor(Color.Black) else null,
                fillAlpha = if (selected) 0.16f else 1f,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = if (selected || symbol == AppSymbol.SEND) 2f else 1.7f,
                strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round,
                strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
        }.build()
    }
    Icon(vector, contentDescription = description, modifier = modifier.size(UiSpacing.icon))
}
