package cc.fplj.magpiemobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.data.STOPPED_BY_USER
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
    gatewayConnected: Boolean = canConnect,
    loadingCatalog: Boolean = false,
    onRefreshCatalog: () -> Unit = {},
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

    val canChooseModel = canConnect && catalogSession != null && modelIds.isNotEmpty() &&
        idle && state.selected?.legacy != true
    fun showModels() {
        if (!canChooseModel) return
        modelSheetSession = catalogSession
        modelSheet = true
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("chat-panel")
            .semantics { testTagsAsResourceId = true },
        color = androidx.compose.ui.graphics.Color.Transparent,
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
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        state.selected?.title ?: "新的对话",
                        modifier = Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    AppIconButton(enabled = !state.busy && !state.sending, onClick = viewModel::refresh) {
                        AppIcon(AppSymbol.REFRESH, description = "重读记录")
                    }
                    AppIconButton(
                        enabled = idle, modifier = Modifier.testTag("chat-history"),
                        onClick = { historyOpen = true },
                    ) { AppIcon(AppSymbol.HISTORY, description = "历史会话") }
                    AppIconButton(
                        enabled = idle && !providerBusy,
                        onClick = viewModel::newConversation,
                        modifier = Modifier.testTag("chat-new-conversation"),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) { AppIcon(AppSymbol.ADD, description = "新会话") }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModelSelectionField(
                    displayName = when {
                        loadingCatalog -> "正在读取模型…"
                        !canConnect -> "等待模型连接"
                        modelIds.isEmpty() -> "暂无可用模型"
                        else -> selectedEntry?.displayName ?: "选择模型"
                    },
                    enabled = canChooseModel,
                    modifier = Modifier.weight(1f).testTag("chat-model-selector").semantics {
                        testTagsAsResourceId = true
                    },
                    compact = true,
                    onClick = ::showModels,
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

            if (!compactChrome && (state.viewingOlderMessages || state.olderMessages)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                ) {
                    if (state.olderMessages) {
                        TextButton(enabled = idle, onClick = viewModel::olderMessages) { Text("更早 50 条") }
                    }
                    if (state.viewingOlderMessages) {
                        TextButton(enabled = idle, onClick = viewModel::refresh) { Text("回最新消息") }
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
                ChatMessageTimeline(
                    state, compactChrome, Modifier.weight(1f),
                    onReuse = if (idle && state.selected?.legacy == false && !state.contextBlocked)
                        viewModel::reusePrompt else null,
                )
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
                        hasSelectedModel = selectedEntry != null,
                        hasModels = modelIds.isNotEmpty(),
                        showSuggestions = !compactChrome && state.draft.isEmpty(),
                        gatewayConnected = gatewayConnected,
                        loadingCatalog = loadingCatalog,
                        onChooseModel = ::showModels,
                        onRefreshCatalog = onRefreshCatalog,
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
            if (!canConnect && !compactChrome && state.messages.isNotEmpty()) {
                Text(
                    "连接网关并选择可用模型后即可发送。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.notice.isNotBlank()) {
                Text(
                    state.notice,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = 2.dp,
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
                        maxLines = if (compactChrome) 3 else 5,
                        placeholder = { Text("写下你的问题…") },
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            disabledBorderColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    )
                    ChatComposerAction(
                        reply = state.reply,
                        canSend = idle && canConnect && catalogSession != null && !providerBusy &&
                            state.selected?.legacy == false && !state.contextBlocked &&
                            state.draft.isNotBlank() && selectedModel in modelIds,
                        onSend = { onSend(selectedModel, catalogSession) },
                        onStop = viewModel::stopReply,
                    )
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
    SessionHistoryDialog(
        state = state,
        idle = idle,
        onDismiss = { historyOpen = false },
        viewModel = viewModel,
        visible = historyOpen,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ChatComposerAction(
    reply: ChatReplyStatus?,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val phase = reply?.phase
    val busy = phase == ChatReplyPhase.STOPPING || phase == ChatReplyPhase.FINISHING
    val description = when (phase) {
        ChatReplyPhase.RECEIVING -> "停止接收回复"
        ChatReplyPhase.STOPPING -> "正在停止接收"
        ChatReplyPhase.FINISHING -> "正在结束本轮"
        null -> "发送消息"
    }
    // Do not carry a touch that began on Stop into Send when the reply completes.
    key(reply?.id) {
        val interactions = remember { MutableInteractionSource() }
        Button(
            interactionSource = interactions,
            enabled = if (reply == null) canSend else !busy,
            modifier = Modifier
                .size(UiSpacing.touch)
                .testTag(if (reply == null) "chat-send" else "chat-stop-reply")
                .semantics { testTagsAsResourceId = true },
            contentPadding = PaddingValues(0.dp),
            shape = MaterialTheme.shapes.medium,
            colors = if (reply == null) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
                containerColor = colors.errorContainer,
                contentColor = colors.onErrorContainer,
            ),
            onClick = { if (reply == null) onSend() else onStop(reply.id) },
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(UiSpacing.medium).semantics { contentDescription = description },
                    color = colors.primary,
                    strokeWidth = 2.dp,
                )
            } else {
                PressFeedback(interactions) {
                    AppIcon(if (reply == null) AppSymbol.SEND else AppSymbol.STOP, description = description)
                }
            }
        }
    }
}

@Composable
internal fun ChatMessageTimeline(
    state: ChatUiState,
    compact: Boolean,
    modifier: Modifier = Modifier,
    scrollState: LazyListState = rememberLazyListState(),
    onReuse: ((Long) -> Unit)? = null,
) {
    var followLatest by rememberSaveable(state.selected?.id) { mutableStateOf(true) }
    var wasViewingOlder by rememberSaveable(state.selected?.id) {
        mutableStateOf(state.viewingOlderMessages)
    }
    val dragged by scrollState.interactionSource.collectIsDraggedAsState()
    val canScrollForward by remember(scrollState) { derivedStateOf { scrollState.canScrollForward } }
    val liveVisible = state.sending || state.partial.isNotEmpty() || state.partialReasoning.isNotEmpty()
    // Host the reader outside lazy items. Opening a dialog can dismiss the IME and remeasure the list.
    var reading by remember(state.selected?.id) { mutableStateOf<String?>(null) }
    var readingScale by rememberSaveable { mutableIntStateOf(100) }

    LaunchedEffect(scrollState, state.location) {
        val id = state.location?.messageId ?: return@LaunchedEffect
        val index = state.messages.indexOfFirst { it.id == id }
        if (index >= 0) scrollState.requestScrollToItem(index)
    }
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
            if (position.count == 0 ||
                (position.lastVisibleIndex == position.count - 1 && position.overflow <= 0)
            ) return@collect
            // A snapshot can arrive while LazyColumn is measuring (notably as the
            // keyboard opens). Never force another measurement inside that pass.
            withFrameNanos { }
            if (!followLatest || dragged || scrollState.isScrollInProgress) return@collect
            val layout = scrollState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull() ?: return@collect
            if (last.index != layout.totalItemsCount - 1) {
                scrollState.requestScrollToItem(layout.totalItemsCount - 1)
            } else {
                val overflow = last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset
                if (overflow > 0) scrollState.scrollBy(overflow.toFloat())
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
            items(state.messages, key = { it.id }) { message ->
                if (message.id == state.location?.messageId) {
                    Row(
                        Modifier.padding(bottom = UiSpacing.small).testTag("history-located"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                    ) {
                        AppIcon(AppSymbol.SEARCH)
                        Text("匹配的消息", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge)
                        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(Modifier.testTag("chat-message:${message.id}")) {
                    ChatMessageBubble(message, onReuse, onRead = { reading = it })
                }
            }
            if (liveVisible) {
                item(key = "live-current-turn") {
                    LiveAssistantTurn(
                        userText = state.draft.takeIf { state.sending },
                        reasoning = state.partialReasoning,
                        answer = state.partial,
                        sending = state.sending,
                        phase = state.reply?.phase,
                        onRead = { reading = it },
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
    ReplyReadingDialog(
        source = reading,
        scale = readingScale,
        onScale = { readingScale = it },
        onClose = { reading = null },
    )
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
    hasModels: Boolean = true,
    gatewayConnected: Boolean = canConnect,
    loadingCatalog: Boolean = false,
    onChooseModel: () -> Unit = {},
    onRefreshCatalog: () -> Unit = {},
    onOpenProviders: () -> Unit,
) {
    val ready = canConnect && hasModels && hasSelectedModel
    Column(
        modifier = Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(UiSpacing.small),
        verticalArrangement = Arrangement.spacedBy(UiSpacing.inset),
    ) {
        Text(
            when {
                !gatewayConnected -> "先连接你的模型服务"
                loadingCatalog -> "正在读取模型目录…"
                !canConnect -> "模型目录未确认"
                !hasModels -> "还没有可用模型"
                !hasSelectedModel -> "选择一个模型开始对话"
                else -> "想聊些什么？"
            },
            style = if (showSuggestions) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            when {
                !gatewayConnected -> "启动网关后即可使用模型。离线时也可以查阅本机会话。"
                loadingCatalog -> "可以先写下问题，等目录就绪再发送。"
                !canConnect -> "请重新读取当前连接的模型目录。"
                !hasModels -> "添加一个提供商，或为现有连接启用模型。"
                !hasSelectedModel -> "从当前网关的可用模型中选择一个。"
                showSuggestions -> "点选一个起点，再补充你的内容。"
                else -> "写好后，点发送开始对话。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ready && showSuggestions) {
            val prompts = listOf(
                AppSymbol.MODELS to "把这段文字总结成要点",
                AppSymbol.CHAT to "用简单的话解释一个复杂概念",
                AppSymbol.EDIT to "帮我起草一封邮件",
            )
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(UiSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column {
                    prompts.forEachIndexed { index, (symbol, prompt) ->
                        if (index > 0) HorizontalDivider(
                            Modifier.padding(horizontal = UiSpacing.medium),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                        Surface(
                            onClick = { onSuggestionSelected(prompt) },
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().testTag("chat-suggestion-$index"),
                        ) {
                            Row(
                                Modifier.heightIn(min = UiSpacing.touch)
                                    .padding(horizontal = UiSpacing.inset, vertical = UiSpacing.small),
                                horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppIcon(symbol)
                                Text(prompt, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                AppIcon(AppSymbol.NEXT, modifier = Modifier.size(UiSpacing.medium))
                            }
                        }
                    }
                }
            }
        } else if (!ready && !loadingCatalog) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                when {
                    !gatewayConnected -> Button(onClick = onOpenGateway) { Text("网关管理") }
                    !canConnect -> Button(onClick = onRefreshCatalog) { Text("刷新目录") }
                    !hasModels -> Button(onClick = onOpenProviders) { Text("配置提供商") }
                    else -> Button(onClick = onChooseModel) { Text("选择模型") }
                }
                if (!canConnect || hasModels) TextButton(onClick = onOpenProviders) { Text("模型提供商") }
            }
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
        AppIconButton(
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
private fun ChatMessageBubble(message: StoredChatMessage, onReuse: ((Long) -> Unit)?, onRead: (String) -> Unit) {
    when (message.role) {
        "user" -> UserBubble(
            text = message.text, footer = messageFooter(message),
            onReuse = onReuse?.let { reuse -> { reuse(message.id) } },
        )
        "assistant" -> AssistantBubble(
            text = message.text,
            reasoning = message.reasoning,
            stateKey = "message-${message.id}",
            footer = messageFooter(message),
            onRead = onRead,
        )
        else -> StatusBubble(message)
    }
}

@Composable
private fun UserBubble(text: String, footer: String, onReuse: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            modifier = Modifier.widthIn(max = UiSpacing.proseWidth).fillMaxWidth(0.88f),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                topStart = UiSpacing.card, topEnd = UiSpacing.small,
                bottomStart = UiSpacing.card, bottomEnd = UiSpacing.card,
            ),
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
                MessageFooter(footer, text, onReuse)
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
    onRead: (String) -> Unit,
    streaming: Boolean = false,
    preview: Boolean = false,
    format: Boolean = true,
) {
    val readAction: (() -> Unit)? = if (format && text.isNotBlank()) ({ onRead(text) }) else null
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
                AssistantReplyReader(
                    title = when {
                        streaming -> "Magpie · 正在回答"
                        preview -> "Magpie · 回复预览"
                        else -> "Magpie"
                    },
                    source = text,
                    format = format,
                    streaming = streaming,
                    onRead = readAction?.takeIf { text.length >= 400 || text.count { ch -> ch == '\n' } >= 12 },
                )
                if (footer.isNotBlank()) {
                    MessageFooter(footer, text, onRead = readAction)
                }
            }
        }
    }
}

@Composable
private fun MessageFooter(
    footer: String,
    text: String,
    onReuse: (() -> Unit)? = null,
    onRead: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(footer, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        if (onReuse != null) {
            AppIconButton(onClick = onReuse) {
                AppIcon(AppSymbol.EDIT, description = "追加到草稿")
            }
        }
        if (onRead != null) {
            TextButton(onClick = onRead, modifier = Modifier.testTag("chat-read-reply")) {
                AppIcon(AppSymbol.BOOK)
                Text("专注阅读", Modifier.padding(start = UiSpacing.tiny), style = MaterialTheme.typography.labelMedium)
            }
        }
        ChatCopyButton(text, "复制正文", "已复制正文", Modifier.testTag("chat-copy-message"))
    }
}

@Composable
private fun StatusBubble(message: StoredChatMessage) {
    if (message.role == "error" && message.text == STOPPED_BY_USER) {
        Text(
            "已停止接收 · 本轮不会加入后续对话",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("chat-stopped"),
        )
        return
    }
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
    phase: ChatReplyPhase?,
    onRead: (String) -> Unit,
) {
    val receiving = sending && (phase == null || phase == ChatReplyPhase.RECEIVING)
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.card)) {
        if (!userText.isNullOrBlank()) {
            UserBubble(text = userText, footer = "刚刚发送")
        }
        if (reasoning.isNotBlank()) {
            ReasoningCard(
                reasoning = reasoning,
                streaming = receiving && answer.isBlank(),
                stateKey = "live-reasoning",
            )
        }
        if (answer.isNotBlank()) {
            AssistantBubble(
                text = answer,
                reasoning = "",
                stateKey = "live-answer",
                footer = if (sending) "" else "未保存 · 可复制正文",
                streaming = receiving,
                preview = !receiving,
                format = !sending,
                onRead = onRead,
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
                    when (phase) {
                        ChatReplyPhase.STOPPING -> "正在停止接收…"
                        ChatReplyPhase.FINISHING -> "正在结束本轮…"
                        else -> "等待首个响应…"
                    },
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
        "FAILED" -> if (message.role == "user") "本轮未完成" else "未加入后续对话"
        "INTERRUPTED" -> "中断 / 结果未知"
        "LEGACY" -> "旧版存档"
        else -> ""
    }
    return listOf(chatDate(message.ts), message.engine, state)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}
