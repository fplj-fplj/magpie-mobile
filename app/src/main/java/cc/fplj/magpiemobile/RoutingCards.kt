package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import cc.fplj.magpiemobile.core.ModelRoutingTable
import cc.fplj.magpiemobile.theme.UiSpacing

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoutingExamples(
    routing: RoutingViewModel,
    rules: RoutingUiState,
    pool: KeyPoolViewModel,
    accounts: KeyPoolUiState,
    currentModel: String,
) {
    var example by rememberSaveable { mutableStateOf("") }
    SectionCard("本机演示") {
        Text(
            "试排路由顺序或模拟账号轮询。示例仅保留在内存中，不修改网关配置，也不会发出请求。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            listOf("模型路由", "账号轮询").forEach { name ->
                FilterChip(
                    selected = example == name,
                    onClick = { example = if (example == name) "" else name },
                    label = { Text(name) }, modifier = Modifier.heightIn(min = UiSpacing.touch),
                )
            }
        }
        when (example) {
            "模型路由" -> RoutePreview(routing, rules, currentModel)
            "账号轮询" -> RoundRobinPreview(pool, accounts)
        }
    }
}

@Composable
private fun RoutePreview(viewModel: RoutingViewModel, state: RoutingUiState, currentModel: String) {
    var alias by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var fallback by remember { mutableStateOf("") }
    val table = remember(state.rules) { ModelRoutingTable(state.rules) }
    state.rules.forEach { rule ->
        PreviewEntry(
            title = rule.alias, enabled = rule.enabled,
            detail = if (rule.enabled) table.resolve(rule.alias).joinToString(" → ") else "停用时沿用请求中的模型名",
            onToggle = { viewModel.toggleRule(rule.alias) }, onRemove = { viewModel.removeRule(rule.alias) },
        )
    }
    OutlinedTextField(
        value = alias, onValueChange = { alias = it; viewModel.clearNotice() },
        label = { Text("请求别名") }, placeholder = { Text("fast-chat") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = target, onValueChange = { target = it; viewModel.clearNotice() },
        label = { Text("目标模型") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    if (currentModel.isNotBlank() && target != currentModel) {
        TextButton(onClick = { target = currentModel; viewModel.clearNotice() }) { Text("填入当前聊天模型") }
    }
    OutlinedTextField(
        value = fallback, onValueChange = { fallback = it; viewModel.clearNotice() },
        label = { Text("备选模型（可选）") }, supportingText = { Text("按回退顺序填写，用逗号分隔。") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    PreviewFeedback(state.error, state.notice)
    Button(
        enabled = alias.isNotBlank() && target.isNotBlank(),
        modifier = Modifier.heightIn(min = UiSpacing.touch),
        onClick = {
            if (viewModel.addRule(alias, target, fallback.split(',', '，'))) {
                alias = ""
                target = ""
                fallback = ""
            }
        },
    ) {
        Text(if (state.rules.any { it.alias == alias.trim() }) "更新示例规则" else "添加示例规则")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoundRobinPreview(viewModel: KeyPoolViewModel, state: KeyPoolUiState) {
    var account by remember { mutableStateOf("") }
    var provider by remember(state.providerId) { mutableStateOf(state.providerId.ifBlank { "local" }) }
    Text("只填写示例别名，请勿输入真实密钥。", style = MaterialTheme.typography.bodySmall)
    if (state.providers.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            state.providers.forEach { name ->
                FilterChip(
                    selected = state.providerId == name,
                    onClick = { provider = name; viewModel.selectProvider(name) }, label = { Text(name) },
                    modifier = Modifier.heightIn(min = UiSpacing.touch),
                )
            }
        }
    }
    state.keys.forEach { entry ->
        PreviewEntry(
            title = entry.id, enabled = entry.enabled,
            detail = if (state.lastAccount == entry.id) "本次选中" else if (entry.enabled) "参与轮询" else "已暂停",
            onToggle = { viewModel.toggleKey(entry.id) }, onRemove = { viewModel.removeKey(entry.id) },
        )
    }
    if (state.keys.isNotEmpty()) {
        OutlinedButton(
            enabled = state.keys.any { it.enabled }, onClick = viewModel::previewNext,
            modifier = Modifier.heightIn(min = UiSpacing.touch),
        ) { Text("模拟下一次请求") }
    }
    OutlinedTextField(
        value = provider, onValueChange = { provider = it; viewModel.clearNotice() },
        label = { Text("提供商标识") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = account, onValueChange = { account = it; viewModel.clearNotice() },
        label = { Text("账号别名") }, placeholder = { Text("account-2") },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    PreviewFeedback(state.error, state.notice)
    Button(
        enabled = provider.isNotBlank() && account.isNotBlank(),
        onClick = { viewModel.addExample(provider, account); account = "" },
        modifier = Modifier.heightIn(min = UiSpacing.touch),
    ) { Text("添加示例账号") }
}

@Composable
private fun PreviewEntry(
    title: String, detail: String, enabled: Boolean, onToggle: () -> Unit, onRemove: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                detail, style = MaterialTheme.typography.bodySmall,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = enabled, onCheckedChange = { onToggle() },
            modifier = Modifier.semantics { contentDescription = "启用 $title" },
        )
        AppIconButton(onClick = onRemove) { AppIcon(AppSymbol.DELETE, description = "移除 $title") }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun PreviewFeedback(error: String, notice: String) {
    if (error.isNotEmpty() || notice.isNotEmpty()) {
        Text(
            error.ifBlank { notice }, style = MaterialTheme.typography.bodySmall,
            color = if (error.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
