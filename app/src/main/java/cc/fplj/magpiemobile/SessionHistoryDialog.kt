package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cc.fplj.magpiemobile.data.ConversationSummary
import cc.fplj.magpiemobile.data.HistoryMatch
import cc.fplj.magpiemobile.theme.UiSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val HISTORY_PAGE_SIZE = 30

@Composable
internal fun SessionHistoryDialog(
    state: ChatUiState,
    idle: Boolean,
    onDismiss: () -> Unit,
    viewModel: ChatViewModel,
    visible: Boolean = true,
) {
    MotionDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        // Queries, excerpts and pending destructive actions belong to this dialog only.
        var input by remember { mutableStateOf("") }
        var rename by remember { mutableStateOf<ConversationSummary?>(null) }
        var delete by remember { mutableStateOf<ConversationSummary?>(null) }
        val term = input.trim()
        val colors = MaterialTheme.colorScheme
        val rows = state.conversations.size.coerceIn(2, 6)
        val preferredHeight = ((184 + 84 * rows).dp * LocalDensity.current.fontScale).coerceIn(340.dp, 680.dp)
        Surface(
            modifier = Modifier.imePadding().padding(horizontal = UiSpacing.medium, vertical = UiSpacing.small)
                .widthIn(max = UiSpacing.proseWidth).fillMaxWidth()
                .heightIn(max = preferredHeight).fillMaxHeight(0.94f),
            color = colors.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact = maxHeight < 420.dp
                val showTitle = maxHeight >= 210.dp
                val listState = rememberLazyListState()
                LaunchedEffect(term) { listState.requestScrollToItem(0) }
                val search = remember(term, state.conversations, idle) { HistorySearch() }
                if (visible && idle && term.isNotEmpty()) {
                    LaunchedEffect(search, search.offset, search.retry) {
                        if (search.offset == 0) delay(220)
                        search.load { viewModel.searchHistory(term, search.offset) }
                    }
                }
                val matches = if (term.isEmpty()) {
                    remember(state.conversations) { state.conversations.map { HistoryMatch(it) } }
                } else search.matches
                Column(
                    Modifier.fillMaxSize().padding(if (compact) UiSpacing.small else UiSpacing.medium),
                    verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.tiny else UiSpacing.small),
                ) {
                    if (showTitle) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "历史会话（本机）",
                                Modifier.weight(1f).padding(start = UiSpacing.tiny).semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                            )
                            TextButton(onClick = onDismiss) { Text("关闭") }
                        }
                    }
                    ListSearchField(
                        value = input,
                        onValueChange = { input = it.take(120) },
                        hint = "搜索标题或聊天正文",
                        modifier = Modifier.testTag("history-search"),
                    )
                    if (!state.ready && state.notice.isNotBlank()) {
                        Text(state.notice, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                    LazyColumn(
                        Modifier.fillMaxWidth().weight(1f).testTag("history-list"),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.tiny else UiSpacing.small),
                    ) {
                        items(matches, key = { it.conversation.id }) { match ->
                            val chat = match.conversation
                            HistoryRow(
                                match = match, term = term, compact = compact, current = chat.id == state.selected?.id,
                                enabled = idle && visible,
                                onOpen = { viewModel.openHistoryMatch(match); onDismiss() },
                                onRename = { rename = chat },
                                onDelete = { delete = chat },
                            )
                        }
                        when {
                            term.isEmpty() && state.moreConversations -> item {
                                TextButton(
                                    enabled = idle, onClick = viewModel::moreConversations,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("加载更多会话") }
                            }
                            term.isEmpty() -> Unit
                            search.failed -> item {
                                TextButton(onClick = search::retryRead, modifier = Modifier.fillMaxWidth()) {
                                    Text("搜索失败，点此重试", color = colors.error)
                                }
                            }
                            search.loading -> item {
                                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = UiSpacing.small))
                            }
                            matches.isEmpty() -> item {
                                Text(
                                    "没有匹配的会话，试试更短的关键词。",
                                    Modifier.padding(UiSpacing.medium).semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                                )
                            }
                            search.hasMore -> item {
                                TextButton(onClick = search::nextPage, modifier = Modifier.fillMaxWidth()) {
                                    Text("加载更多结果")
                                }
                            }
                        }
                    }
                }
            }
        }
        rename?.let { chat ->
            RenameConversationDialog(
                chat = chat, enabled = idle,
                onDismiss = { rename = null },
                onSave = { title -> viewModel.renameConversation(chat.id, title); rename = null },
            )
        }
        delete?.let { chat ->
            AlertDialog(
                onDismissRequest = { delete = null },
                title = { Text("删除会话？") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                        Text(chat.title, style = MaterialTheme.typography.titleMedium)
                        Text("本机会话中的所有消息和草稿将一并删除，无法撤销。")
                    }
                },
                dismissButton = { TextButton(onClick = { delete = null }) { Text("取消") } },
                confirmButton = {
                    Button(
                        enabled = idle,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                        onClick = { viewModel.deleteConversation(chat.id); delete = null },
                        modifier = Modifier.testTag("history-confirm-delete"),
                    ) { Text("确认删除") }
                },
            )
        }
    }
}

