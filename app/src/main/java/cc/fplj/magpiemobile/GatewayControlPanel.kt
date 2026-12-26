package cc.fplj.magpiemobile

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.core.GatewayEngineController.Phase
import cc.fplj.magpiemobile.core.ModelEntry
import cc.fplj.magpiemobile.theme.UiSpacing
import kotlinx.coroutines.delay

internal enum class GatewayShortcut(val title: String, val symbol: AppSymbol) {
    OFFLINE_CHAT("本机聊天", AppSymbol.CHAT),
    CHAT("打开聊天", AppSymbol.CHAT),
    SETUP("配置提供商", AppSymbol.PROVIDERS),
    PROVIDERS("管理提供商", AppSymbol.PROVIDERS),
    RECONNECT("重新连接", AppSymbol.REFRESH),
    RELOAD("刷新目录", AppSymbol.REFRESH),
    CHOOSE("选择模型", AppSymbol.MODELS),
    GUIDE("接入说明", AppSymbol.GATEWAY),
    DIAGNOSE("查看诊断", AppSymbol.DEVICE),
}

internal data class GatewayPanelState(
    val guidance: String,
    val primary: GatewayShortcut,
    val session: ProviderSessionKey? = null,
    val modelCount: Int? = null,
    val model: ModelEntry? = null,
) {
    val secondary: GatewayShortcut get() = when (primary) {
        GatewayShortcut.OFFLINE_CHAT -> GatewayShortcut.GUIDE
        GatewayShortcut.CHAT, GatewayShortcut.CHOOSE -> GatewayShortcut.PROVIDERS
        else -> GatewayShortcut.OFFLINE_CHAT
    }
}

/** Running, authenticated and having a usable model are three different milestones. */
internal fun gatewayPanelState(
    phase: Phase,
    stopping: Boolean,
    connection: NativeCoreSession.Snapshot,
    catalog: AppShellState,
): GatewayPanelState {
    if (stopping) return GatewayPanelState("正在关闭服务，本机记录仍可查看。", GatewayShortcut.OFFLINE_CHAT)
    when (phase) {
        Phase.STOPPED -> return GatewayPanelState("打开开关，连接手机上的模型服务。", GatewayShortcut.OFFLINE_CHAT)
        Phase.STARTING -> return GatewayPanelState("正在启动本机服务…", GatewayShortcut.OFFLINE_CHAT)
        Phase.FAILED -> return GatewayPanelState("请查看诊断信息，排查启动失败的原因。", GatewayShortcut.DIAGNOSE)
        Phase.BACKOFF -> return GatewayPanelState("服务意外退出，稍后将自动重试。", GatewayShortcut.DIAGNOSE)
        Phase.RUNNING -> Unit
    }
    if (connection.phase == NativeCoreSession.Phase.CONNECTING) {
        return GatewayPanelState("正在验证本机连接…", GatewayShortcut.OFFLINE_CHAT)
    }
    if (!connection.ready || connection.providerSession == null) {
        return GatewayPanelState("服务已启动，核心连接尚未建立。", GatewayShortcut.RECONNECT)
    }
    if (catalog.loadingModels) return GatewayPanelState("正在读取可用模型…", GatewayShortcut.OFFLINE_CHAT)
    if (!catalog.catalogValid || catalog.catalogSession != connection.providerSession) {
        return GatewayPanelState("连接已建立，请刷新模型目录。", GatewayShortcut.RELOAD)
    }
    if (catalog.models.isEmpty()) {
        return GatewayPanelState("还没有可用模型，请在提供商中启用。", GatewayShortcut.SETUP, modelCount = 0)
    }
    val model = catalog.models.firstOrNull { it.id == catalog.selectedModel }
    return GatewayPanelState(
        guidance = if (model == null) "选择一个模型即可开始对话。" else "已连接，可聊天或接入其他应用。",
        primary = if (model == null) GatewayShortcut.CHOOSE else GatewayShortcut.CHAT,
        session = connection.providerSession, modelCount = catalog.models.size, model = model,
    )
}

