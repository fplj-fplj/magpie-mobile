package cc.fplj.magpiemobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import cc.fplj.magpiemobile.core.GatewayEngineController
import cc.fplj.magpiemobile.theme.UiSpacing

/** 二级目的地只保存名称，凭据和表单仍留在既有组件的内存状态中。 */
internal enum class GatewaySection(val title: String, val detail: String, val symbol: AppSymbol) {
    CONNECTION("接入应用", "端点、密钥与连接示例", AppSymbol.GATEWAY),
    KEYS("客户端密钥", "签发密钥，管理模型与额度限制", AppSymbol.KEY),
    USAGE("用量与速度", "近期请求、额度与模型速度", AppSymbol.USAGE),
    ROUTING("路由与号池", "网页配置与本机轮询演示", AppSymbol.ROUTE),
    MODELS("模型目录", "选择聊天模型，浏览参考资料", AppSymbol.MODELS),
    PLUGINS("插件与工具", "官方插件、工具、中间件与 Hooks", AppSymbol.PLUGIN),
    SYSTEM("系统与诊断", "网络、电池、运行输出与版本", AppSymbol.DEVICE),
}

@Composable
internal fun DestinationRow(
    title: String,
    detail: String,
    symbol: AppSymbol,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(horizontal = UiSpacing.medium, vertical = UiSpacing.inset).heightIn(min = UiSpacing.touch),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                AppIcon(symbol, Modifier.padding(UiSpacing.small))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AppIcon(AppSymbol.NEXT)
        }
    }
}

@Composable
internal fun DestinationGroup(
    title: String,
    destinations: List<GatewaySection>,
    onOpen: (GatewaySection) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.medium)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
        ) {
            Column {
                destinations.forEachIndexed { index, destination ->
                    if (index > 0) HorizontalDivider(
                        modifier = Modifier.padding(start = UiSpacing.large + UiSpacing.icon + UiSpacing.medium, end = UiSpacing.medium),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    DestinationRow(destination.title, destination.detail, destination.symbol, { onOpen(destination) })
                }
            }
        }
    }
}

@Composable
internal fun GatewayOverview(
    gateway: GatewayEngineController.Status,
    stopping: Boolean,
    connection: NativeCoreSession.Snapshot,
    catalog: AppShellState,
    chatSending: Boolean,
    onRetryConnection: () -> Unit,
    onRefreshModels: () -> Unit,
    onSelectModel: (String, ProviderSessionKey) -> Unit,
    stability: SystemStabilityUiState,
    notificationNotice: String,
    onAllowNotifications: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpen: (GatewaySection) -> Unit,
    onProviders: () -> Unit,
    onChat: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    GatewayControlPanel(
        phase = gateway.phase, stopping = stopping, connection = connection, catalog = catalog,
        chatSending = chatSending, onRetryConnection = onRetryConnection,
        onRefreshModels = onRefreshModels, onSelectModel = onSelectModel,
        onStart = onStart, onStop = onStop, onProviders = onProviders, onChat = onChat, onOpen = onOpen,
    )
    if (gateway.phase == GatewayEngineController.Phase.FAILED || gateway.phase == GatewayEngineController.Phase.BACKOFF) {
        Surface(
            color = colors.errorContainer,
            contentColor = colors.onErrorContainer,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(UiSpacing.hairline, colors.error),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(UiSpacing.card).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
            ) {
                Text(
                    if (gateway.phase == GatewayEngineController.Phase.FAILED) "网关运行失败" else "网关正在恢复连接",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(gateway.message, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
    if (notificationNotice.isNotEmpty()) {
        SectionCard("开启通知，随时掌握状态") {
            Text(notificationNotice, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onAllowNotifications) { Text("允许通知") }
        }
    }
    DestinationGroup("接入与访问", listOf(GatewaySection.CONNECTION, GatewaySection.KEYS), onOpen)
    DestinationGroup("用量与调度", listOf(GatewaySection.USAGE, GatewaySection.ROUTING), onOpen)
    Surface(
        onClick = { onOpen(GatewaySection.SYSTEM) },
        color = colors.surfaceContainerLow,
        border = BorderStroke(UiSpacing.hairline, colors.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(UiSpacing.medium),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(AppSymbol.DEVICE)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                Text("本机运行环境", style = MaterialTheme.typography.titleMedium)
                Text(stability.networkState.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(
                    if (stability.batteryStatus.isIgnoringOptimizations) "电池优化白名单已开启" else "建议设置电池优化白名单 · 查看",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (stability.memoryTrimNotice.isNotEmpty()) Text(stability.memoryTrimNotice, color = colors.error)
            }
            AppIcon(AppSymbol.NEXT)
        }
    }
}