/** Each new term gets its own state and effect. A cancelled read cannot publish to the next term. */
private class HistorySearch {
    var matches by mutableStateOf(emptyList<HistoryMatch>())
        private set
    var offset by mutableIntStateOf(0)
        private set
    var retry by mutableIntStateOf(0)
        private set
    var loading by mutableStateOf(true)
        private set
    var failed by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set

    fun nextPage() {
        loading = true
        offset += HISTORY_PAGE_SIZE
    }

    fun retryRead() {
        loading = true
        failed = false
        retry++
    }

    suspend fun load(read: suspend () -> List<HistoryMatch>) {
        try {
            val page = read()
            matches = (matches + page.take(HISTORY_PAGE_SIZE)).distinctBy { it.conversation.id }
            hasMore = page.size > HISTORY_PAGE_SIZE
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

@Composable
private fun HistoryRow(
    match: HistoryMatch,
    term: String,
    compact: Boolean,
    current: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val chat = match.conversation
    val colors = MaterialTheme.colorScheme
    var options by remember { mutableStateOf(false) }
    Surface(
        enabled = enabled,
        onClick = onOpen,
        shape = MaterialTheme.shapes.medium,
        color = if (current) colors.primaryContainer else colors.surfaceContainerLowest,
        contentColor = if (current) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth().testTag("history-row:${chat.id}").semantics { selected = current },
    ) {
        Row(
            Modifier.padding(start = UiSpacing.inset, end = UiSpacing.tiny),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.weight(1f).padding(vertical = if (compact) UiSpacing.tiny else UiSpacing.inset),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
            ) {
                Text(
                    highlighted(chat.title, term),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                match.excerpt?.let { snippet ->
                    Text(
                        highlighted(snippet.replace('\n', ' ').replace('\r', ' ').trim(), term),
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    listOfNotNull(
                        "当前".takeIf { current }, "只读存档".takeIf { chat.legacy }, chatDate(chat.updatedAt),
                    ).joinToString(" · "),
                    color = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (!chat.legacy) {
                Box {
                    AppIconButton(
                        enabled = enabled, onClick = { options = true },
                        modifier = Modifier.testTag("history-options:${chat.id}"),
                    ) { AppIcon(AppSymbol.OPTIONS, description = "管理会话：${chat.title}") }
                    DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                        DropdownMenuItem(
                            text = { Text("重命名") }, leadingIcon = { AppIcon(AppSymbol.EDIT) },
                            onClick = { options = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = colors.error) },
                            leadingIcon = { AppIcon(AppSymbol.DELETE) },
                            onClick = { options = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun highlighted(text: String, term: String): androidx.compose.ui.text.AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return buildAnnotatedString {
        append(text)
        val index = if (term.isEmpty()) -1 else text.indexOf(term, ignoreCase = true)
        if (index >= 0) {
            addStyle(SpanStyle(background = colors.primary, color = colors.onPrimary), index, index + term.length)
        }
    }
}

@Composable
private fun RenameConversationDialog(
    chat: ConversationSummary,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var title by remember(chat.id) { mutableStateOf(chat.title) }
    val valid = title.isNotBlank() && title.trim().none { it.isISOControl() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名会话") },
        text = {
            OutlinedTextField(
                value = title, onValueChange = { title = it.take(120) },
                enabled = enabled, singleLine = true, label = { Text("会话标题") },
                isError = !valid, modifier = Modifier.fillMaxWidth().testTag("history-title"),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (enabled && valid) onSave(title.trim()) }),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            Button(enabled = enabled && valid, onClick = { onSave(title.trim()) }) { Text("保存") }
        },
    )
}

private val chatDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
internal fun chatDate(ts: Long): String = chatDateFormat.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()))
