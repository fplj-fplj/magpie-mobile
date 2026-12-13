package cc.fplj.magpiemobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.data.StoredChatMessage
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.flow.collect

@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ChatPanel(
    viewModel: ChatViewModel,
    modelGroups: List<ModelPickerGroup>,
    selectedModel: String,
    onSelectModel: (String) -> Unit,
    onSend: (String, ProviderSessionKey?) -> Unit,
    canConnect: Boolean,
    catalogSession: ProviderSessionKey?,
    providerBusy: Boolean,
    onOpenGateway: () -> Unit = {},
    onOpenProviders: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var historyOpen by remember { mutableStateOf(false) }
    var conversationMenuOpen by remember { mutableStateOf(false) }
    var modelSheet by remember { mutableStateOf(false) }
    var modelSheetSession by remember { mutableStateOf<ProviderSessionKey?>(null) }
    val idle = state.ready && !state.busy && !state.sending
    val configuration = LocalConfiguration.current
    // A popup may change IME visibility; keep its anchor until the user dismisses it.
    val compactChrome = configuration.screenHeightDp < 520 || WindowInsets.isImeVisible ||
        conversationMenuOpen
    val modelEntries = remember(modelGroups) { modelGroups.flatMap { it.entries } }
    val modelIds = remember(modelEntries) { modelEntries.map { it.id } }
    val selectedEntry = remember(modelEntries, selectedModel) {
        modelEntries.firstOrNull { it.id == selectedModel }
    }
    val liveVisible = state.sending || state.partial.isNotEmpty() ||
        state.partialReasoning.isNotEmpty()

    LaunchedEffect(catalogSession) {
        if (modelSheetSession != catalogSession) modelSheet = false
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("chat-panel")
            .semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = UiSpacing.small,
                    vertical = if (compactChrome) UiSpacing.small else UiSpacing.medium,
                ),
            verticalArrangement = Arrangement.spacedBy(
                UiSpacing.small,
            ),
        ) {
            if (!compactChrome) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        state.selected?.title ?: "新的对话",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (state.sending) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (state.sending) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Text(
                            when {
                                state.sending -> "生成中"
                                state.selected?.legacy == true -> "只读"
                                else -> "本机"
                            },
                            modifier = Modifier.padding(horizontal = UiSpacing.inset, vertical = UiSpacing.tiny),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModelSelectionField(
                    displayName = if (selectedModel.isBlank()) "选择模型"
                    else selectedEntry?.displayName ?: selectedModel,
                    enabled = canConnect && catalogSession != null && modelIds.isNotEmpty() &&
                        idle && state.selected?.legacy != true,
                    modifier = Modifier.weight(1f).testTag("chat-model-selector").semantics {
                        testTagsAsResourceId = true
                    },
                    compact = true,
                    onClick = { modelSheetSession = catalogSession; modelSheet = true },
                )
                if (compactChrome) {
                    CompactConversationMenu(
                        expanded = conversationMenuOpen,
                        onExpandedChange = { conversationMenuOpen = it },
                        state = state,
                        idle = idle,
                        providerBusy = providerBusy,
                        onNewConversation = viewModel::newConversation,
                        onHistory = { historyOpen = true },
                        onRefresh = viewModel::refresh,
                        onOlderMessages = viewModel::olderMessages,
                    )
                }
            }

            if (!compactChrome) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                ) {
                    TextButton(
                        enabled = idle && !providerBusy,
                        onClick = viewModel::newConversation,
                    ) { Text("新会话", maxLines = 1) }
                    TextButton(enabled = idle, onClick = { historyOpen = true }) {
                        Text("历史会话", maxLines = 1)
                    }
                    TextButton(
                        enabled = !state.busy && !state.sending,
                        onClick = viewModel::refresh,
                    ) { Text("重读记录", maxLines = 1) }
                    if (state.viewingOlderMessages) {
                        TextButton(enabled = idle, onClick = viewModel::refresh) {
                            Text("回最新消息", maxLines = 1)
                        }
                    }
                    if (state.olderMessages) {
                        TextButton(enabled = idle, onClick = viewModel::olderMessages) {
                            Text("更早 50 条", maxLines = 1)
                        }
                    }
                }
            }

            if (state.selected?.legacy == true) {
                Text(
                    "旧版只读存档；新建会话后可继续发送。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.messages.isNotEmpty() || liveVisible) {
                ChatMessageTimeline(state, compactChrome, Modifier.weight(1f))
            } else if (state.busy) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("读取本机记录中…", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (state.ready) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    ChatSetupState(
                        canConnect = canConnect,
                        hasSelectedModel = selectedModel.isNotBlank(),
                        showSuggestions = !compactChrome,
                        onSuggestionSelected = viewModel::editDraft,
                        onOpenGateway = onOpenGateway,
                        onOpenProviders = onOpenProviders,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (state.importNotice.isNotBlank()) {
                Text(state.importNotice, style = MaterialTheme.typography.bodySmall)
            }
            if (state.busy && state.messages.isNotEmpty()) {
                Text("正在刷新本机记录…", style = MaterialTheme.typography.bodySmall)
            }
            if (state.contextBlocked) {
                Text(
                    "上下文已达到安全上限；记录仍保留，请新建会话。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (!canConnect && !compactChrome) {
                Text(
                    "连接网关并选择可用模型后即可发送。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.notice.isNotBlank()) {
                Text(state.notice, style = MaterialTheme.typography.bodySmall)
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(UiSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(UiSpacing.small),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    OutlinedTextField(
                        value = state.draft,
                        onValueChange = viewModel::editDraft,
                        enabled = idle && state.selected?.legacy != true,
                        modifier = Modifier.weight(1f)
                            .testTag("chat-draft")
                            .semantics { testTagsAsResourceId = true },
                        minLines = 1,
                        maxLines = 5,
                        placeholder = { Text("写下你的问题…") },
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            disabledBorderColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    )
                    Button(
                        enabled = idle && canConnect && catalogSession != null && !providerBusy &&
                            state.selected?.legacy == false && !state.contextBlocked &&
                            state.draft.isNotBlank() && selectedModel in modelIds,
                        modifier = Modifier
                            .size(UiSpacing.touch)
                            .testTag("chat-send")
                            .semantics { testTagsAsResourceId = true },
                        contentPadding = PaddingValues(0.dp),
                        shape = MaterialTheme.shapes.medium,
                        onClick = { onSend(selectedModel, catalogSession) },
                    ) {
                        AppIcon(
                            AppSymbol.SEND,
                            description = if (state.sending) "正在等待模型回复" else "发送消息",
                        )
                    }
                }
            }
        }
    }
    ModelSelectionSheet(
        visible = modelSheet && canConnect && catalogSession != null &&
            modelSheetSession == catalogSession,
        groups = modelGroups,
        selectedIds = setOfNotNull(selectedModel.takeIf { it.isNotBlank() }),
        onDismissRequest = { modelSheet = false },
        onSelectionChange = { selection ->
            if (canConnect && catalogSession != null && modelSheetSession == catalogSession) {
                selection.singleOrNull()?.let(onSelectModel)
            }
        },
        title = "选择模型",
        singleSelect = true,
    )
    if (historyOpen) {
        SessionHistoryDialog(
            state = state,
            idle = idle,
            onDismiss = { historyOpen = false },
            viewModel = viewModel,
        )
    }
}

@Composable
internal fun ChatMessageTimeline(
    state: ChatUiState,
    compact: Boolean,
    modifier: Modifier = Modifier,
    scrollState: LazyListState = rememberLazyListState(),
) {
    var followLatest by rememberSaveable(state.selected?.id) { mutableStateOf(true) }
    var wasViewingOlder by rememberSaveable(state.selected?.id) {
        mutableStateOf(state.viewingOlderMessages)
    }
    val dragged by scrollState.interactionSource.collectIsDraggedAsState()
    val canScrollForward by remember(scrollState) { derivedStateOf { scrollState.canScrollForward } }
    val liveVisible = state.sending || state.partial.isNotEmpty() || state.partialReasoning.isNotEmpty()

    LaunchedEffect(dragged, canScrollForward) {
        if (dragged) followLatest = false
        else if (!canScrollForward && scrollState.layoutInfo.totalItemsCount > 0 &&
            !state.viewingOlderMessages
        ) followLatest = true
    }
    LaunchedEffect(
        scrollState, state.selected?.id, state.viewingOlderMessages, followLatest, dragged,
    ) {
        val returnedToLatest = wasViewingOlder && !state.viewingOlderMessages
        wasViewingOlder = state.viewingOlderMessages
        if (state.viewingOlderMessages) {
            followLatest = false
            return@LaunchedEffect
        }
        if (returnedToLatest) followLatest = true
        if (!followLatest || dragged) return@LaunchedEffect
        snapshotFlow {
            val layout = scrollState.layoutInfo
            val lastItem = layout.visibleItemsInfo.lastOrNull()
            ChatTimelinePosition(
                count = layout.totalItemsCount,
                lastVisibleIndex = lastItem?.index ?: -1,
                overflow = lastItem?.let {
                    it.offset + it.size + layout.afterContentPadding - layout.viewportEndOffset
                } ?: 0,
            )
        }.collect { position ->
            if (position.count > 0) {
                if (position.lastVisibleIndex != position.count - 1) {
                    scrollState.scrollToItem(position.count - 1)
                } else if (position.overflow > 0) {
                    scrollState.scrollBy(position.overflow.toFloat())
                }
            }
        }
    }

    Box(modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("chat-message-list"),
            state = scrollState,
            verticalArrangement = Arrangement.spacedBy(UiSpacing.card),
            contentPadding = PaddingValues(vertical = if (compact) 0.dp else UiSpacing.small),
        ) {
            items(state.messages, key = { it.id }) { message -> ChatMessageBubble(message) }
            if (liveVisible) {
                item(key = "live-current-turn") {
                    LiveAssistantTurn(
                        userText = state.draft.takeIf { state.sending },
                        reasoning = state.partialReasoning,
                        answer = state.partial,
                        sending = state.sending,
                    )
                }
            }
        }
        if (!followLatest && canScrollForward && !state.viewingOlderMessages) {
            FilledTonalButton(
                onClick = { followLatest = true },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(UiSpacing.small).testTag("chat-jump-latest"),
            ) {
                AppIcon(AppSymbol.DOWN)
                Text("回到最新", modifier = Modifier.padding(start = UiSpacing.small))
            }
        }
    }
}

private data class ChatTimelinePosition(val count: Int, val lastVisibleIndex: Int, val overflow: Int)

/** A calm, actionable first-run state; the user never has to guess why Send is unavailable. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ChatSetupState(
    canConnect: Boolean,
    hasSelectedModel: Boolean,
    showSuggestions: Boolean,
    onSuggestionSelected: (String) -> Unit,
    onOpenGateway: () -> Unit,
    onOpenProviders: () -> Unit,
) {
    Column(
        modifier = Modifier
            .widthIn(max = UiSpacing.proseWidth)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(UiSpacing.small),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
    ) {
        Text("对话 · CHAT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(
            when {
                !canConnect -> "先连接你的模型服务"
                !hasSelectedModel -> "选择一个模型开始对话"
                else -> "想聊些什么？"
            },
            style = if (showSuggestions) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            when {
                !canConnect -> "连接网关并读取模型目录后，即可在这里发起对话。"
                !hasSelectedModel -> "模型目录已就绪；选择模型后就可以开始。"
                else -> "选一个起点，内容会放进输入框供你修改。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (canConnect && hasSelectedModel && showSuggestions) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
            ) {
                listOf(
                    "把这段文字总结成要点",
                    "用简单的话解释一个复杂概念",
                    "帮我起草一封邮件",
                ).forEachIndexed { index, prompt ->
                    SuggestionChip(
                        onClick = { onSuggestionSelected(prompt) },
                        label = { Text(prompt, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.heightIn(min = UiSpacing.touch)
                            .testTag("chat-suggestion-$index"),
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            if (!canConnect) {
                TextButton(onClick = onOpenGateway) { Text("网关管理") }
            }
            TextButton(onClick = onOpenProviders) { Text("模型提供商") }
        }
    }
}

/** Keep local conversation actions reachable without adding another row above the keyboard. */
@Composable
private fun CompactConversationMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    state: ChatUiState,
    idle: Boolean,
    providerBusy: Boolean,
    onNewConversation: () -> Unit,
    onHistory: () -> Unit,
    onRefresh: () -> Unit,
    onOlderMessages: () -> Unit,
) {
    Box {
        IconButton(
            onClick = { onExpandedChange(true) },
            modifier = Modifier.testTag("chat-conversation-menu"),
        ) {
            AppIcon(AppSymbol.CHAT, description = "会话操作")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            DropdownMenuItem(
                text = { Text("新会话") },
                enabled = idle && !providerBusy,
                onClick = { onExpandedChange(false); onNewConversation() },
                modifier = Modifier.testTag("chat-new-conversation"),
            )
            DropdownMenuItem(
                text = { Text("历史会话") },
                enabled = idle,
                onClick = { onExpandedChange(false); onHistory() },
                modifier = Modifier.testTag("chat-history"),
            )
            DropdownMenuItem(
                text = { Text("重读记录") },
                enabled = !state.busy && !state.sending,
                onClick = { onExpandedChange(false); onRefresh() },
                modifier = Modifier.testTag("chat-refresh"),
            )
            if (state.viewingOlderMessages) {
                DropdownMenuItem(
                    text = { Text("回最新消息") },
                    enabled = idle,
                    onClick = { onExpandedChange(false); onRefresh() },
                    modifier = Modifier.testTag("chat-latest"),
                )
            }
            if (state.olderMessages) {
                DropdownMenuItem(
                    text = { Text("更早 50 条") },
                    enabled = idle,
                    onClick = { onExpandedChange(false); onOlderMessages() },
                    modifier = Modifier.testTag("chat-older"),
                )
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(message: StoredChatMessage) {
    when (message.role) {
        "user" -> UserBubble(text = message.text, footer = messageFooter(message))
        "assistant" -> AssistantBubble(
            text = message.text,
            reasoning = message.reasoning,
            stateKey = "message-${message.id}",
            footer = messageFooter(message),
        )
        else -> StatusBubble(message)
    }
}

@Composable
private fun UserBubble(text: String, footer: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth(0.88f),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Column(
                modifier = Modifier.padding(UiSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
            ) {
                Text("你", style = MaterialTheme.typography.labelSmall)
                SelectionContainer {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (footer.isNotBlank()) {
                    Text(
                        footer,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantBubble(
    text: String,
    reasoning: String,
    stateKey: String,
    footer: String,
    streaming: Boolean = false,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Column(
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
        ) {
            ReasoningCard(
                reasoning = reasoning,
                streaming = streaming && text.isBlank(),
                stateKey = stateKey,
            )
            Column(
                modifier = Modifier.padding(vertical = UiSpacing.tiny),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
            ) {
                Text(
                    if (streaming) "Magpie · 正在回答" else "Magpie",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                SelectionContainer {
                    Text(
                        text.ifBlank { "（空回复）" },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics {
                            if (streaming) liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
                if (footer.isNotBlank()) {
                    Text(
                        footer,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBubble(message: StoredChatMessage) {
    val failed = message.state in setOf("FAILED", "INTERRUPTED") ||
        message.role == "error"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth(0.9f),
            shape = MaterialTheme.shapes.medium,
            color = if (failed) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (failed) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier.padding(UiSpacing.medium),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
            ) {
                Text(
                    if (message.role == "error") "本轮状态"
                    else "旧记录 · ${message.state}",
                    style = MaterialTheme.typography.labelSmall,
                )
                SelectionContainer {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                }
                Text(messageFooter(message), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun LiveAssistantTurn(
    userText: String?,
    reasoning: String,
    answer: String,
    sending: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.card)) {
        if (!userText.isNullOrBlank()) {
            UserBubble(text = userText, footer = "刚刚发送")
        }
        if (reasoning.isNotBlank()) {
            ReasoningCard(
                reasoning = reasoning,
                streaming = sending && answer.isBlank(),
                stateKey = "live-reasoning",
            )
        }
        if (answer.isNotBlank()) {
            AssistantBubble(
                text = answer,
                reasoning = "",
                stateKey = "live-answer",
                footer = "",
                streaming = sending,
            )
        } else if (sending && reasoning.isBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(0.9f),
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier.size(UiSpacing.small),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primary,
                ) {}
                Text(
                    "等待首个响应…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

private fun messageFooter(message: StoredChatMessage): String {
    val state = when (message.state) {
        "RUNNING" -> "进行中（不重复发送）"
        "FAILED" -> "失败（不进入成功上下文）"
        "INTERRUPTED" -> "中断 / 结果未知"
        "LEGACY" -> "旧版存档"
        else -> ""
    }
    return listOf(chatDate(message.ts), message.engine, state)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}
