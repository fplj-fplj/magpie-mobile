package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.core.GatewayEngineController
import cc.fplj.magpiemobile.core.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SubscriptionPluginCard(
    viewModel: SubscriptionPluginViewModel,
    pluginState: PluginUiState,
) {
    var pluginId by remember { mutableStateOf("") }
    var pluginName by remember { mutableStateOf("") }
    val pluginVersion = "1.0.0"
    val pluginEntry = "index.js"
    val pluginScript = "console.log('Plugin initialized');"

    ContentCard {
            Text("插件文件与运行时", style = MaterialTheme.typography.titleLarge)
            Text("本页管理本机示例文件。完整插件请在官方网页中管理；原生插件执行对接仍待完善。插件与应用同 UID 运行。", style = MaterialTheme.typography.bodySmall)
            val bunText = if (pluginState.bunStatus.installed) {
                "Bun 载荷：预置就绪 (" + pluginState.bunStatus.architecture + ")"
            } else {
                "Bun 载荷：未检测到预置 ELF"
            }
            Text(bunText, style = MaterialTheme.typography.bodySmall, color = if (pluginState.bunStatus.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)

            if (pluginState.plugins.isEmpty()) {
                Text("暂无插件文件。下方可创建本地示例记录。", style = MaterialTheme.typography.bodySmall)
            } else {
                pluginState.plugins.forEach { plugin ->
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
                                Text(
                                    plugin.name + " (" + plugin.id + " v" + plugin.version + ")",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (plugin.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
                                )
                                Text(
                                    "入口: " + plugin.entrypoint + " · SHA: " + plugin.checksum.take(12) + "…",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { viewModel.togglePlugin(plugin.id) }) {
                                    Text(if (plugin.enabled) "已启用" else "已停用")
                                }
                                TextButton(onClick = { viewModel.rollbackPlugin(plugin.id) }) {
                                    Text("回滚")
                                }
                                TextButton(onClick = { viewModel.removePlugin(plugin.id) }) {
                                    Text("移除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = pluginId,
                    onValueChange = { pluginId = it },
                    label = { Text("插件标识 (例如: custom-filter)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pluginName,
                    onValueChange = { pluginName = it },
                    label = { Text("插件名称 (例如: Custom Filter)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = pluginId.isNotBlank() && pluginName.isNotBlank(),
                    onClick = {
                        viewModel.installPlugin(pluginId, pluginName, pluginVersion, pluginEntry, pluginScript)
                        pluginId = ""
                        pluginName = ""
                    }
                ) {
                    Text("保存示例插件")
                }
            }

            if (pluginState.error.isNotEmpty()) {
                Text(pluginState.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (pluginState.notice.isNotEmpty()) {
                Text(pluginState.notice, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodySmall)
            }
    }
}


@Composable
internal fun ModelCatalogCard(shell: AppShellState, ready: Boolean, idle: Boolean, refresh: () -> Unit) {
    ContentCard {
            Text("模型目录与速览", style = MaterialTheme.typography.titleMedium)
            if (ready && shell.catalogValid) {
                val modelCountText = "可用模型：${shell.models.size} 个"
                val selectedText = if (shell.selectedModel.isNotBlank()) "当前默认：${shell.selectedModel}" else "尚未选择默认模型"
                Text("$modelCountText · $selectedText", style = MaterialTheme.typography.bodyMedium)
                Text(shell.modelsNotice, style = MaterialTheme.typography.bodySmall)
            } else {
                Text(shell.modelsNotice, style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = ready && idle && !shell.loadingModels, onClick = refresh) { Text(if (shell.loadingModels) "读取中…" else "刷新模型列表") }
    }
}
