package cc.fplj.magpiemobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.fplj.magpiemobile.core.*
import cc.fplj.magpiemobile.theme.UiSpacing
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun providerKeyFingerprint(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

/** Only nonsecret write-recovery flags are saveable. Password fields/drafts stay ephemeral. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ProvidersPanel(
    enabled: Boolean,
    operationBusy: Boolean = false,
    onBusyChanged: (Boolean) -> Unit = {},
    onProvidersChanged: () -> Unit,
    externalRevision: Int = 0,
    onExternalEditor: (() -> Unit)? = null,
    cacheViewModel: ProviderListCacheViewModel = androidx.lifecycle.viewmodel.compose.viewModel(),
) {
    val scope = rememberCoroutineScope()
    val connection = LocalProviderPanelConnection.current
    val providerOperations = remember(scope, connection) {
        ProviderOperationController(scope, acquireLease = connection::acquireLease)
    }
    val focus = LocalFocusManager.current
    val latestEnabled by rememberUpdatedState(enabled)
    val latestExternalRevision by rememberUpdatedState(externalRevision)
    var providers by remember { mutableStateOf<ProviderListSnapshot?>(null) }
    var listHealthy by remember { mutableStateOf(false) }
    var externalRefresh by remember { mutableStateOf(ProviderExternalRefreshState()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var addSheet by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var modelPickerOpen by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<ProviderEditSnapshot?>(null) }
    var manualId by remember { mutableStateOf<String?>(null) }
    var api by remember { mutableStateOf(ProviderApi.CHAT) }
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var nameTouched by remember { mutableStateOf(false) }
    val usedIds = remember(providers, snapshot) {
        providers?.providers.orEmpty().map { it.id }.toSet() - snapshot?.id.orEmpty()
    }
    val id = manualId ?: remember(name, baseUrl, usedIds) { ProviderIdentity.suggest(name, baseUrl, usedIds) }
    val idError = ProviderIdentity.error(id, snapshot?.id, usedIds)
    var localHttp by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptyList<String>()) }
    var modelOptions by remember { mutableStateOf(emptyList<ProviderModelSummary>()) }
    var policy by remember { mutableStateOf(ProviderEditorPolicy(true)) }
    var selectionMutation by remember { mutableStateOf(0) }
    val selectedModelEdit = remember(policy, selectionMutation, selected) { policy.editedModels() }
    var discoveryLoading by remember { mutableStateOf(false) }
    var discoveryDone by remember { mutableStateOf(false) }
    var discoveryError by remember { mutableStateOf("") }
    var catalogBaseAdopted by remember { mutableStateOf(false) }
    var retryCatalog by remember { mutableStateOf(0) }
    var operationSequence by remember { mutableStateOf(0L) }
    var catalogSequence by remember { mutableStateOf(0L) }
    var recovery by rememberSaveable(stateSaver = Saver<ProviderWriteRecoveryState, String>(
        save = { it.savedMarker() }, restore = { ProviderWriteRecoveryState.restore(it) },
    )) { mutableStateOf(ProviderWriteRecoveryState()) }
    val recoveryRequired = recovery.required
    val pendingProviderId = recovery.pendingProviderId.orEmpty()
    var confirmDisable by remember { mutableStateOf(false) }
    var serverPin by remember { mutableStateOf("") }
    var editorTab by rememberSaveable { mutableStateOf(0) }
    val editorScrolls = androidx.compose.runtime.key(open) { listOf(rememberScrollState(), rememberScrollState(), rememberScrollState()) }
    val providerStatus by connection.status.collectAsStateWithLifecycle()
    val sessionKey = if (enabled) providerStatus.providerSession else null
    val listReady = listHealthy && externalRefresh.isConfirmed(sessionKey, externalRevision)
    val canAddProvider = enabled && listReady && !busy && !operationBusy && !recoveryRequired

    // 导航守卫：busy、open (编辑Dialog打开) 或 recoveryRequired 时均锁住外层 Tab 切换
    val isLocked = busy || open || recoveryRequired
    LaunchedEffect(isLocked) {
        onBusyChanged(isLocked)
    }
    fun setBusy(value: Boolean) { busy = value }

    fun currentSession(): ProviderSessionKey? = if (latestEnabled) connection.currentSession() else null
    fun current(session: ProviderSessionKey?, sequence: Long): Boolean = session != null &&
        session == currentSession() && sequence == operationSequence
    fun listIsReady(): Boolean = listHealthy && externalRefresh.isConfirmed(currentSession(), latestExternalRevision)
    fun beginListRead(session: ProviderSessionKey, sequence: Long): ProviderExternalRefreshTicket? {
        if (!current(session, sequence)) return null
        val ticket = ProviderExternalRefreshTicket(session, latestExternalRevision)
        val started = externalRefresh.readStarted(ticket, currentSession(), latestExternalRevision)
        if (started.attempted != ticket) return null
        externalRefresh = started
        return ticket
    }
    fun listReadCurrent(ticket: ProviderExternalRefreshTicket, sequence: Long): Boolean =
        current(ticket.session, sequence) && ticket.isCurrent(currentSession(), latestExternalRevision)
    fun errorText(e: Exception): String = when (e) {
        is ProviderAlreadyExistsException -> "标识已被占用，请刷新列表并编辑已有提供商，或在配置中修改内部标识。"
        is ProviderRevisionConflictException -> "配置已变化，请重新打开编辑；没有覆盖新配置。"
        is ProviderConfigurationUnreadableException -> "核心配置文件异常，写入暂停；请保留文件并排查。"
        is ProviderUnsupportedException -> "此类型暂不支持基础编辑，原配置保持。"
        is ProviderEditPreconditionException -> "尚未修改字段，或编辑版本已过期。"
        is ManagementExecutionUnknown -> "保存结果待核对，请点击“核对保存结果”；不会自动再次提交。"
        is ManagementHttpException -> "请求失败：HTTP " + e.httpCode
        is IllegalArgumentException -> e.message ?: "请检查表单字段"
        else -> "操作失败，请重试读取；不会自动重复保存。"
    }
    fun close() {
        key = ""
        showKey = false
        modelPickerOpen = false
        catalogBaseAdopted = false
        open = false
        confirmDisable = false
    }
    fun retireRecoveredEditor() {
        // A list has no editable revision. Reopen from it instead of submitting the old draft.
        ++catalogSequence
        close()
        addSheet = false
        snapshot = null; manualId = null; name = ""; baseUrl = ""; serverPin = ""
        nameTouched = false; localHttp = false; manual = false
        selected = emptyList(); modelOptions = emptyList(); manualText = ""
        policy = ProviderEditorPolicy(true); selectionMutation++
        discoveryLoading = false; discoveryDone = false; discoveryError = ""; editorTab = 0
    }
    fun refresh(force: Boolean = false) {
        if (!latestEnabled || busy || sessionKey == null || sessionKey != connection.currentSession()) return
        val session = sessionKey; val sequence = ++operationSequence; val pendingAtStart = recovery
        listHealthy = false; setBusy(true)
        scope.launch {
            var readTicket: ProviderExternalRefreshTicket? = null
            try {
                val ticket = beginListRead(session, sequence) ?: return@launch
                readTicket = ticket
                val externalRead = externalRefresh.needsConfirmation(session, ticket.revision)
                // force=true alone may join an older in-flight read. Start a new generation.
                if (externalRead) cacheViewModel.invalidate()
                val fetch: suspend () -> ProviderListSnapshot = {
                    withProviderRequest(session, acquireLease = connection::acquireLease) { it.getProviders() }
                }
                val result = pendingAtStart.read(cacheViewModel, session, sequence, force || externalRead, fetch)
                if (!listReadCurrent(ticket, sequence)) return@launch
                val resolved = result.resolve(
                    currentSession = currentSession(),
                    currentSequence = operationSequence,
                    currentRecovery = recovery,
                    editorOpen = open,
                ) ?: return@launch
                providers = result.snapshot; listHealthy = !result.snapshot.hasFileError
                if (listHealthy) {
                    externalRefresh = externalRefresh.readConfirmed(ticket, currentSession(), latestExternalRevision)
                }
                recovery = resolved.recovery
                if (resolved.recoveryChecked) {
                    if (resolved.retireEditor) retireRecoveredEditor()
                    message = "已核对保存结果，请从当前列表重新打开提供商。"
                    onProvidersChanged()
                } else {
                    message = if (listHealthy) "" else "提供商文件异常，写入暂停"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (readTicket?.let { listReadCurrent(it, sequence) } == true) {
                    listHealthy = false; message = "列表读取失败：" + errorText(e)
                }
            }
            finally { if (sequence == operationSequence) setBusy(false) }
        }
    }
    fun newProvider(template: ProviderAddTemplate) {
        if (!listIsReady() || recoveryRequired || busy || operationBusy) return
        snapshot = null; manualId = null; api = template.api
        name = template.name; baseUrl = template.baseUrl; key = ""; serverPin = ""
        nameTouched = template.baseUrl.isNotEmpty(); localHttp = false; manual = false; showKey = false
        selected = emptyList(); modelOptions = emptyList(); policy = ProviderEditorPolicy(true)
        discoveryDone = false; discoveryError = ""; message = ""; manualText = ""; editorTab = 0
        modelPickerOpen = false; catalogBaseAdopted = false
        open = true
    }
    LaunchedEffect(enabled, sessionKey) {
        // A new session must be allowed to load even while an invalidated old worker unwinds.
        ++operationSequence
        listHealthy = false
        setBusy(false)
        if (!enabled || sessionKey == null) { key = ""; discoveryLoading = false; message = "核心已断开，草稿名称、地址与选择已保留；重连后请补充密钥" }
        else refresh(force = false)
    }
    LaunchedEffect(enabled, sessionKey, externalRevision, open, busy) {
        if (enabled && sessionKey != null && externalRefresh.needsConfirmation(sessionKey, externalRevision)) {
            listHealthy = false
            if (open && !busy && !recoveryRequired && externalRefresh.needsAttempt(sessionKey, externalRevision)) {
                message = "外部配置已变化；当前草稿已保留，关闭编辑后将刷新提供商列表。"
            }
        }
        if (externalRefresh.automaticTicket(enabled, sessionKey, externalRevision, open, busy) != null) {
            refresh(force = true)
        }
    }
    val normalized = try { ProviderBaseUrl.normalize(baseUrl, api) } catch (_: Exception) { "" }
    val newOriginNeedsKey = snapshot != null && key.isBlank() && normalized.isNotEmpty() && run {
        val old = java.net.URI(snapshot!!.chatUrl); val next = java.net.URI(normalized)
        fun port(uri: java.net.URI): Int = if (uri.port != -1) uri.port else if (uri.scheme == "https") 443 else 80
        old.scheme != next.scheme || old.host != next.host || port(old) != port(next)
    }
    val keyFingerprint = remember(key) { providerKeyFingerprint(key) }
    val normalizedServerPin = ProviderCatalogSyncPolicy.normalizedServerPin(serverPin)
    val serverPinError = ProviderCatalogSyncPolicy.serverPinError(baseUrl, serverPin)
    val modelPickerEntries = remember(modelOptions, selected, busy, name) {
        (modelOptions.map { it.id } + selected)
            .distinct()
            .map { modelId ->
                val summary = modelOptions.firstOrNull { it.id == modelId }
                ModelPickerEntry(
                    id = modelId,
                    displayName = summary?.name?.ifBlank { modelId } ?: modelId,
                    providerName = name,
                    detail = if (summary == null) "当前目录未返回，仍保留已保存选择" else modelId,
                    enabled = !busy,
                )
            }
    }
    fun applyModelSelection(nextIds: Set<String>) {
        val current = selected.toSet()
        (current - nextIds).forEach { policy.toggle(it, false) }
        (nextIds - current).forEach { policy.toggle(it, true) }
        selected = modelPickerEntries.map { it.id }.filter { it in nextIds } +
            nextIds.filter { requested -> modelPickerEntries.none { it.id == requested } }
        selectionMutation++
        manualText = selected.joinToString("\n")
    }
    LaunchedEffect(open, api, normalized, keyFingerprint, localHttp, normalizedServerPin, sessionKey, snapshot?.revision, retryCatalog) {
        val sequence = ++catalogSequence
        discoveryLoading = false; discoveryDone = false; discoveryError = serverPinError.orEmpty()
        if (!open || !enabled || sessionKey == null || normalized.isEmpty() || newOriginNeedsKey ||
            normalizedServerPin == null || serverPinError != null
        ) return@LaunchedEffect
        if (snapshot == null && !nameTouched) name = ProviderBaseUrl.suggestName(baseUrl)
        if (normalized.startsWith("http://") && !localHttp) {
            discoveryError = "本机服务需在高级页开启本机 HTTP"
            return@LaunchedEffect
        }
        val requestedApi = api
        val requestedCanonicalBaseUrl = normalized
        val requestedKeyFingerprint = keyFingerprint
        val requestedLocalHttp = localHttp
        val requestedServerPin = normalizedServerPin
        val requestedProviderId = snapshot?.id
        val requestedRevision = snapshot?.revision
        val requestedBaseForm = baseUrl
        val requestedKey = key
        fun requestIsCurrent(): Boolean = ProviderCatalogSyncPolicy.requestIsCurrent(
            requestedSequence = sequence,
            requestedApi = requestedApi, currentApi = api,
            currentSequence = catalogSequence,
            requestedCanonicalBaseUrl = requestedCanonicalBaseUrl,
            currentBaseUrl = baseUrl,
            requestedKeyFingerprint = requestedKeyFingerprint,
            currentKeyFingerprint = providerKeyFingerprint(key),
            requestedLocalHttp = requestedLocalHttp,
            currentLocalHttp = localHttp,
            requestedServerPin = requestedServerPin,
            currentServerPin = serverPin,
            requestedProviderId = requestedProviderId,
            currentProviderId = snapshot?.id,
            requestedRevision = requestedRevision,
            currentRevision = snapshot?.revision,
            editorOpen = open,
            sessionCurrent = latestEnabled && sessionKey == connection.currentSession(),
        )
        discoveryLoading = true
        try {
            delay(1000) // settle URL/credential/pin changes before checking the current draft
            if (!requestIsCurrent()) return@LaunchedEffect
            val catalog = withProviderRequest(sessionKey, acquireLease = connection::acquireLease) { client ->
                // The IO worker may have waited while an input callback fenced this draft.
                if (!requestIsCurrent()) throw CancellationException("Model directory draft changed")
                val activeRequest = ProviderModelDiscoveryRequest(
                    requestedBaseForm, requestedKey, requestedProviderId, requestedRevision, requestedLocalHttp,
                    serverPin = requestedServerPin, api = requestedApi,
                )
                try { client.discoverModels(activeRequest) } finally { activeRequest.clearSecret() }
            }
            val requestStillCurrent = requestIsCurrent()
            if (requestStillCurrent) {
                ProviderCatalogSyncPolicy.adoptedBaseUrl(
                    requestedCanonicalBaseUrl = requestedCanonicalBaseUrl,
                    currentBaseUrl = baseUrl,
                    returnedBaseUrl = catalog.baseUrl,
                    requestStillCurrent = true,
                    alreadyAdopted = catalogBaseAdopted, api = requestedApi,
                )?.let { adopted ->
                    catalogBaseAdopted = true
                    baseUrl = adopted
                }
                modelOptions = catalog.models; selected = policy.applyCatalog(catalog.models.map { it.id })
                manualText = selected.joinToString("\n"); discoveryDone = true
                if (catalog.models.isEmpty()) discoveryError = "目录为空；可检查凭据权限，或打开高级设置补充模型ID。"
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (requestIsCurrent()) discoveryError = if (e is ProviderModelDiscoveryException) e.message ?: "无法读取模型目录" else "目录读取失败，请重试读取；没有修改配置。"
        } finally { if (sequence == catalogSequence) discoveryLoading = false }
    }
    fun submit() {
        if (busy || operationBusy || recoveryRequired || !listIsReady() || !latestEnabled || sessionKey == null) return
        val session = sessionKey; val sequence = ++operationSequence
        val initial = snapshot; val inputKey = key; val inputName = name; val inputId = id; val inputApi = api
        val inputUrl = baseUrl; val inputModels = selected; val editedModels = policy.editedModels(); val allow = localHttp; val inputPin = serverPin
        setBusy(true)
        try {
            providerOperations.launch(session, onFinished = {
                if (sequence == operationSequence) setBusy(false)
            }) {
                var confirmed = false
                try {
                    // Validate locally before any network call. A typo does not erase the password field.
                    // Mutable one-shot drafts only exist in a worker block and are always cleared.
                    request {
                        if (initial == null) {
                            val draft = ProviderCreateDraft(inputId, inputName, inputUrl, inputKey, inputModels, allow, inputPin, inputApi)
                            try { draft.validate() } finally { draft.clearSecret() }
                        } else {
                            val draft = ProviderEditDraft(initial, inputName, inputUrl, inputKey, editedModels, allow, inputPin, inputApi, inputId)
                            try { draft.validate() } finally { draft.clearSecret() }
                        }
                    }
                    if (!current(session, sequence)) return@launch
                    write(
                        cache = cacheViewModel,
                        session = session,
                        onPending = {
                            if (!current(session, sequence)) throw CancellationException("Provider session changed")
                            recovery = ProviderWriteRecoveryState(inputId); key = ""
                        },
                    ) { client ->
                        if (initial == null) {
                            val draft = ProviderCreateDraft(inputId, inputName, inputUrl, inputKey, inputModels, allow, inputPin, inputApi)
                            try { client.create(draft) } finally { draft.clearSecret() }
                        } else {
                            val draft = ProviderEditDraft(initial, inputName, inputUrl, inputKey, editedModels, allow, inputPin, inputApi, inputId)
                            try { client.edit(draft) } finally { draft.clearSecret() }
                        }
                    }
                    confirmed = true
                    if (current(session, sequence)) {
                        recovery = ProviderWriteRecoveryState(); close(); onProvidersChanged()
                        message = "已保存；正在自动刷新目录，尚未验证真实推理"
                        val ticket = beginListRead(session, sequence) ?: return@launch
                        listHealthy = false
                        val latest = cacheViewModel.readForRecovery(session) {
                            withProviderRequest(session, acquireLease = connection::acquireLease) { it.getProviders() }
                        }
                        if (listReadCurrent(ticket, sequence)) {
                            providers = latest; listHealthy = !latest.hasFileError; message = "配置已保存"
                            if (listHealthy) {
                                externalRefresh = externalRefresh.readConfirmed(ticket, currentSession(), latestExternalRevision)
                            }
                        }
                    }
                } catch (e: CancellationException) { throw e } // pending nonsecret marker survives cancellation/recreation
                catch (e: Exception) {
                    if (current(session, sequence)) {
                        if (confirmed) { recovery = ProviderWriteRecoveryState(); listHealthy = false; message = "保存已确认，但刷新失败；请重新读取，勿再保存。" }
                        else { if (e !is ManagementExecutionUnknown) recovery = ProviderWriteRecoveryState(); message = errorText(e) }
                    }
                }
            }
        } catch (_: CancellationException) {
            setBusy(false)
            message = "核心连接已变化，请重新读取提供商后再保存。"
        } catch (e: Exception) {
            setBusy(false)
            message = errorText(e)
        }
    }
    fun openProvider(provider: ProviderSummary) {
        if (!listIsReady() || busy || operationBusy || recoveryRequired) return
        if (!provider.editable) { onExternalEditor?.invoke(); return }
        val session = sessionKey ?: return; val sequence = ++operationSequence; setBusy(true)
        try {
            providerOperations.launch(session, onFinished = {
                if (sequence == operationSequence) setBusy(false)
            }) {
                try {
                    val edit = request { it.editable(provider.id) }
                    if (current(session, sequence)) {
                        val shownBase = runCatching { ProviderBaseUrl.storedBaseFormValue(edit.chatUrl, edit.api) }.getOrDefault(edit.chatUrl)
                        snapshot = edit; manualId = edit.id; api = edit.api; name = edit.name; baseUrl = shownBase; key = ""; serverPin = edit.serverPin
                        nameTouched = true; localHttp = edit.chatUrl.startsWith("http://")
                        manual = false; editorTab = 0; showKey = false
                        policy = ProviderEditorPolicy(false, edit.modelIds, edit.noModels); selected = edit.modelIds
                        modelOptions = provider.models; manualText = selected.joinToString("\n"); message = ""
                        modelPickerOpen = false
                        catalogBaseAdopted = false
                        open = true
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (current(session, sequence)) message = errorText(e) }
            }
        } catch (_: CancellationException) {
            setBusy(false)
            message = "核心连接已变化，请重新读取提供商。"
        } catch (e: Exception) {
            setBusy(false)
            message = errorText(e)
        }
    }
    if (enabled || recoveryRequired) {
        ProviderDirectory(
            providers = providers?.providers.orEmpty(),
            listReady = listReady, loading = busy && !open,
            allowRefresh = enabled && !busy, allowEdit = canAddProvider,
            browserAvailable = onExternalEditor != null,
            recoveryRequired = recoveryRequired,
            message = if (recoveryRequired) {
                "有待核对的保存结果（$pendingProviderId），核对后可继续编辑。"
            } else message,
            onRefresh = { refresh(force = true) }, onAdd = { addSheet = true }, onOpen = ::openProvider,
        )
    }
    ProviderAddSheet(
        visible = addSheet,
        onDismiss = { addSheet = false },
        onSelect = { template ->
            addSheet = false
            newProvider(template)
        },
    )
    FullScreenDialog(visible = open, dismissEnabled = !busy, onDismissRequest = {
        if (busy) false else { close(); true }
    }) {
        Surface(
            Modifier
                .fillMaxSize()
                .testTag("provider-editor-surface")
                .semantics { testTagsAsResourceId = true },
        ) {
            Column(
                Modifier.fillMaxSize().paperAtmosphere()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                        ),
                    )
                    .padding(horizontal = UiSpacing.medium),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconButton(enabled = !busy, onClick = ::close) { AppIcon(AppSymbol.BACK, description = "返回提供商列表") }
                    ProviderAvatar(
                        name = name.ifBlank {
                            providerAddTemplates.firstOrNull { it.id == id }?.name ?: "新提供商"
                        },
                        size = 40.dp,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            name.ifBlank { "添加提供商" },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (snapshot == null) "新建连接 · ${api.label}" else "编辑连接 · ${api.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                ProviderEditorTabs(selected = editorTab, onSelect = { editorTab = it })
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(editorScrolls[editorTab])
                        .padding(top = UiSpacing.medium, bottom = UiSpacing.small),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.medium),
                ) {
                    when (editorTab) {
                        0 -> {
                            ProviderIdentityFields(
                                name = name, id = id, savedId = snapshot?.id,
                                automatic = manualId == null, idError = idError, enabled = !busy,
                                onName = { name = it; nameTouched = true },
                                onId = { manualId = it },
                            )
                            ProviderFormGroup(title = "API 调用方式", icon = AppSymbol.ROUTE) {
                                ProviderApiPicker(api, enabled = !busy) { next ->
                                    if (next != api && !busy) {
                                        ++catalogSequence
                                        catalogBaseAdopted = false
                                        discoveryDone = false
                                        discoveryLoading = false
                                        discoveryError = ""
                                        modelOptions = emptyList()
                                        selected = policy.applyCatalog(emptyList())
                                        manualText = selected.joinToString("\n")
                                        // Strip a pasted method before switching protocols.
                                        baseUrl = ProviderBaseUrl.switchApi(baseUrl, api, next)
                                        api = next
                                    }
                                }
                                ProviderAddressField(baseUrl, normalized, api, !busy) {
                                    baseUrl = it
                                    catalogBaseAdopted = false
                                }
                                ProviderApiKeyField(
                                    value = key,
                                    onValueChange = { key = it },
                                    enabled = !busy,
                                    creating = snapshot == null,
                                    showKey = showKey,
                                    onShowKeyChange = { showKey = it },
                                )
                                Text(
                                    "填写后自动读取模型目录。密钥保存在本机，可选入加密备份。",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (newOriginNeedsKey) {
                                    Text(
                                        "服务来源已改变，请填写新密钥。",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                            ProviderModelSummaryRow(selected.size, modelOptions.size, discoveryLoading, discoveryError) {
                                editorTab = 1
                            }
                        }
                        1 -> {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("选择模型", style = MaterialTheme.typography.headlineSmall)
                                    Text(
                                        "将启用 ${selected.size} · ${modelOptions.size} 可发现",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    enabled = !busy && !discoveryLoading,
                                    onClick = { focus.clearFocus(); retryCatalog++ },
                                ) { Text("刷新目录") }
                            }
                            ModelSelectionField(
                                displayName = when {
                                    selected.isEmpty() -> "选择要启用的模型"
                                    selected.size == 1 -> selected.single()
                                    else -> "当前选择 ${selected.size} 个模型"
                                },
                                enabled = !busy,
                                onClick = { modelPickerOpen = true },
                                supportingText = if (discoveryLoading) "正在刷新目录"
                                else "打开模型目录，搜索并多选",
                                modifier = Modifier
                                    .testTag("provider-model-selector")
                                    .semantics { testTagsAsResourceId = true },
                            )
                            ProviderFormGroup(
                                title = "当前选择的模型",
                                supporting = when {
                                    discoveryLoading -> "正在读取提供商返回的模型目录…"
                                    discoveryError.isNotEmpty() -> discoveryError
                                    selected.isEmpty() -> "当前草稿未选择模型。"
                                    else -> "点选卡片调整模型；保存后生效。"
                                },
                            ) {
                                if (selected.isEmpty()) {
                                    Button(
                                        onClick = { modelPickerOpen = true },
                                        enabled = !busy && modelPickerEntries.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        AppIcon(AppSymbol.ADD)
                                        Spacer(Modifier.width(UiSpacing.small))
                                        Text("打开模型目录")
                                    }
                                } else {
                                    selected.sorted().forEach { model ->
                                        val summary = modelOptions.firstOrNull { it.id == model }
                                        ProviderModelChoiceRow(
                                            modelId = model,
                                            displayName = summary?.name?.ifBlank { model } ?: model,
                                            available = summary != null,
                                            selected = true,
                                            enabled = !busy,
                                            onToggle = { checked ->
                                                applyModelSelection(
                                                    if (checked) selected.toSet() + model
                                                    else selected.toSet() - model,
                                                )
                                            },
                                        )
                                    }
                                }
                                if (modelPickerEntries.isEmpty() && !discoveryLoading) {
                                    Text(
                                        "检查连接信息并刷新目录，或在“高级”页手动补充模型 ID。",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        2 -> {
                            ProviderFormGroup(title = "连接选项", icon = AppSymbol.TUNE) {
                                ProviderSwitchRow(
                                    checked = localHttp,
                                    onCheckedChange = { localHttp = it },
                                    enabled = !busy,
                                    title = "允许本机 HTTP",
                                    description = "仅用于 127.0.0.1 或 [::1] 的本地服务。",
                                )
                                ProviderSwitchRow(
                                    checked = manual,
                                    onCheckedChange = { manual = it },
                                    enabled = !busy,
                                    title = "手动补充模型 ID",
                                    description = "当提供商没有标准模型目录时使用。",
                                )
                                if (manual) {
                                    OutlinedTextField(
                                        value = manualText,
                                        onValueChange = {
                                            if (!busy) {
                                                manualText = it
                                                selected = policy.manual(
                                                    it.split(',', '\n')
                                                        .map(String::trim)
                                                        .filter(String::isNotEmpty),
                                                )
                                                selectionMutation++
                                            }
                                        },
                                        enabled = !busy,
                                        minLines = 3,
                                        label = { Text("模型 ID，每行一个") },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("provider-manual-models")
                                            .semantics { testTagsAsResourceId = true },
                                    )
                                }
                            }
                            ProviderFormGroup(
                                title = "传输安全", icon = AppSymbol.KEY,
                                supporting = "证书指纹用于固定自定义服务的 TLS 证书。",
                            ) {
                                OutlinedTextField(
                                    value = serverPin,
                                    onValueChange = { nextPin ->
                                        if (!busy && serverPin != nextPin) {
                                            // Fence callbacks now, before LaunchedEffect can recompose/cancel.
                                            ++catalogSequence
                                            discoveryLoading = false; discoveryDone = false; discoveryError = ""
                                            serverPin = nextPin
                                            // Also restart after equivalent or changed-then-restored pin edits.
                                            retryCatalog++
                                        }
                                    },
                                    enabled = !busy,
                                    singleLine = true,
                                    shape = MaterialTheme.shapes.medium, colors = providerFieldColors(),
                                    label = { Text("服务器证书 SHA-256 指纹") },
                                    isError = serverPinError != null,
                                    supportingText = { Text(serverPinError ?: "可选 · 64 位小写十六进制；留空使用系统 TLS 证书校验。") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("provider-server-pin")
                                        .semantics { testTagsAsResourceId = true },
                                )
                            }
                        }
                    }
                    if (message.isNotEmpty()) {
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .testTag("provider-editor-footer")
                        .semantics { testTagsAsResourceId = true }
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                                .union(WindowInsets.ime.only(WindowInsetsSides.Bottom)),
                        )
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
                ) {
                    Text(
                        when {
                            busy -> "正在处理…"
                            recoveryRequired -> "等待核对保存结果"
                            snapshot == null -> "保存连接后可测试所选模型"
                            else -> "连通测试只使用已保存的配置和模型"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProviderConnectivityTestButton(
                            enabled = enabled && !operationBusy && !busy && listReady && !recoveryRequired,
                            owner = sessionKey?.owner,
                            providerId = snapshot?.id,
                            providerName = name.ifBlank { "提供商" },
                            testModels = savedEnabledProviderModelIds(
                                providers?.providers?.firstOrNull { it.id == snapshot?.id },
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = enabled && !operationBusy && !busy && listReady &&
                                !recoveryRequired && normalized.isNotEmpty() &&
                                idError == null && name.isNotBlank() && serverPinError == null &&
                                (localHttp || !normalized.startsWith("http://")) &&
                                !newOriginNeedsKey && !discoveryLoading &&
                                (snapshot != null || key.isNotBlank()) &&
                                (selected.isNotEmpty() || selectedModelEdit?.isEmpty() == true ||
                                    (snapshot != null && selectedModelEdit == null)) &&
                                (snapshot != null || discoveryDone || manual),
                            onClick = {
                                focus.clearFocus()
                                if (selected.isEmpty() && selectedModelEdit?.isEmpty() == true) {
                                    confirmDisable = true
                                } else {
                                    submit()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("provider-save")
                                .semantics { testTagsAsResourceId = true },
                        ) {
                            Text(if (busy) "保存中…" else "保存连接")
                        }
                    }
                }
            }
        }
    }
    ModelSelectionSheet(
        visible = modelPickerOpen,
        groups = listOf(
            ModelPickerGroup(
                id = "provider-${id.ifBlank { "new" }}",
                title = name.ifBlank { "当前提供商" },
                entries = modelPickerEntries,
            ),
        ),
        selectedIds = selected.toSet(),
        onDismissRequest = { modelPickerOpen = false },
        onSelectionChange = ::applyModelSelection,
        title = "选择提供商模型",
        confirmLabel = "应用",
    )
    if (confirmDisable) AlertDialog(onDismissRequest = { confirmDisable = false }, title = { Text("禁用全部模型？") }, text = { Text("此操作会明确禁用该提供商的全部模型，不是获取目录失败。") },
        confirmButton = { TextButton(colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error), onClick = { confirmDisable = false; submit() }) { Text("确认禁用并保存") } }, dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("返回选择") } })
}

/** Keep the clipboard provider and text field out of the large panel's generated method. */
@Composable
private fun ProviderApiKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    creating: Boolean,
    showKey: Boolean,
    onShowKeyChange: (Boolean) -> Unit,
) {
    val sensitiveClipboard = rememberSensitiveClipboardManager()
    val focus = LocalFocusManager.current
    CompositionLocalProvider(LocalClipboardManager provides sensitiveClipboard) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = providerFieldColors(),
            label = { Text(if (creating) "API 密钥" else "新密钥（留空保留现有密钥）") },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = { onShowKeyChange(!showKey) }) {
                    Text(if (showKey) "隐藏" else "显示")
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().testTag("provider-api-key"),
        )
    }
}
