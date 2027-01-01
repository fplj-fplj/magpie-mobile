package cc.fplj.magpiemobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.core.ProviderApi
import cc.fplj.magpiemobile.theme.UiMotion
import cc.fplj.magpiemobile.theme.UiSpacing

internal val ProviderApi.label: String get() = when (this) {
    ProviderApi.CHAT -> "Chat"
    ProviderApi.RESPONSES -> "Responses"
    ProviderApi.GEMINI -> "Gemini"
    ProviderApi.ANTHROPIC -> "Anthropic"
}

@Composable
internal fun providerFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
)

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun ProviderIdentityFields(
    name: String, id: String, savedId: String?, automatic: Boolean, idError: String?, enabled: Boolean,
    onName: (String) -> Unit, onId: (String?) -> Unit,
) {
    ProviderFormGroup(title = "提供商", icon = AppSymbol.PROVIDERS) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 520.dp * LocalDensity.current.fontScale
            val nameField: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    value = name, onValueChange = onName, enabled = enabled, singleLine = true,
                    label = { Text("提供商名称") }, shape = MaterialTheme.shapes.medium,
                    colors = providerFieldColors(), modifier = modifier.testTag("provider-name").semantics { testTagsAsResourceId = true },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
            }
            val idField: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    value = id, onValueChange = onId, enabled = enabled, singleLine = true,
                    label = { Text("内部标识") }, shape = MaterialTheme.shapes.medium,
                    colors = providerFieldColors(), modifier = modifier.testTag("provider-id").semantics { testTagsAsResourceId = true },
                    isError = idError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    trailingIcon = {
                        if (automatic) {
                            Text("自动", Modifier.padding(horizontal = UiSpacing.inset),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        } else {
                            TextButton(enabled = enabled, onClick = { onId(null) }) { Text("跟随名称") }
                        }
                    },
                )
            }
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(UiSpacing.inset)) {
                nameField(Modifier.weight(1f))
                idField(Modifier.weight(1f))
            } else Column(verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                nameField(Modifier.fillMaxWidth())
                idField(Modifier.fillMaxWidth())
            }
        }
        when {
            idError != null -> Text(idError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            savedId != null && savedId != id -> Text(
                "保存后将更新路由，旧标识 $savedId 保留为别名。",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun ProviderApiPicker(selected: ProviderApi, enabled: Boolean, onSelect: (ProviderApi) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val columns = when {
            maxWidth >= 600.dp * scale -> 4
            maxWidth >= 268.dp * scale -> 2
            else -> 1
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            ProviderApi.entries.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                    row.forEach { api ->
                        val active = api == selected
                        val background by animateColorAsState(
                            if (active) colors.primaryContainer else colors.surfaceContainerHigh,
                            animationSpec = tween(UiMotion.fast), label = "provider-format",
                        )
                        Surface(
                            selected = active, enabled = enabled, onClick = { onSelect(api) },
                            color = background, contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.weight(1f).testTag("provider-api-${api.wire}").semantics { role = Role.RadioButton },
                        ) {
                            Row(
                                Modifier.heightIn(min = UiSpacing.touch).padding(horizontal = UiSpacing.inset, vertical = UiSpacing.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(api.label, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        when (api) {
                                            ProviderApi.CHAT -> "OpenAI"
                                            ProviderApi.RESPONSES -> "OpenAI"
                                            ProviderApi.GEMINI -> "Google"
                                            ProviderApi.ANTHROPIC -> "Messages"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    )
                                }
                                if (active) AppIcon(AppSymbol.CHECK, Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderAddressField(
    value: String, base: String, api: ProviderApi, enabled: Boolean, onChange: (String) -> Unit,
) {
    val invalid = value.isNotBlank() && base.isEmpty()
    OutlinedTextField(
        value = value, onValueChange = onChange, enabled = enabled, singleLine = true,
        label = { Text("API 地址") },
        placeholder = { Text(when (api) {
            ProviderApi.ANTHROPIC -> "https://api.anthropic.com"
            ProviderApi.GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
            else -> "https://api.example.com/v1"
        }) },
        isError = invalid,
        supportingText = {
            Text(
                when {
                    invalid -> "请检查 HTTPS、端口和路径，地址中不能含密钥"
                    base.isEmpty() -> "请求路径 ${api.endpoint}"
                    else -> "POST $base${api.endpoint}"
                },
                style = MaterialTheme.typography.labelMedium,
            )
        },
        shape = MaterialTheme.shapes.medium, colors = providerFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth().testTag("provider-base-url"),
    )
}

@Composable
internal fun ProviderModelSummaryRow(count: Int, available: Int, loading: Boolean, error: String, onSelect: () -> Unit) {
    Surface(onClick = onSelect, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(UiSpacing.medium),
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.inset), verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(AppSymbol.MODELS)
            Column(Modifier.weight(1f)) {
                Text("选择模型", style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        loading -> "正在读取模型目录…"
                        error.isNotBlank() -> error
                        count == 0 && available == 0 -> "填写连接信息后自动读取"
                        else -> "已选 $count · 目录 $available"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppIcon(AppSymbol.NEXT)
        }
    }
}