@Composable
internal fun GatewayControlPanel(
    phase: Phase,
    stopping: Boolean,
    connection: NativeCoreSession.Snapshot,
    catalog: AppShellState,
    chatSending: Boolean,
    onRetryConnection: () -> Unit,
    onRefreshModels: () -> Unit,
    onSelectModel: (String, ProviderSessionKey) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onProviders: () -> Unit,
    onChat: () -> Unit,
    onOpen: (GatewaySection) -> Unit,
) {
    val state = remember(phase, stopping, connection, catalog) {
        gatewayPanelState(phase, stopping, connection, catalog)
    }
    var pickerVisible by remember(state.session, chatSending) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val panelColor = if (dark) colors.surfaceContainerHigh else colors.inverseSurface
    val ink = if (dark) colors.onSurface else colors.inverseOnSurface
    val accent = if (dark) colors.primary else colors.inversePrimary
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val main = if (chatSending) GatewayShortcut.CHAT else state.primary
    val second = if (chatSending) GatewayShortcut.GUIDE else state.secondary

    fun activate(action: GatewayShortcut) {
        when (action) {
            GatewayShortcut.OFFLINE_CHAT, GatewayShortcut.CHAT -> onChat()
            GatewayShortcut.SETUP, GatewayShortcut.PROVIDERS -> onProviders()
            GatewayShortcut.GUIDE -> onOpen(GatewaySection.CONNECTION)
            GatewayShortcut.DIAGNOSE -> onOpen(GatewaySection.SYSTEM)
            GatewayShortcut.CHOOSE -> pickerVisible = true
            GatewayShortcut.RELOAD -> onRefreshModels()
            GatewayShortcut.RECONNECT -> onRetryConnection()
        }
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.small else UiSpacing.medium),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = panelColor, contentColor = ink,
        ) {
            Column(
                Modifier.fillMaxWidth().drawBehind {
                    // Fine signal rings radiate from the power switch, away from the label.
                    val origin = Offset(size.width - 50.dp.toPx(), 50.dp.toPx())
                    for (ring in 1..5) {
                        drawCircle(
                            color = accent.copy(alpha = 0.24f - ring * 0.036f),
                            radius = (28 + ring * 16).dp.toPx(), center = origin,
                            style = Stroke(width = UiSpacing.hairline.toPx()),
                        )
                    }
                }.padding(if (compact) UiSpacing.medium else UiSpacing.card),
                verticalArrangement = Arrangement.spacedBy(if (compact) UiSpacing.small else UiSpacing.inset),
            ) {
                GatewayPower(phase, stopping, connection.ready, compact, onStart, onStop)
                Text(if (chatSending) "正在回复，可回到聊天查看进度。" else state.guidance, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                HorizontalDivider(color = ink.copy(alpha = 0.2f))
                GatewayMetrics(state.modelCount)
            }
        }
        state.model?.let { model ->
            Surface(
                enabled = !chatSending,
                onClick = { pickerVisible = true },
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().testTag("gateway-model-selector"),
            ) {
                Row(
                    Modifier.padding(horizontal = UiSpacing.medium, vertical = UiSpacing.inset),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.inset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(AppSymbol.MODELS)
                    Column(Modifier.weight(1f)) {
                        Text("当前聊天模型", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Text(model.displayName?.takeIf { it.isNotBlank() } ?: model.id,
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AppIcon(AppSymbol.DOWN, description = "切换聊天模型")
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stack = maxWidth < UiSpacing.metricRowWidth * LocalDensity.current.fontScale
            val buttons: @Composable (Modifier) -> Unit = { buttonModifier ->
                Button(
                    onClick = { activate(main) }, modifier = buttonModifier.testTag("gateway-primary"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = UiSpacing.inset, vertical = UiSpacing.small),
                ) {
                    AppIcon(main.symbol)
                    Spacer(Modifier.width(UiSpacing.small))
                    Text(main.title)
                }
                OutlinedButton(
                    onClick = { activate(second) }, modifier = buttonModifier,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = UiSpacing.inset, vertical = UiSpacing.small),
                ) {
                    AppIcon(second.symbol)
                    Spacer(Modifier.width(UiSpacing.small))
                    Text(second.title)
                }
            }
            if (stack) Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                buttons(Modifier.fillMaxWidth().heightIn(min = UiSpacing.touch))
            } else Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.inset)) {
                buttons(Modifier.weight(1f).heightIn(min = UiSpacing.touch))
            }
        }
    }
    val expected = state.session
    if (pickerVisible && expected != null && !chatSending) {
        ModelSelectionSheet(
            visible = true,
            groups = remember(catalog.models) { modelPickerGroupsFromCatalog(catalog.models) },
            selectedIds = setOfNotNull(state.model?.id),
            onDismissRequest = { pickerVisible = false },
            onSelectionChange = { ids -> ids.singleOrNull()?.let { onSelectModel(it, expected) } },
            singleSelect = true,
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun GatewayPower(
    phase: Phase,
    stopping: Boolean,
    connected: Boolean,
    compact: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val ink = LocalContentColor.current
    val status = when {
        stopping -> "正在停止…"
        phase == Phase.STOPPED -> "未运行"
        else -> gatewayLabel(phase)
    }
    val active = stopping || phase == Phase.STARTING || phase == Phase.RUNNING || phase == Phase.BACKOFF
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
            Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(UiSpacing.small).background(
                    if (connected && phase == Phase.RUNNING && !stopping) colors.inversePrimary else ink,
                    CircleShape,
                ))
                Text("本机网关", style = MaterialTheme.typography.labelLarge)
            }
            Text(status, style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
        }
        Switch(
            checked = active, enabled = !stopping,
            onCheckedChange = { if (it) onStart() else onStop() },
            modifier = Modifier.testTag("gateway-power-switch").semantics {
                testTagsAsResourceId = true
                contentDescription = "网关开关"
                stateDescription = status
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary, checkedTrackColor = colors.primary, checkedBorderColor = colors.primary,
                uncheckedThumbColor = ink, uncheckedTrackColor = ink.copy(alpha = 0.08f),
                uncheckedBorderColor = ink.copy(alpha = 0.65f),
                disabledCheckedThumbColor = ink.copy(alpha = 0.7f),
                disabledCheckedTrackColor = ink.copy(alpha = 0.2f),
                disabledCheckedBorderColor = ink.copy(alpha = 0.4f),
            ),
        )
    }
}

@Composable
private fun GatewayMetrics(count: Int?) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) { delay(1600); copied = false }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < UiSpacing.metricRowWidth * LocalDensity.current.fontScale
        val address: @Composable (Modifier) -> Unit = { modifier ->
            Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (copied) "已复制接入地址" else "本机接入地址", style = MaterialTheme.typography.labelSmall)
                    Text(GATEWAY_BASE_URL, style = MaterialTheme.typography.labelMedium)
                }
                IconButton(
                    onClick = {
                        try {
                            clipboard.setText(AnnotatedString(GATEWAY_BASE_URL))
                            copied = true
                        } catch (_: Exception) {
                            Toast.makeText(context, "无法复制，请手动输入接入地址。", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.testTag("gateway-copy-url"),
                ) {
                    AppIcon(if (copied) AppSymbol.CHECK else AppSymbol.COPY,
                        description = if (copied) "已复制接入地址" else "复制接入地址")
                }
            }
        }
        val models: @Composable () -> Unit = {
            Column {
                Text("可用模型", style = MaterialTheme.typography.labelSmall)
                Text(count?.toString() ?: "—", style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            address(Modifier.fillMaxWidth())
            models()
        } else Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            address(Modifier.weight(1f))
            models()
        }
    }
}
