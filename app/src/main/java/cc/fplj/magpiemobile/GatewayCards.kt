package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.core.GatewayEngineController
import cc.fplj.magpiemobile.core.KeyLimit
import cc.fplj.magpiemobile.core.RegisteredGatewayKey
import cc.fplj.magpiemobile.core.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val GATEWAY_BASE_URL = "http://127.0.0.1:3425/v1"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GatewayEndpointCard(
    running: Boolean,
    clientReady: Boolean,
    maskedGatewayKey: String?,
    defaultModel: String,
    expectedSession: ProviderSessionKey? = null,
    copyGatewayKeyIfCurrent: (ProviderSessionKey, (String) -> Unit) -> Boolean =
        NativeCoreSession::copyGatewayKeyIfCurrent,
) {
    val clipboard = LocalClipboardManager.current
    val sensitiveClipboard = rememberSensitiveClipboardManager()
    var notice by remember(expectedSession, clientReady) { mutableStateOf("") }
    ContentCard {
            Text("网关接入与本地端点", style = MaterialTheme.typography.titleMedium)
            Text(
                if (running) "网关正在运行，监听地址：$GATEWAY_BASE_URL"
                else "网关未运行；启动后将在 $GATEWAY_BASE_URL 提供本地标准服务。",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "协议：兼容 OpenAI API 标准规范（/v1/chat/completions 与 /v1/models）。手机本地其他 AI 客户端（如 Chatbox、NextChat、OpenCat 等）配置此 Base URL 即可直接通过本网关调用。",
                style = MaterialTheme.typography.bodySmall
            )
            if (running) {
                if (clientReady && expectedSession != null && maskedGatewayKey != null) {
                    Text("当前内置客户端 Key：$maskedGatewayKey (有效已就绪)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                } else {
                    Text("核心安全连接验证中，正在核对客户端密钥…", style = MaterialTheme.typography.labelSmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        clipboard.setText(AnnotatedString(GATEWAY_BASE_URL))
                        notice = "已复制网关 Base URL：$GATEWAY_BASE_URL"
                    }) {
                        Text("复制 Base URL")
                    }
                    OutlinedButton(
                        enabled = clientReady && expectedSession != null,
                        onClick = {
                            val session = expectedSession ?: return@OutlinedButton
                            val copied = copyGatewayKeyIfCurrent(session) { key ->
                                sensitiveClipboard.setText(AnnotatedString(key))
                            }
                            notice = if (copied) "已复制当前网关 API Key 到剪贴板，可粘贴至第三方应用"
                            else "核心连接已变化，请重试"
                        }
                    ) {
                        Text("复制 API Key")
                    }
                    OutlinedButton(
                        enabled = clientReady && expectedSession != null,
                        onClick = {
                            val session = expectedSession ?: return@OutlinedButton
                            val copied = copyGatewayKeyIfCurrent(session) { key ->
                                val model = defaultModel.ifBlank { "default" }
                                val curlCmd = """curl -X POST $GATEWAY_BASE_URL/chat/completions -H "Content-Type: application/json" -H "Authorization: Bearer $key" -d '{"model":"$model","messages":[{"role":"user","content":"Hello"}]}'"""
                                sensitiveClipboard.setText(AnnotatedString(curlCmd))
                            }
                            notice = if (copied) "已复制测试 cURL（内嵌有效网关 Key），终端粘贴回车即可测试"
                            else "核心连接已变化，请重试"
                        }
                    ) {
                        Text("复制测试 cURL")
                    }
                }
            }
            if (notice.isNotEmpty()) {
                Text(notice, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
            }
    }
}


@Composable
internal fun GatewayKeysCard(
    clientReady: Boolean,
    viewModel: GatewayKeysViewModel,
    keysState: GatewayKeysUiState,
) {
    val clipboard = rememberSensitiveClipboardManager()
    var notice by remember(keysState.session, clientReady) { mutableStateOf("") }
    var newKeyName by remember(keysState.session, clientReady) { mutableStateOf("") }
    var editingKey by remember(keysState.session, clientReady) { mutableStateOf<RegisteredGatewayKey?>(null) }

    ContentCard {
            Text("网关密钥管理 (Caller Keys)", style = MaterialTheme.typography.titleMedium)
            Text(
                "所有访问网关的客户端均需有效密钥鉴权。您可在此为不同外部应用（如 Chatbox、NextChat、OpenCat 或自动化脚本）查看、复制或签发专属客户端密钥。",
                style = MaterialTheme.typography.bodySmall
            )

            if (!clientReady) {
                Text("请先启动网关并完成核心安全连接；就绪后可管理与新增密钥。", style = MaterialTheme.typography.bodySmall)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("已登记密钥 (" + keysState.keys.size + ")", style = MaterialTheme.typography.titleSmall)
                    TextButton(enabled = !keysState.loading, onClick = viewModel::refresh) {
                        Text(if (keysState.loading) "刷新中…" else "刷新列表")
                    }
                }

                if (keysState.keys.isEmpty() && !keysState.loading) {
                    Text("暂无其他密钥记录。", style = MaterialTheme.typography.bodySmall)
                } else {
                    keysState.keys.forEach { key ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(key.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "ID: " + key.id.take(12) + "…" + (if (key.readOnly) " · 只读" else "") + (if (key.off) " · 已停用" else ""),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    key.limit?.let { l ->
                                        Text(limitSummary(l), style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (key.moreLimits.isNotEmpty()) {
                                        Text("另有 " + key.moreLimits.size + " 个额度窗口", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (key.models.isNotEmpty()) {
                                        Text("模型白名单：" + key.models.joinToString(", ").take(56) + if (key.models.joinToString().length > 56) "…" else "", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (key.aliases.isNotEmpty()) {
                                        Text("模型别名：" + key.aliases.size + " 项", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (key.serviceTier.isNotBlank()) {
                                        Text("服务档：" + key.serviceTier, style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (key.maxConcurrency > 0) {
                                        Text("并发上限：" + key.maxConcurrency, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    OutlinedButton(
                                        enabled = !key.off && !keysState.loading,
                                        onClick = {
                                            viewModel.copyKey(key.id, expectedSession = keysState.session) { secret ->
                                                clipboard.setText(AnnotatedString(secret))
                                                notice = "已复制密钥 [" + key.name + "] 到剪贴板"
                                            }
                                        }
                                    ) {
                                        Text("复制 Key")
                                    }
                                    TextButton(
                                        enabled = !key.off && !keysState.loading && !keysState.needsRefresh,
                                        onClick = { editingKey = key }
                                    ) {
                                        Text("限制")
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                Text("新增客户端专用密钥", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newKeyName,
                        onValueChange = { newKeyName = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("例如：Chatbox 或 Termux") },
                        label = { Text("客户端名称") }
                    )
                    Button(
                        enabled = newKeyName.isNotBlank() && !keysState.loading && !keysState.needsRefresh,
                        onClick = {
                            val nameToCreate = newKeyName.trim()
                            viewModel.createKey(nameToCreate, expectedSession = keysState.session) { created ->
                                clipboard.setText(AnnotatedString(created.secret))
                                notice = "成功生成并复制新密钥 [" + created.name + "]"
                                newKeyName = ""
                            }
                        }
                    ) {
                        Text("生成 Key")
                    }
                }

                if (keysState.newlyCreatedKey != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("新密钥生成成功！", style = MaterialTheme.typography.titleSmall)
                            Text("名称：" + keysState.newlyCreatedKey.name, style = MaterialTheme.typography.bodySmall)
                            Text("密钥（已复制）：" + keysState.newlyCreatedKey.secret, style = MaterialTheme.typography.labelMedium)
                            Text("请及时粘贴至第三方客户端保存；后续亦可随时点击“复制 Key”重新获取。", style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = viewModel::dismissNewKeyDialog) {
                                Text("知道了")
                            }
                        }
                    }
                }

                if (keysState.error.isNotEmpty()) {
                    Text(keysState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (notice.isNotEmpty()) {
                    Text(notice, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
                }
            }
    }
    editingKey?.takeIf { clientReady }?.let { key ->
        KeyRestrictionsDialog(key = key, viewModel = viewModel, keysState = keysState, onDismiss = { editingKey = null })
    }
}


/** A1：密钥限制编辑对话框（models-key / aliases-key / tier-key）。 */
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
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(enabled = !keysState.loading && !keysState.needsRefresh, onClick = {
                val models = modelsText.split(',', '，', ' ').map { it.trim() }.filter { it.isNotBlank() }.distinct()
                val aliases = aliasesText.lines().mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx > 0) {
                        val name = line.substring(0, idx).trim()
                        val target = line.substring(idx + 1).trim()
                        if (name.isNotBlank() && target.isNotBlank()) name to target else null
                    } else null
                }.toMap()
                viewModel.updateKeyRestrictions(key.id, models, aliases, tierText.trim(),
                    expectedSession = keysState.session, onDone = onDismiss)
            }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        title = { Text("编辑密钥限制 · " + key.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (keysState.error.isNotEmpty()) {
                    Text(keysState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (keysState.needsRefresh) {
                    TextButton(enabled = !keysState.loading, onClick = viewModel::refresh) { Text("刷新列表核对") }
                }
                OutlinedTextField(
                    enabled = !keysState.loading && !keysState.needsRefresh,
                    value = modelsText,
                    onValueChange = { modelsText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("模型白名单（逗号分隔；留空=不修改）") },
                )
                OutlinedTextField(
                    enabled = !keysState.loading && !keysState.needsRefresh,
                    value = aliasesText,
                    onValueChange = { aliasesText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text("模型别名（每行 名称=provider/model；留空=不修改）") },
                )
                OutlinedTextField(
                    enabled = !keysState.loading && !keysState.needsRefresh,
                    value = tierText,
                    onValueChange = { tierText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("服务档（standard/priority/ultrafast；清空=跟随请求）") },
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


@Composable
internal fun RecentRequestsCard(
    clientReady: Boolean,
    viewModel: UsageViewModel,
    usageState: UsageUiState,
) {
    ContentCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("近期请求速览 (Recent Requests)", style = MaterialTheme.typography.titleMedium)
                if (clientReady) {
                    TextButton(enabled = !usageState.loading, onClick = { viewModel.refresh(5) }) {
                        Text(if (usageState.loading) "刷新中…" else "刷新")
                    }
                }
            }
            Text(
                "展示网关近期通过的 API 请求指标（时间、模型、状态、耗时与 Token 统计；严格零正文记录）。",
                style = MaterialTheme.typography.bodySmall
            )

            if (!clientReady) {
                Text("网关运行且完成安全连接后自动开始记录。", style = MaterialTheme.typography.bodySmall)
            } else if (usageState.requests.isEmpty() && !usageState.loading) {
                Text("暂无近期请求记录（向网关端点发送请求后将在此显示）。", style = MaterialTheme.typography.bodySmall)
            } else {
                usageState.requests.take(5).forEach { req ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val modelName = req.model.ifBlank { "unknown" }
                                val providerPart = if (req.provider.isNotBlank()) " [" + req.provider + "]" else ""
                                Text(modelName + providerPart, style = MaterialTheme.typography.bodyMedium)
                                val timeText = if (req.timestamp.isNotBlank()) req.timestamp.take(19).replace('T', ' ') else "刚刚"
                                Text(
                                    timeText + " · " + req.durationMs + "ms",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                val isSuccess = req.statusCode in 200..299
                                Text(
                                    "" + req.statusCode,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                                Text(
                                    "" + req.totalTokens + " tokens",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            if (usageState.error.isNotEmpty()) {
                Text(usageState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
    }
}

