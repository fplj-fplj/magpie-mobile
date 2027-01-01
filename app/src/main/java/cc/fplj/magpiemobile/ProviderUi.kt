package cc.fplj.magpiemobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import cc.fplj.magpiemobile.core.ProviderApi
import cc.fplj.magpiemobile.theme.UiMotion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.theme.UiSpacing

/**
 * 提供商管理沿用 RikkaHub 的信息层级，但色值、字体和图标来自 Magpie 现有主题：
 * 概览卡片 -> 简短摘要 -> 状态与模型标签 -> 整行进入详情。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ProviderRow(
    match: ProviderMatch,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val provider = match.listing.provider
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("provider-row:${provider.id}")
            .semantics { testTagsAsResourceId = true },
    ) {
        Column(
            Modifier.padding(UiSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.inset),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.inset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProviderAvatar(provider.name)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                ) {
                    Text(provider.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (provider.editable) listOfNotNull(provider.id, provider.api?.label).joinToString(" · ") else "${provider.id} · 浏览器配置",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                AppIcon(AppSymbol.NEXT, description = if (provider.editable) "配置连接与模型" else "转到浏览器配置")
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
            ) {
                ProviderTag(
                    when {
                        provider.off -> "已停用"
                        provider.noModels -> "模型已禁用"
                        !provider.ready -> "未就绪"
                        match.listing.enabledIds.isEmpty() -> "待启用模型"
                        else -> "已启用"
                    },
                    tone = when (match.listing.category) {
                        ProviderFilter.AVAILABLE -> ProviderTagTone.Success
                        ProviderFilter.INCOMPLETE -> ProviderTagTone.Warning
                        else -> ProviderTagTone.Neutral
                    },
                )
                ProviderTag(
                    "启用 ${match.listing.enabledIds.size} / 目录 ${provider.models.size}",
                    tone = ProviderTagTone.Info,
                )
            }
            match.matchedModel?.let { model ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                    AppIcon(AppSymbol.MODELS)
                    Text(model, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (match.modelEnabled) "已启用" else "未启用", style = MaterialTheme.typography.labelMedium,
                        color = if (match.modelEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun ProviderAvatar(name: String, size: Dp = 40.dp) {
    Surface(
        modifier = Modifier.size(size),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            val initial = name.trim().takeIf { it.isNotEmpty() }?.let {
                it.substring(0, it.offsetByCodePoints(0, 1)).uppercase()
            }
            if (initial.isNullOrBlank()) {
                AppIcon(AppSymbol.PROVIDERS, description = null)
            } else {
                Text(initial, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

internal enum class ProviderTagTone { Success, Info, Warning, Neutral }

@Composable
internal fun ProviderTag(text: String, tone: ProviderTagTone = ProviderTagTone.Neutral) {
    val color = when (tone) {
        ProviderTagTone.Success -> MaterialTheme.colorScheme.tertiary
        ProviderTagTone.Info -> MaterialTheme.colorScheme.surfaceContainerHigh
        ProviderTagTone.Warning -> MaterialTheme.colorScheme.errorContainer
        ProviderTagTone.Neutral -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = when (tone) {
        ProviderTagTone.Warning -> MaterialTheme.colorScheme.onErrorContainer
        ProviderTagTone.Success -> MaterialTheme.colorScheme.onTertiary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(shape = MaterialTheme.shapes.small, color = color, contentColor = content) {
        Text(
            text,
            Modifier.padding(horizontal = UiSpacing.small, vertical = UiSpacing.tiny),
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

internal data class ProviderAddTemplate(
    val id: String,
    val name: String,
    val baseUrl: String,
    val description: String,
    val api: ProviderApi = ProviderApi.CHAT,
)

internal val providerAddTemplates = listOf(
    ProviderAddTemplate(
        id = "openai",
        name = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        description = "OpenAI 官方或完全兼容的 API",
    ),
    ProviderAddTemplate(
        id = "deepseek",
        name = "DeepSeek",
        baseUrl = "https://api.deepseek.com",
        description = "DeepSeek 官方 API，支持推理模型",
    ),
    ProviderAddTemplate(
        id = "openrouter",
        name = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        description = "通过 OpenRouter 访问多家模型",
    ),
    ProviderAddTemplate(
        id = "custom",
        name = "自定义连接",
        baseUrl = "",
        description = "Chat、Responses、Gemini 或 Anthropic",
    ),
    ProviderAddTemplate(
        id = "google-gemini",
        name = "Google Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        description = "Google AI Studio 密钥",
        api = ProviderApi.GEMINI,
    ),
    ProviderAddTemplate(
        id = "anthropic",
        name = "Anthropic",
        baseUrl = "https://api.anthropic.com",
        description = "Claude Messages API",
        api = ProviderApi.ANTHROPIC,
    ),
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun ProviderAddSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSelect: (ProviderAddTemplate) -> Unit,
) {
    if (!visible) return
    ModalBottomSheet(
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = UiSpacing.card, end = UiSpacing.card, bottom = UiSpacing.large),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
        ) {
            Text("添加提供商", style = MaterialTheme.typography.headlineSmall)
            Text(
                "选择模板后，仍可更改名称、地址和调用方式。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = UiSpacing.small),
            )
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.large,
            ) {
                Column {
                    providerAddTemplates.forEachIndexed { index, template ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = UiSpacing.medium),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(template) }
                                .heightIn(min = UiSpacing.touch)
                                .padding(UiSpacing.medium),
                            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ProviderAvatar(template.name)
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                            ) {
                                Text(template.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    template.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            AppIcon(AppSymbol.NEXT, description = null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderEditorTabs(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(MaterialTheme.shapes.large).background(colors.surfaceContainerHigh)
            .padding(UiSpacing.tiny).fillMaxWidth().selectableGroup(),
    ) {
        listOf("配置", "模型", "高级").forEachIndexed { index, label ->
            val active = index == selected
            val background by animateColorAsState(
                if (active) colors.surfaceContainerLowest else colors.surfaceContainerHigh,
                animationSpec = tween(UiMotion.fast), label = "provider-tab",
            )
            Surface(
                selected = active, onClick = { onSelect(index) },
                modifier = Modifier.weight(1f).semantics { role = Role.Tab },
                shape = MaterialTheme.shapes.medium, color = background,
                contentColor = if (active) colors.primary else colors.onSurfaceVariant,
            ) {
                Box(Modifier.heightIn(min = UiSpacing.touch), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
internal fun ProviderFormGroup(
    title: String? = null,
    supporting: String? = null,
    icon: AppSymbol? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            Modifier.padding(UiSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.inset),
        ) {
            title?.let {
                Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                        if (icon != null) androidx.compose.runtime.CompositionLocalProvider(
                            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.primary,
                        ) { AppIcon(icon, Modifier.size(20.dp)) }
                        Text(it, style = MaterialTheme.typography.titleMedium)
                    }
                    supporting?.let { hint ->
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            content()
        }
    }
}

@Composable
internal fun ProviderSwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    description: String,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = UiSpacing.touch)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = UiSpacing.tiny),
        horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ProviderModelChoiceRow(
    modelId: String,
    displayName: String,
    available: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .toggleable(
                    value = selected,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = onToggle,
                )
                .padding(horizontal = UiSpacing.medium, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(AppSymbol.MODELS, description = null)
                }
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (displayName != modelId) {
                    Text(
                        modelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    displayName.ifBlank { modelId },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny),
                ) {
                    ProviderTag("聊天", ProviderTagTone.Info)
                    if (!selected) ProviderTag("未启用")
                    if (!available) ProviderTag("目录未返回", ProviderTagTone.Warning)
                }
            }
            Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        }
    }
}
