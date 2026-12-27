package cc.fplj.magpiemobile

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.Typography
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.theme.UiSpacing
import cc.fplj.magpiemobile.theme.UiMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ReplyReadingDialog(source: String?, scale: Int, onScale: (Int) -> Unit, onClose: () -> Unit) {
    FullScreenDialog(visible = source != null, onDismissRequest = { onClose(); true }) {
        // Keep content for the exit animation only. Never save the reply in Activity state.
        var retained by remember { mutableStateOf(source) }
        val text = source ?: retained ?: return@FullScreenDialog
        SideEffect { if (source != null) retained = source }
        key(text) {
            val document by produceState<ReadingDocument?>(null, text) {
                value = withContext(Dispatchers.Default) { readingDocument(text) }
            }
            Surface(Modifier.fillMaxSize().testTag("reply-reader")) {
                Column(
                    Modifier.fillMaxSize().safeDrawingPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ReadingPage(text, document, scale, onScale, onClose)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ReadingPage(
    source: String,
    document: ReadingDocument?,
    scale: Int,
    onScale: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var raw by remember { mutableStateOf(false) }
    val formattedScroll = rememberScrollState()
    val rawScroll = rememberScrollState()
    val blocks = document?.blocks.takeUnless { raw }
    val scroll = if (blocks != null) formattedScroll else rawScroll
    val anchors = remember { mutableMapOf<Int, Int>() }
    val sections = document?.sections.orEmpty()
    var outline by remember { mutableStateOf(false) }
    var activeSection by remember { mutableStateOf<Int?>(null) }
    var restore by remember { mutableStateOf<ReadingPosition?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = rememberSensitiveClipboardManager()
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val readerType = remember(type, scale) { type.forReading(scale) }
    val toolbar = Modifier.widthIn(max = UiSpacing.contentWidth).fillMaxWidth().padding(horizontal = UiSpacing.small)
    LaunchedEffect(scale, raw) {
        val position = restore ?: return@LaunchedEffect
        restore = null
        // Wait for the new text layout to place the headings and set the scroll range.
        withFrameNanos { }
        scroll.scrollTo(position.offset(if (blocks == null) emptyMap() else anchors, scroll.maxValue))
    }
    Row(toolbar.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIconButton(onClick = onClose, modifier = Modifier.testTag("reader-close")) {
            AppIcon(AppSymbol.BACK, description = "返回聊天")
        }
        Column(Modifier.weight(1f).padding(horizontal = UiSpacing.tiny)) {
            Text(
                "专注阅读", Modifier.semantics { heading() }, style = type.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (document != null) ReadingDetails(document.characterCount, scroll)
        }
        if (document?.blocks != null) {
            TextButton(onClick = { raw = !raw }, modifier = Modifier.testTag("reader-mode")) {
                Text(if (raw) "排版" else "原文")
            }
        }
        ChatCopyButton(source, "复制回复原文", "已复制回复原文", Modifier.testTag("reader-copy"))
    }
    if (document == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (scroll.canScrollForward || scroll.canScrollBackward) {
        LinearProgressIndicator(
            progress = { scroll.value.toFloat() / scroll.maxValue.coerceAtLeast(1) },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            trackColor = colors.outlineVariant,
        )
    } else HorizontalDivider(Modifier.height(2.dp), color = colors.outlineVariant)

    Box(
        Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth().weight(1f)
            .testTag("reader-scroll").verticalScroll(scroll).padding(UiSpacing.card),
    ) {
        MaterialTheme(typography = readerType) {
            CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                SelectionContainer {
                    if (blocks == null) {
                        Text(source, style = readerType.bodyLarge, modifier = Modifier.testTag("reader-text"))
                    } else {
                        ReplyBlocks(blocks, Modifier.fillMaxWidth(), onHeadingPlaced = { index, y ->
                            anchors[index] = y
                        })
                    }
                }
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant)
    ReadingToolbar(
        toolbar, scale, canGoUp = scroll.canScrollBackward, hasSections = blocks != null && sections.isNotEmpty(),
        onTop = { scope.launch { scroll.moveToSection(0) } },
        onScale = { newScale ->
            view.selectionTick()
            restore = readingPosition(if (blocks == null) emptyMap() else anchors, scroll.value, scroll.maxValue)
            onScale(newScale)
        },
        onOutline = {
            activeSection = sections.lastOrNull { (anchors[it.index] ?: Int.MAX_VALUE) <= scroll.value }?.index
            outline = true
        },
    )
    ReadingOutline(
        outline, sections, activeSection,
        onDismiss = { outline = false },
        onSelect = { section ->
            outline = false
            anchors[section.index]?.let { y ->
                view.selectionTick()
                scope.launch { formattedScroll.moveToSection(y) }
            }
        },
    )
}

// Skip distant pages instead of flashing every paragraph by during a long jump.
private suspend fun ScrollState.moveToSection(offset: Int) {
    val target = offset.coerceIn(0, maxValue)
    val travel = (viewportSize / 3).coerceAtLeast(1)
    val start = target + (value - target).coerceIn(-travel, travel)
    if (start != value) scrollTo(start)
    animateScrollTo(target, tween(UiMotion.normal, easing = UiMotion.easing))
}

@Composable
private fun ReadingDetails(count: Int, scroll: ScrollState) {
    val percent by remember(scroll) {
        derivedStateOf {
            if (scroll.maxValue == Int.MAX_VALUE || scroll.maxValue == 0) null
            else (100f * scroll.value / scroll.maxValue).roundToInt()
        }
    }
    Text(
        "$count 字符" + (percent?.let { " · $it%" } ?: ""),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ReadingToolbar(
    modifier: Modifier,
    scale: Int,
    canGoUp: Boolean,
    hasSections: Boolean,
    onTop: () -> Unit,
    onScale: (Int) -> Unit,
    onOutline: () -> Unit,
) {
    val type = MaterialTheme.typography
    BoxWithConstraints(modifier.padding(vertical = UiSpacing.small)) {
        val compact = maxWidth < 336.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (hasSections) {
                    if (compact) {
                        AppIconButton(onClick = onOutline, modifier = Modifier.testTag("reader-outline")) {
                            AppIcon(AppSymbol.OUTLINE, description = "目录")
                        }
                    } else {
                        TextButton(onClick = onOutline, modifier = Modifier.testTag("reader-outline")) {
                            AppIcon(AppSymbol.OUTLINE)
                            Text("目录", Modifier.padding(start = UiSpacing.tiny))
                        }
                    }
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIconButton(
                        enabled = scale > 90, onClick = { onScale(scale - 10) },
                        modifier = Modifier.testTag("reader-smaller").semantics { contentDescription = "缩小字号" },
                    ) { Text("A−", style = type.labelMedium) }
                    TextButton(
                        enabled = scale != 100, onClick = { onScale(100) },
                        modifier = Modifier.testTag("reader-reset").semantics { contentDescription = "恢复默认字号" },
                        colors = ButtonDefaults.textButtonColors(disabledContentColor = MaterialTheme.colorScheme.onSecondaryContainer),
                    ) { Text("$scale%", style = type.labelMedium, maxLines = 1) }
                    AppIconButton(
                        enabled = scale < 140, onClick = { onScale(scale + 10) },
                        modifier = Modifier.testTag("reader-larger").semantics { contentDescription = "放大字号" },
                    ) { Text("A+", style = type.titleMedium) }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                AppIconButton(enabled = canGoUp, onClick = onTop, modifier = Modifier.testTag("reader-top")) {
                    AppIcon(AppSymbol.TOP, description = "回到开头")
                }
            }
        }
    }
}

@Composable
private fun ReadingOutline(
    visible: Boolean,
    sections: List<ReadingSection>,
    active: Int?,
    onDismiss: () -> Unit,
    onSelect: (ReadingSection) -> Unit,
) {
    MotionDialog(visible = visible, onDismissRequest = onDismiss) {
        val colors = MaterialTheme.colorScheme
        val type = MaterialTheme.typography
        val current = sections.indexOfFirst { it.index == active }
        val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
        val baseLevel = sections.minOfOrNull { it.level } ?: 1
        Surface(
            Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth().heightIn(max = 520.dp),
            shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow,
        ) {
            Column(Modifier.padding(UiSpacing.inset)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "回复目录", Modifier.weight(1f).padding(start = UiSpacing.small).semantics { heading() },
                        style = type.titleLarge,
                    )
                    AppIconButton(onClick = onDismiss, modifier = Modifier.testTag("reader-outline-close")) {
                        AppIcon(AppSymbol.CLOSE, description = "关闭目录")
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false), state = list) {
                    itemsIndexed(sections, key = { _, section -> section.index }) { index, section ->
                        val chosen = section.index == active
                        Surface(
                            onClick = { onSelect(section) },
                            modifier = Modifier.fillMaxWidth().testTag("reader-section-$index")
                                .semantics { selected = chosen },
                            shape = MaterialTheme.shapes.medium,
                            color = if (chosen) colors.primaryContainer else colors.surfaceContainerLow,
                        ) {
                            Row(
                                Modifier.heightIn(min = UiSpacing.touch).padding(UiSpacing.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text((index + 1).toString().padStart(2, '0'), style = type.labelMedium, color = colors.primary)
                                Text(
                                    section.title,
                                    Modifier.weight(1f).padding(start = UiSpacing.inset * (1 + (section.level - baseLevel).coerceAtMost(2))),
                                    style = type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                if (chosen) AppIcon(AppSymbol.CHECK)
                            }
                        }
                    }
                }
            }
        }
    }
}

// Scale prose, headings, code and cells together while leaving the navigation controls at system size.
private fun Typography.forReading(percent: Int): Typography {
    val factor = percent / 100f
    fun TextStyle.scaled() = copy(fontSize = fontSize * factor, lineHeight = lineHeight * factor)
    return copy(
        bodyLarge = bodyLarge.scaled(), bodySmall = bodySmall.scaled(), labelLarge = labelLarge.scaled(),
        headlineSmall = headlineSmall.scaled(), titleLarge = titleLarge.scaled(), titleMedium = titleMedium.scaled(),
    )
}
