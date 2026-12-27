package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cc.fplj.magpiemobile.core.KeyLimit
import cc.fplj.magpiemobile.core.RegisteredGatewayKey
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.delay

internal fun matchingClientKeys(keys: List<RegisteredGatewayKey>, query: String): List<RegisteredGatewayKey> {
    val term = query.trim()
    if (term.isEmpty()) return keys
    return keys.filter { item ->
        item.name.contains(term, true) || item.id.contains(term, true) ||
            item.models.any { it.contains(term, true) } || item.aliases.any { (alias, target) ->
                alias.contains(term, true) || target.contains(term, true)
            }
    }
}

@Composable
internal fun GatewayKeysCard(
    clientReady: Boolean,
    viewModel: GatewayKeysViewModel,
    keysState: GatewayKeysUiState,
) {
    val session = keysState.session
    if (!clientReady || session == null) {
        SectionCard("客户端密钥") {
            Text(
                if (clientReady) "正在确认本机网关会话…" else "请启动网关并完成连接，再为不同应用签发和管理密钥。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }
    val clipboard = rememberSensitiveClipboardManager()
    var notice by remember(session) { mutableStateOf("") }
    var newKeyName by remember(session) { mutableStateOf("") }
    var editingKey by remember(session) { mutableStateOf<RegisteredGatewayKey?>(null) }
    var search by remember(session) { mutableStateOf("") }
    var lastCopiedId by remember(session) { mutableStateOf<String?>(null) }
    val canWrite = !keysState.loading && !keysState.needsRefresh
    val displayed = remember(keysState.keys, search) { matchingClientKeys(keysState.keys, search) }
    fun copyKeyText(secret: String, name: String) {
        notice = try {
            clipboard.setText(AnnotatedString(secret))
            "已复制「$name」的密钥。"
        } catch (_: Exception) { "写入剪贴板失败，请重新复制。" }
    }
    val feedbackMessage = notice.ifBlank { keysState.notice }
    SectionCard("新增客户端密钥") {
        Text("为不同应用分别签发密钥，便于单独管理权限。生成后自动复制到剪贴板。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = newKeyName, onValueChange = { newKeyName = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), enabled = !keysState.loading,
            placeholder = { Text("例如 Chatbox 或 Termux") }, label = { Text("客户端名称") },
        )
        Button(
            enabled = newKeyName.isNotBlank() && canWrite,
            modifier = Modifier.heightIn(min = UiSpacing.touch),
            onClick = {
                notice = ""
                lastCopiedId = null
                viewModel.createKey(newKeyName.trim(), expectedSession = session) { created ->
                    copyKeyText(created.secret, created.name)
                    newKeyName = ""
                    search = ""
                }
            },
        ) {
            AppIcon(AppSymbol.ADD)
            Spacer(Modifier.width(UiSpacing.tiny))
            Text("生成 Key")
        }
        keysState.newlyCreatedKey?.let { created ->
            key(session, created.id) { CreatedClientKey(created, viewModel::dismissNewKeyDialog) }
        }
        if (keysState.error.isNotEmpty()) {
            Text(keysState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (feedbackMessage.isNotEmpty() && (lastCopiedId == null || displayed.none { it.id == lastCopiedId })) {
            Text(feedbackMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    ContentCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("已登记 · ${keysState.keys.size}", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() })
            AppIconButton(enabled = !keysState.loading, onClick = { notice = ""; viewModel.refresh() }) {
                AppIcon(AppSymbol.REFRESH, description = "刷新列表")
            }
        }
        if (keysState.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (keysState.keys.size > 4 || search.isNotEmpty()) {
            ListSearchField(search, { search = it }, "搜索名称、ID、模型或别名")
        }
        if (displayed.isEmpty() && !keysState.loading) {
            Text(if (search.isNotBlank()) "没有匹配的客户端密钥。" else "暂无已登记密钥。",
                style = MaterialTheme.typography.bodySmall)
        }
        displayed.forEach { item ->
            ClientKeyRow(
                item, canCopy = !keysState.loading,
                canWrite = canWrite && !item.off && !item.readOnly,
                onCopy = {
                    notice = ""
                    lastCopiedId = item.id
                    viewModel.copyKey(item.id, expectedSession = session) { copyKeyText(it, item.name) }
                },
                onEdit = { notice = ""; lastCopiedId = null; editingKey = item },
            )
            if (lastCopiedId == item.id && feedbackMessage.isNotEmpty()) {
                Text(feedbackMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
    }
    editingKey?.let { item ->
        KeyRestrictionsDialog(key = item, viewModel = viewModel, keysState = keysState, onDismiss = { editingKey = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreatedClientKey(created: RegisteredGatewayKey, onDismiss: () -> Unit) {
    var revealed by remember(created) { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (revealed) {
            revealed = false
            onDismiss()
        }
    }
    LaunchedEffect(revealed) {
        if (revealed) {
            delay(15_000)
            revealed = false
            onDismiss()
        }
    }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(UiSpacing.inset), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
            Text("新密钥生成成功！", style = MaterialTheme.typography.titleSmall)
            Text(created.name, style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                TextButton(onClick = { revealed = true }) { Text("查看 15 秒") }
                TextButton(onClick = onDismiss) { Text("知道了") }
            }
        }
    }
    if (revealed) {
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { revealed = false },
            title = { Text("客户端密钥") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                    Text(created.secret, style = MaterialTheme.typography.bodyLarge)
                    Text("15 秒后或离开应用时自动隐藏。", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { revealed = false }) { Text("隐藏密钥") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClientKeyRow(
    item: RegisteredGatewayKey, canCopy: Boolean, canWrite: Boolean, onCopy: () -> Unit, onEdit: () -> Unit,
) {
    val metadata = buildList {
        add("ID " + item.id.take(12) + if (item.id.length > 12) "…" else "")
        if (item.readOnly) add("只读")
        if (item.off) add("已停用")
        item.expires?.takeIf { it.isNotBlank() }?.let { add("到期 $it") }
        if (item.maxConcurrency > 0) add("并发上限 ${item.maxConcurrency}")
        if (item.serviceTier.isNotBlank()) add(item.serviceTier)
    }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(UiSpacing.inset), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
            Text(item.name, style = MaterialTheme.typography.titleMedium)
            Text(metadata.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            item.limit?.let { Text(limitSummary(it), style = MaterialTheme.typography.labelSmall) }
            if (item.moreLimits.isNotEmpty()) Text("另有 ${item.moreLimits.size} 个额度窗口", style = MaterialTheme.typography.labelSmall)
            if (item.models.isNotEmpty()) Text("允许模型 · " + item.models.joinToString(", "),
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            if (item.aliases.isNotEmpty()) Text("${item.aliases.size} 个模型别名", style = MaterialTheme.typography.labelSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                OutlinedButton(enabled = !item.off && canCopy, onClick = onCopy) { Text("复制 Key") }
                TextButton(enabled = !item.off && canWrite, onClick = onEdit) { Text("限制") }
            }
        }
    }
}


/** Never submit just the valid subset of an edited alias map. */
internal fun parseClientAliases(text: String): Map<String, String>? {
    val result = linkedMapOf<String, String>()
    for (line in text.lineSequence()) {
        if (line.isBlank()) continue
        val separator = line.indexOf('=')
        if (separator <= 0) return null
        val alias = line.substring(0, separator).trim()
        val target = line.substring(separator + 1).trim()
        if (alias.isEmpty() || target.isEmpty() || alias in result) return null
        result[alias] = target
    }
    return result
}

@Composable
private fun KeyRestrictionsDialog(
    key: RegisteredGatewayKey,
    viewModel: GatewayKeysViewModel,
    keysState: GatewayKeysUiState,
    onDismiss: () -> Unit,
) {
    var modelsText by remember { mutableStateOf(key.models.joinToString(", ")) }
    var aliasesText by remember { mutableStateOf(key.aliases.entries.joinToString("\n") { it.key + "=" + it.value }) }
    var tierText by remember { mutableStateOf(key.serviceTier) }
    val parsedAliases = remember(aliasesText) { parseClientAliases(aliasesText) }
    var updating by remember(keysState.session, key.id) { mutableStateOf(false) }
    LaunchedEffect(keysState.loading, keysState.needsRefresh, keysState.error) {
        if (!keysState.loading) updating = false
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(enabled = !updating && !keysState.loading && !keysState.needsRefresh && parsedAliases != null, onClick = {
                updating = true
                val models = modelsText.split(',', '，', ' ', '\n', '\t', '\r').map { it.trim() }.filter { it.isNotBlank() }.distinct()
                val aliases = parsedAliases ?: return@Button
                viewModel.updateKeyRestrictions(key.id, models, aliases, tierText.trim(),
                    expectedSession = keysState.session, onDone = onDismiss)
            }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(enabled = !updating, onClick = onDismiss) { Text("取消") } },
        title = { Text("编辑密钥限制 · " + key.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                if (keysState.error.isNotEmpty()) {
                    Text(keysState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (keysState.needsRefresh) {
                    TextButton(enabled = !keysState.loading, onClick = { onDismiss(); viewModel.refresh() }) { Text("刷新列表核对") }
                }
                OutlinedTextField(
                    enabled = !updating && !keysState.loading && !keysState.needsRefresh,
                    value = modelsText,
                    onValueChange = { modelsText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("允许的模型") },
                    supportingText = { Text("用逗号或换行分隔，留空保留原设置。") },
                )
                OutlinedTextField(
                    enabled = !updating && !keysState.loading && !keysState.needsRefresh,
                    value = aliasesText,
                    onValueChange = { aliasesText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text("模型别名") },
                    isError = parsedAliases == null,
                    supportingText = {
                        Text(if (parsedAliases == null) "请检查格式，每个别名只可填写一次。"
                            else "每行填写 名称=提供商/模型，留空保留原设置。")
                    },
                )
                OutlinedTextField(
                    enabled = !updating && !keysState.loading && !keysState.needsRefresh,
                    value = tierText,
                    onValueChange = { tierText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("服务档") },
                    supportingText = { Text("standard / priority / ultrafast，留空跟随请求。") },
                )
            }
        },
    )
}

private fun limitSummary(l: KeyLimit): String {
    val cap = when {
        l.tokens > 0 -> l.tokens.toString() + " tokens"
        l.cost > 0 -> "$ " + l.cost
        else -> "不限"
    }
    val cycle = if (l.days > 0) "×" + l.days + "d" else if (l.hours > 0) "×" + l.hours + "h" else ""
    return "额度窗口：" + l.period.ifBlank { "周期" } + cycle + " · 上限 " + cap
}
