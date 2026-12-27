package cc.fplj.magpiemobile

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun AssistantReplyReader(
    title: String,
    source: String,
    format: Boolean,
    streaming: Boolean,
    onRead: (() -> Unit)? = null,
) {
    val clipboard = rememberSensitiveClipboardManager()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val finished = source.takeIf { format }
    var blocks by remember(finished) { mutableStateOf<List<ReplyBlock>?>(null) }
    var showSource by rememberSaveable(finished) { mutableStateOf(false) }
    if (finished != null) {
        LaunchedEffect(finished) {
            blocks = withContext(Dispatchers.Default) { parseReplyMarkdown(finished) }
        }
    }
    val document = blocks.takeUnless { showSource }
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = type.labelMedium, color = colors.primary)
            if (blocks != null) {
                TextButton(
                    onClick = { showSource = !showSource },
                    modifier = Modifier.testTag("chat-reply-view"),
                ) { Text(if (showSource) "阅读模式" else "查看原文") }
            }
            if (onRead != null) {
                IconButton(onClick = onRead, modifier = Modifier.testTag("chat-read-reply-top")) {
                    AppIcon(AppSymbol.BOOK, description = "全屏阅读回复")
                }
            }
        }
        CompositionLocalProvider(LocalClipboardManager provides clipboard) {
            SelectionContainer {
                if (document == null) {
                    Text(
                        source.ifBlank { "（空回复）" },
                        style = type.bodyLarge,
                        modifier = Modifier.semantics {
                            if (streaming) liveRegion = LiveRegionMode.Polite
                        },
                    )
                } else {
                    ReplyBlocks(document, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun ReplyBlocks(
    blocks: List<ReplyBlock>,
    modifier: Modifier = Modifier,
    tight: Boolean = false,
    onHeadingPlaced: ((index: Int, y: Int) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (tight) UiSpacing.tiny else UiSpacing.inset)) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is ReplyBlock.Prose -> ReplyText(
                    block.runs,
                    style = when (block.heading) {
                        1 -> type.headlineSmall
                        2 -> type.titleLarge
                        3, 4, 5, 6 -> type.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        else -> type.bodyLarge
                    },
                    modifier = when {
                        block.heading == null -> Modifier
                        onHeadingPlaced == null -> Modifier.semantics { heading() }
                        else -> Modifier.semantics { heading() }.onPlaced {
                            onHeadingPlaced(index, it.positionInParent().y.roundToInt())
                        }
                    },
                )
                is ReplyBlock.CodeBlock -> ReplyCode(block)
                is ReplyBlock.Quote -> {
                    val rail = colors.primary
                    ReplyBlocks(
                        block.blocks,
                        Modifier.fillMaxWidth().drawBehind {
                            val width = 2.dp.toPx()
                            val x = if (layoutDirection == LayoutDirection.Ltr) width / 2 else size.width - width / 2
                            drawLine(rail, Offset(x, 0f), Offset(x, size.height), width)
                        }.padding(start = UiSpacing.inset),
                    )
                }
                is ReplyBlock.Items -> Column(
                    verticalArrangement = Arrangement.spacedBy(if (block.tight) UiSpacing.tiny else UiSpacing.small),
                ) {
                    block.items.forEachIndexed { index, children ->
                        Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                            Text(
                                block.firstNumber?.let { (it + index).toString() + "." } ?: "•",
                                color = colors.primary, style = type.bodyLarge,
                            )
                            ReplyBlocks(children, modifier = Modifier.weight(1f), tight = block.tight)
                        }
                    }
                }
                is ReplyBlock.Table -> ReplyTable(block)
                ReplyBlock.Divider -> HorizontalDivider(color = colors.outlineVariant)
            }
        }
    }
}

@Composable
private fun ReplyText(runs: List<ReplyRun>, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val content = remember(runs, colors.secondaryContainer, colors.onSecondaryContainer) {
        buildAnnotatedString {
            runs.forEach { run ->
                if (run.emphasis.isEmpty()) append(run.text)
                else {
                    val isCode = ReplyEmphasis.CODE in run.emphasis
                    withStyle(SpanStyle(
                        fontWeight = FontWeight.SemiBold.takeIf { ReplyEmphasis.BOLD in run.emphasis },
                        fontStyle = FontStyle.Italic.takeIf { ReplyEmphasis.ITALIC in run.emphasis },
                        fontFamily = FontFamily.Monospace.takeIf { isCode },
                        fontSynthesis = FontSynthesis.All,
                        background = if (isCode) colors.secondaryContainer else androidx.compose.ui.graphics.Color.Unspecified,
                        color = if (isCode) colors.onSecondaryContainer else androidx.compose.ui.graphics.Color.Unspecified,
                    )) { append(run.text) }
                }
            }
        }
    }
    Text(content, modifier = modifier, style = style)
}

