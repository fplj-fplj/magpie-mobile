package cc.fplj.magpiemobile

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cc.fplj.magpiemobile.core.CatalogModel
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.delay

@Composable
internal fun ModelCatalogCard(
    shell: AppShellState,
    ready: Boolean,
    idle: Boolean,
    refresh: () -> Unit,
    onSelect: (String, ProviderSessionKey) -> Unit,
) {
    val session = shell.catalogSession?.takeIf { ready && shell.catalogValid && !shell.loadingModels }
    var picker by remember(session, idle) { mutableStateOf(false) }
    val selected = shell.models.firstOrNull { it.id == shell.selectedModel }
    ContentCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("聊天模型", modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            IconButton(
                enabled = ready && idle && !shell.loadingModels,
                onClick = refresh,
            ) { AppIcon(AppSymbol.REFRESH, description = "刷新模型列表") }
        }
        if (shell.loadingModels && ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (session != null && shell.models.isNotEmpty()) {
            ModelSelectionField(
                displayName = selected?.displayName?.takeIf { it.isNotBlank() } ?: selected?.id ?: "选择模型",
                supportingText = "可用 ${shell.models.size} 个 · 点击切换",
                onClick = { picker = true },
                enabled = idle, modifier = Modifier.testTag("catalog-model-selector"),
            )
            if (selected == null && shell.modelsNotice.isNotBlank()) {
                Text(shell.modelsNotice, style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Text(if (ready) shell.modelsNotice else "连接网关后可选择聊天模型。",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (picker && idle && session != null && shell.models.isNotEmpty()) {
        ModelSelectionSheet(
            visible = true,
            groups = remember(shell.models) { modelPickerGroupsFromCatalog(shell.models) },
            selectedIds = setOfNotNull(selected?.id), singleSelect = true,
            onDismissRequest = { picker = false },
            onSelectionChange = { ids -> ids.singleOrNull()?.let { onSelect(it, session) } },
        )
    }
}

/** Only local metadata from the core. Reference entries never become chat targets. */
internal fun filterReferenceModels(
    models: List<CatalogModel>,
    query: String,
    imagesOnly: Boolean,
): List<CatalogModel> {
    val term = query.trim()
    return models.filter { model ->
        (!imagesOnly || model.images) && (term.isEmpty() || model.id.contains(term, true) ||
            model.name.contains(term, true) || model.maker.contains(term, true))
    }
}

@Composable
internal fun ReferenceCatalogCard(ready: Boolean, state: UsageUiState, onLoad: () -> Unit) {
    var open by remember(ready) { mutableStateOf(false) }
    SectionCard("模型参考目录") {
        Text(
            "查询本机已同步的 models.dev 资料。可用模型以网关连接为准。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            enabled = ready,
            onClick = {
                open = true
                if (!state.catalogLoaded && !state.catalogLoading) onLoad()
            },
            modifier = Modifier.heightIn(min = UiSpacing.touch),
        ) {
            AppIcon(AppSymbol.SEARCH)
            Spacer(Modifier.width(UiSpacing.small))
            Text(if (ready && state.catalogLoaded) "浏览 ${state.catalog.size} 个模型" else "浏览参考目录")
        }
    }
    if (ready) MotionDialog(
        visible = open,
        onDismissRequest = { open = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.imePadding().padding(horizontal = UiSpacing.inset, vertical = UiSpacing.small)
                .widthIn(max = UiSpacing.proseWidth).heightIn(max = 720.dp).fillMaxWidth().fillMaxHeight(0.95f),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            ReferenceModelList(state, onLoad, onClose = { open = false })
        }
    }
}

@Composable
private fun ReferenceModelList(state: UsageUiState, onLoad: () -> Unit, onClose: () -> Unit) {
    var search by remember { mutableStateOf("") }
    var imagesOnly by remember { mutableStateOf(false) }
    val models = remember(state.catalog, search, imagesOnly) { filterReferenceModels(state.catalog, search, imagesOnly) }
    val list = rememberLazyListState()
    LaunchedEffect(search, imagesOnly) { list.requestScrollToItem(0) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(UiSpacing.inset)) {
        val compact = maxHeight < 256.dp
        Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            if (!compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("参考目录", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onLoad, enabled = !state.catalogLoading) {
                    AppIcon(AppSymbol.REFRESH, description = "重新读取参考目录")
                }
                IconButton(onClick = onClose) { AppIcon(AppSymbol.CLOSE, description = "关闭参考目录") }
            }
            ListSearchField(search, { search = it }, "搜索模型、ID 或厂商", Modifier.testTag("reference-search"))
            if (state.catalogLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("reference-list"),
                state = list, verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
            ) {
                if (compact) item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onLoad, enabled = !state.catalogLoading) { Text("刷新") }
                        TextButton(onClick = onClose) { Text("关闭") }
                    }
                }
                if (state.catalogError) item {
                    Text(
                        if (state.catalogLoaded) "刷新失败，仍显示上次读取的资料。" else "读取失败，请刷新重试。",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (state.catalog.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = imagesOnly, onClick = { imagesOnly = !imagesOnly },
                            label = { Text("支持图片") }, modifier = Modifier.heightIn(min = UiSpacing.touch),
                        )
                        Spacer(Modifier.width(UiSpacing.inset))
                        Text("${models.size} 个模型", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (models.isEmpty() && state.catalogLoaded && !state.catalogLoading) item {
                    Text(if (state.catalog.isEmpty()) "本机暂无已同步的模型资料。" else "未找到匹配项，请调整关键词或筛选条件。")
                }
                items(models) { model -> ReferenceModelRow(model) }
            }
        }
    }
}

@Composable
private fun ReferenceModelRow(model: CatalogModel) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember(model.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) { delay(1600); copied = false }
    }
    val detail = buildList {
        if (model.maker.isNotBlank()) add(model.maker)
        if (model.context > 0) add("上下文 ${model.context}")
        if (model.output > 0) add("输出 ${model.output}")
        if (model.images) add("支持图片输入")
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(UiSpacing.inset), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                Text(model.name.ifBlank { model.id }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (model.name.isNotBlank() && model.name != model.id) Text(model.id, style = MaterialTheme.typography.bodySmall)
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = {
                try {
                    clipboard.setText(AnnotatedString(model.id))
                    copied = true
                } catch (_: Exception) {
                    Toast.makeText(context, "无法复制模型 ID。", Toast.LENGTH_SHORT).show()
                }
            }) {
                AppIcon(if (copied) AppSymbol.CHECK else AppSymbol.COPY,
                    description = if (copied) "已复制模型 ID" else "复制模型 ID ${model.id}")
            }
        }
    }
}
