package cc.fplj.magpiemobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import cc.fplj.magpiemobile.core.GatewayEngineController
import cc.fplj.magpiemobile.theme.UiSpacing

/** 二级目的地只保存名称，凭据和表单仍留在既有组件的内存状态中。 */
internal enum class GatewaySection(val title: String, val detail: String, val symbol: AppSymbol) {
    CONNECTION("接入应用", "端点、密钥与连接示例", AppSymbol.GATEWAY),
    KEYS("客户端密钥", "签发密钥，管理模型与额度限制", AppSymbol.KEY),
    USAGE("用量与速度", "近期请求、额度与模型速度", AppSymbol.USAGE),
    ROUTING("路由与号池", "模型别名、降级与密钥轮询", AppSymbol.ROUTE),
    MODELS("模型目录", "当前可用模型与完整目录", AppSymbol.MODELS),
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
            Modifier.padding(UiSpacing.medium).heightIn(min = UiSpacing.touch),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(symbol)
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
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(UiSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                destinations.forEachIndexed { index, destination ->
                    if (index > 0) HorizontalDivider(
                        modifier = Modifier.padding(horizontal = UiSpacing.medium),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    DestinationRow(destination.title, destination.detail, destination.symbol, { onOpen(destination) })
                }
            }
        }
    }
}

@Composable
private fun GatewayMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = if (prominent) MaterialTheme.typography.displaySmall else MaterialTheme.typography.labelLarge)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun GatewayOverview(
    gateway: GatewayEngineController.Status,
    stopping: Boolean,
    active: Boolean,
    clientReady: Boolean,
    modelCount: Int?,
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
    val compact = LocalConfiguration.current.screenHeightDp < 480
    if (compact) Text("把模型连在一起。", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    else PageHeading("把模型连在一起。", "一个本机入口，连接你的模型与应用。", "YOUR LOCAL GATEWAY")
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.inverseSurface, contentColor = colors.inverseOnSurface),
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(if (compact) UiSpacing.medium else UiSpacing.card),
            verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.small else UiSpacing.medium)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.tiny else UiSpacing.small)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(UiSpacing.small).background(
                            if (gateway.phase == GatewayEngineController.Phase.FAILED) colors.errorContainer
                            else if (clientReady) colors.inversePrimary
                            else colors.inverseOnSurface,
                            MaterialTheme.shapes.small,
                        ))
                        Text("本机网关", style = MaterialTheme.typography.labelLarge)
                    }
                    Text(
                        if (stopping) "正在停止…" else gatewayLabel(gateway.phase),
                        style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Switch(
                    checked = active,
                    onCheckedChange = { checked -> if (checked) onStart() else onStop() },
                    enabled = !stopping,
                    modifier = Modifier.testTag("gateway-power-switch").semantics {
                        testTagsAsResourceId = true
                        contentDescription = "网关开关"
                        stateDescription = if (stopping) "正在停止" else gatewayLabel(gateway.phase)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onPrimary,
                        checkedTrackColor = colors.primary,
                        checkedBorderColor = colors.primary,
                        uncheckedThumbColor = colors.inverseOnSurface,
                        uncheckedTrackColor = colors.inverseSurface,
                        uncheckedBorderColor = colors.inverseOnSurface.copy(alpha = 0.65f),
                        disabledCheckedThumbColor = colors.inverseOnSurface.copy(alpha = 0.7f),
                        disabledCheckedTrackColor = colors.inverseOnSurface.copy(alpha = 0.2f),
                        disabledCheckedBorderColor = colors.inverseOnSurface.copy(alpha = 0.4f),
                    ),
                )
            }
            Text(
                when {
                    stopping -> "正在回收进程，请稍候。"
                    clientReady -> "安全连接已就绪，可以接入应用或开始聊天。"
                    gateway.phase == GatewayEngineController.Phase.RUNNING -> "本机端口已就绪，正在等待核心安全连接。"
                    gateway.phase == GatewayEngineController.Phase.STOPPED -> "准备好时，启动你的本机模型网关。"
                    else -> gateway.message
                },
                style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            )
            HorizontalDivider(color = colors.inverseOnSurface.copy(alpha = 0.2f))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < UiSpacing.metricRowWidth * LocalDensity.current.fontScale) {
                    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.medium)) {
                        GatewayMetric("本机端点", "127.0.0.1:3425")
                        GatewayMetric("可用模型", modelCount?.toString() ?: "待连接", prominent = modelCount != null && !compact)
                    }
                } else Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.card),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    GatewayMetric("本机端点", "127.0.0.1:3425", Modifier.weight(1.618f))
                    GatewayMetric("可用模型", modelCount?.toString() ?: "待连接", Modifier.weight(1f), modelCount != null && !compact)
                }
            }
        }
    }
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
                Text(gateway.message, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = { onOpen(GatewaySection.SYSTEM) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onErrorContainer),
                    border = BorderStroke(UiSpacing.hairline, colors.error),
                    modifier = Modifier.heightIn(min = UiSpacing.touch),
                ) { Text("查看诊断") }
            }
        }
    }
    if (notificationNotice.isNotEmpty()) {
        SectionCard("开启通知，随时掌握状态") {
            Text(notificationNotice, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onAllowNotifications) { Text("允许通知") }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
        Button(onClick = onChat, modifier = Modifier.fillMaxWidth().heightIn(min = UiSpacing.touch)) { Text("开始聊天") }
        OutlinedButton(onClick = onProviders, modifier = Modifier.fillMaxWidth().heightIn(min = UiSpacing.touch)) { Text("管理提供商") }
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
            Modifier.padding(UiSpacing.card),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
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
