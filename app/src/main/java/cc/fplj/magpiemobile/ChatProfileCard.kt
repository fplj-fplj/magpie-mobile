package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.core.ChatProfile
import cc.fplj.magpiemobile.theme.UiSpacing

@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.profileField(name: String) =
    testTag("chat-profile-$name").semantics { testTagsAsResourceId = true }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatProfileCard(
    viewModel: ChatProfileViewModel,
    profileState: ChatProfileUiState,
) {
    val form by viewModel.editor.collectAsStateWithLifecycle()
    val active = profileState.activeProfile
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var deleting by remember { mutableStateOf<ChatProfile?>(null) }
    var expanded by remember { mutableStateOf(false) }

    ContentCard(Modifier.profileField("card")) {
        Text("对话预设", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if (profileState.profiles.isNotEmpty()) {
            Box {
                Surface(
                    onClick = { expanded = true }, enabled = !form.editing,
                    modifier = Modifier.fillMaxWidth().profileField("choose"),
                    shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHighest,
                ) {
                    Row(Modifier.padding(UiSpacing.inset), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                            Text("当前预设 · ${active.name}", style = MaterialTheme.typography.titleMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(chatProfileParameterSummary(active), style = MaterialTheme.typography.bodySmall)
                        }
                        AppIcon(AppSymbol.DOWN, description = "切换预设")
                    }
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    profileState.profiles.forEach { profile ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(profile.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(profile.id, style = MaterialTheme.typography.labelSmall)
                                }
                            },
                            trailingIcon = {
                                if (active.id == profile.id) AppIcon(AppSymbol.CHECK, description = "当前预设")
                            },
                            onClick = { viewModel.selectProfile(profile.id); expanded = false },
                        )
                    }
                }
            }
            if (!form.editing) {
                chatProfilePromptPreview(active)?.let { prompt ->
                    Text(prompt, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (profileState.storageError.isNotEmpty()) {
            Text(profileState.storageError, color = colors.error, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { viewModel.retryReload() }) { Text("重试读取") }
        }

        if (form.editing) {
            ProfileEditor(
                form, profileState.canWriteProfiles, onChange = viewModel::changeField,
                onSave = { focus.clearFocus(); viewModel.submitEditor() },
                onCancel = {
                    focus.clearFocus()
                    viewModel.updateEditor(ChatProfileFormState())
                    viewModel.clearNotice()
                },
            )
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
                Button(
                    enabled = profileState.canWriteProfiles,
                    onClick = {
                        viewModel.clearNotice()
                        viewModel.updateEditor(ChatProfileFormState(editing = true))
                    },
                    shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = UiSpacing.touch),
                    contentPadding = PaddingValues(horizontal = UiSpacing.inset),
                ) {
                    AppIcon(AppSymbol.ADD)
                    Spacer(Modifier.width(UiSpacing.tiny))
                    Text("新建预设")
                }
                if (active != ChatProfile.DEFAULT) {
                    IconButton(
                        enabled = profileState.canWriteProfiles, onClick = {
                            viewModel.clearNotice()
                            viewModel.updateEditor(ChatProfileFormState.edit(active))
                        },
                    ) { AppIcon(AppSymbol.EDIT, description = "编辑预设") }
                    if (active.id != ChatProfile.DEFAULT.id) {
                        IconButton(enabled = profileState.canWriteProfiles, onClick = { deleting = active }) {
                            AppIcon(AppSymbol.DELETE, description = "删除预设")
                        }
                    }
                }
            }
        }
        val notice = profileState.error.ifEmpty { profileState.notice }
        if (notice.isNotEmpty()) {
            Text(notice, color = if (profileState.error.isNotEmpty()) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    deleting?.let { original ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除预设？") },
            text = { Text("删除「${original.name}」后将使用默认预设。已有聊天记录会保留。") },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            confirmButton = {
                Button(
                    enabled = profileState.canWriteProfiles,
                    onClick = {
                        viewModel.deleteProfile(original.id, original)
                        deleting = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text("确认删除") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditor(
    form: ChatProfileFormState,
    writable: Boolean,
    onChange: ((ChatProfileFormState) -> ChatProfileFormState) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    var more by remember(form.original) { mutableStateOf(form.original != null || form.topP != "1.0" || form.maxTokens.isNotEmpty()) }
    LaunchedEffect(form.error) {
        if (form.error == ChatProfileFormState.TOP_P_ERROR || form.error == ChatProfileFormState.TOKENS_ERROR) more = true
    }
    Column(Modifier.profileField("form"), verticalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
        OutlinedTextField(
            value = form.id,
            readOnly = form.original != null,
            onValueChange = { text -> onChange { if (it.original == null) it.copy(id = text) else it } },
            label = { Text("预设标识") },
            placeholder = { Text("例如 code-helper") },
            supportingText = if (form.original == null) ({
                Text("字母或数字开头，支持点、短横线和下划线，最多 64 个字符。")
            }) else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth().profileField("id"),
        )
        OutlinedTextField(
            value = form.name, onValueChange = { text -> onChange { it.copy(name = text) } },
            label = { Text("预设名称") }, placeholder = { Text("例如 编程助手") },
            singleLine = true, modifier = Modifier.fillMaxWidth().profileField("name"),
        )
        OutlinedTextField(
            value = form.prompt, onValueChange = { text -> onChange { it.copy(prompt = text) } },
            label = { Text("系统提示词") }, minLines = 2, maxLines = 4,
            modifier = Modifier.fillMaxWidth().profileField("prompt"),
        )
        val temperatureError = form.error == ChatProfileFormState.TEMPERATURE_ERROR
        OutlinedTextField(
            value = form.temperature, onValueChange = { text -> onChange { it.copy(temperature = text) } },
            label = { Text("采样温度 · 0 到 2") }, singleLine = true,
            isError = temperatureError,
            supportingText = if (temperatureError) ({ Text(form.error) }) else null,
            modifier = Modifier.fillMaxWidth().profileField("temperature"),
        )
        TextButton(onClick = { more = !more }, modifier = Modifier.heightIn(min = UiSpacing.touch)) {
            Text(if (more) "收起参数" else "更多参数")
            AppIcon(if (more) AppSymbol.UP else AppSymbol.DOWN)
        }
        if (more) {
            val probabilityError = form.error == ChatProfileFormState.TOP_P_ERROR
            OutlinedTextField(
                value = form.topP, onValueChange = { text -> onChange { it.copy(topP = text) } },
                label = { Text("Top-P · 0 到 1") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = probabilityError,
                supportingText = if (probabilityError) ({ Text(form.error) }) else null,
                modifier = Modifier.fillMaxWidth().profileField("top-p"),
            )
            val outputError = form.error == ChatProfileFormState.TOKENS_ERROR
            OutlinedTextField(
                value = form.maxTokens, onValueChange = { text -> onChange { it.copy(maxTokens = text) } },
                label = { Text("最大输出 Token") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = outputError,
                supportingText = { Text(if (outputError) form.error else "留空时由模型决定。") },
                modifier = Modifier.fillMaxWidth().profileField("max-tokens"),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            Button(
                enabled = form.canSubmit && writable,
                modifier = Modifier.heightIn(min = UiSpacing.touch).profileField("save"),
                shape = MaterialTheme.shapes.medium, onClick = onSave,
            ) { Text("保存预设") }
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = UiSpacing.touch)) { Text("取消") }
        }
    }
}