@Composable
private fun ReplyCode(block: ReplyBlock.CodeBlock) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val scroll = rememberScrollState()
    // Extremely wide lines can exceed the native text layout's drawable range.
    val code = remember(block.text) { block.text.removeSuffix("\n") }
    val forceWrap = remember(code) { code.lineSequence().any { it.length > 256 } }
    var wrapLines by rememberSaveable(code) { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().testTag("chat-reply-code"),
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        border = BorderStroke(UiSpacing.hairline, colors.outlineVariant),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().background(colors.secondaryContainer)
                    .padding(start = UiSpacing.inset, end = UiSpacing.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    block.language ?: "代码", Modifier.weight(1f),
                    style = type.labelMedium, color = colors.onSecondaryContainer,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!forceWrap && (wrapLines || scroll.canScrollForward || scroll.canScrollBackward)) {
                    TextButton(
                        onClick = { wrapLines = !wrapLines },
                        modifier = Modifier.testTag("chat-code-wrap"),
                    ) {
                        Text(if (wrapLines) "横向滚动" else "自动换行", style = type.labelMedium)
                    }
                }
                // Copy only the displayed code, excluding the fence's final line break.
                ChatCopyButton(code, "复制代码", "已复制代码", Modifier.testTag("chat-copy-code"))
            }
            Box(
                Modifier.fillMaxWidth().then(if (forceWrap || wrapLines) Modifier else Modifier.horizontalScroll(scroll)),
            ) {
                Text(
                    code,
                    style = type.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(UiSpacing.inset),
                )
            }
        }
    }
}

@Composable
private fun ReplyTable(table: ReplyBlock.Table) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val columns = table.rows.first().size
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("chat-reply-table")) {
        // Fit whole columns at the scroll boundaries so the next label isn't clipped mid-glyph.
        val visibleColumns = (maxWidth / 108.dp).toInt().coerceIn(1, columns)
        val cellWidth = (maxWidth / visibleColumns).coerceAtMost(300.dp)
        val tableWidth = cellWidth * columns
        val scroll = rememberScrollState()
        Surface(
            modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerLow,
            border = BorderStroke(UiSpacing.hairline, colors.outlineVariant),
        ) {
            Column {
                if (visibleColumns < columns) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = UiSpacing.inset, vertical = UiSpacing.tiny),
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "横向滑动 · 共 ${columns} 列", Modifier.weight(1f),
                            style = type.labelSmall, color = colors.onSurfaceVariant,
                        )
                        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
                        if (scroll.canScrollBackward) AppIcon(if (rtl) AppSymbol.NEXT else AppSymbol.PREVIOUS)
                        if (scroll.canScrollForward) AppIcon(if (rtl) AppSymbol.PREVIOUS else AppSymbol.NEXT)
                    }
                }
                Box(Modifier.fillMaxWidth().testTag("chat-reply-table-scroll").horizontalScroll(scroll)) {
                    Column(Modifier.width(tableWidth)) {
                        table.rows.forEachIndexed { index, cells ->
                            if (index != 0) HorizontalDivider(color = colors.outlineVariant)
                            Row(
                                Modifier.background(
                                    if (index == 0) colors.secondaryContainer
                                    else if (index % 2 == 0) colors.surfaceContainerLowest
                                    else colors.surfaceContainerLow,
                                ),
                            ) {
                                for (column in 0 until columns) {
                                    ReplyText(
                                        cells.getOrElse(column) { emptyList() },
                                        style = if (index == 0) type.labelLarge.copy(color = colors.onSecondaryContainer)
                                        else type.bodySmall,
                                        modifier = Modifier.width(cellWidth).heightIn(min = UiSpacing.large)
                                            .padding(horizontal = UiSpacing.inset, vertical = UiSpacing.tiny),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChatCopyButton(text: String, label: String, copiedLabel: String, modifier: Modifier = Modifier) {
    val clipboard = rememberSensitiveClipboardManager()
    val context = LocalContext.current
    var copyCount by remember(text) { mutableIntStateOf(0) }
    LaunchedEffect(copyCount) {
        if (copyCount > 0) {
            delay(1600)
            copyCount = 0
        }
    }
    IconButton(enabled = text.isNotEmpty(), modifier = modifier, onClick = {
        try {
            clipboard.setText(AnnotatedString(text))
            copyCount++
        } catch (_: Exception) {
            Toast.makeText(context, "复制失败，可以长按选择文字。", Toast.LENGTH_SHORT).show()
        }
    }) {
        AppIcon(
            if (copyCount > 0) AppSymbol.CHECK else AppSymbol.COPY,
            description = if (copyCount > 0) copiedLabel else label,
        )
    }
}
