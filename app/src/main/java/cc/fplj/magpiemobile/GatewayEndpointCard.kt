package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.serialization.json.JsonPrimitive

internal const val GATEWAY_BASE_URL = "http://127.0.0.1:3425/v1"

/** Quote a single argument for POSIX shells, after encoding the JSON payload. */
private fun shellArgument(value: String) = "'" + value.replace("'", "'\\''") + "'"

internal fun gatewayExample(model: String, key: String): String {
    val auth = shellArgument("Authorization: Bearer $key")
    if (model.isBlank()) return "curl $GATEWAY_BASE_URL/models -H $auth"
    val body = """{"model":${JsonPrimitive(model)},"messages":[{"role":"user","content":"Hello"}]}"""
    return "curl -X POST $GATEWAY_BASE_URL/chat/completions -H 'Content-Type: application/json' -H $auth -d ${shellArgument(body)}"
}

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
    var notice by remember(expectedSession, clientReady, defaultModel) { mutableStateOf("") }
    val verified = running && clientReady && expectedSession != null && maskedGatewayKey != null
    fun copyPublic(value: String, label: String) {
        notice = try {
            clipboard.setText(AnnotatedString(value))
            "已复制$label"
        } catch (_: Exception) { "无法写入剪贴板，请重试。" }
    }
    fun copySecret(example: Boolean) {
        if (!verified || expectedSession == null) return
        notice = try {
            val copied = copyGatewayKeyIfCurrent(expectedSession) { key ->
                val value = if (example) gatewayExample(defaultModel, key) else key
                sensitiveClipboard.setText(AnnotatedString(value))
            }
            when {
                !copied -> "连接已变化，请重新复制。"
                example -> "已复制含密钥的 cURL，仅在可信终端使用。"
                else -> "已复制 API Key，请粘贴到可信客户端。"
            }
        } catch (_: Exception) { "无法复制，请检查连接和剪贴板权限。" }
    }
    SectionCard("接入本机客户端") {
        Text("在同一台手机的应用中选择 OpenAI 兼容接口，依次填写以下信息。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        EndpointValue("服务地址", GATEWAY_BASE_URL, "复制 Base URL", enabled = true) {
            copyPublic(GATEWAY_BASE_URL, "服务地址")
        }
        EndpointValue(
            "内置客户端密钥",
            when {
                !running -> "启动网关后可用"
                !verified -> "等待核心连接"
                else -> maskedGatewayKey.orEmpty()
            },
            "复制 API Key", enabled = verified,
        ) { copySecret(example = false) }
        if (verified) {
            EndpointValue(
                "模型 ID", defaultModel.ifBlank { "请先选择可用的聊天模型" }, "复制模型 ID",
                enabled = defaultModel.isNotBlank(),
            ) { copyPublic(defaultModel, "模型 ID") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                if (defaultModel.isNotBlank()) "示例含密钥，执行后会向当前模型发送 Hello，可能产生费用。"
                else "示例含密钥，执行后会查询模型列表。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { copySecret(example = true) }, modifier = Modifier.heightIn(min = UiSpacing.touch)) {
                AppIcon(AppSymbol.COPY, Modifier.size(18.dp))
                Spacer(Modifier.width(UiSpacing.small))
                Text("复制测试 cURL")
            }
        }
        if (notice.isNotEmpty()) Text(
            notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EndpointValue(title: String, value: String, action: String, enabled: Boolean, onCopy: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(horizontal = UiSpacing.inset).padding(bottom = UiSpacing.inset)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterVertically))
                TextButton(
                    enabled = enabled, onClick = onCopy, modifier = Modifier.heightIn(min = UiSpacing.touch),
                    contentPadding = PaddingValues(horizontal = UiSpacing.tiny),
                ) { Text(action) }
            }
            Text(value, style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (enabled) FontFamily.Monospace else null,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
