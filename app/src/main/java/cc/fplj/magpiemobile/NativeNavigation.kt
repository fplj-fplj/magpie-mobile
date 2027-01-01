package cc.fplj.magpiemobile

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cc.fplj.magpiemobile.core.EnginePaths
import cc.fplj.magpiemobile.core.GatewayEngineController
import cc.fplj.magpiemobile.preferences.AppPage
import cc.fplj.magpiemobile.theme.UiSpacing
import cc.fplj.magpiemobile.theme.UiMotion

private data class DashboardRoute(val page: AppPage, val section: GatewaySection? = null) {
    val saveableKey: String get() = page.name + "/" + (section?.name ?: "HOME")
}

private fun dashboardBackTarget(route: DashboardRoute): DashboardRoute? = when {
    route.section != null -> DashboardRoute(route.page)
    route.page != AppPage.GATEWAY -> DashboardRoute(AppPage.GATEWAY)
    else -> null
}

private fun dashboardMotion(from: DashboardRoute, to: DashboardRoute): PageMotionDirection = when {
    from.page == to.page && from.section == null && to.section != null -> PageMotionDirection.Forward
    from.page == to.page && from.section != null && to.section == null -> PageMotionDirection.Backward
    from.page == to.page -> PageMotionDirection.TabForward
    to.page.ordinal > from.page.ordinal -> PageMotionDirection.TabForward
    else -> PageMotionDirection.TabBackward
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Dashboard(
    layout: EnginePaths.Layout,
    appShell: AppShellViewModel,
    notificationNotice: String,
    onAllowNotifications: () -> Unit,
    onRetryCoreConnection: () -> Unit,
    onStartGateway: () -> Unit,
    onStopGateway: () -> Unit,
) {
    val context = LocalContext.current
    val compactHeight = LocalConfiguration.current.screenHeightDp < 480
    val imeVisible = WindowInsets.isImeVisible
    val scope = rememberCoroutineScope()
    val shell by appShell.state.collectAsStateWithLifecycle()
    val gateway by GatewayRuntime.status.collectAsStateWithLifecycle()
    val connection by NativeCoreSession.status.collectAsStateWithLifecycle()
    val stopping by GatewayRuntime.stopping.collectAsStateWithLifecycle()
    val chatViewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val chat by chatViewModel.state.collectAsStateWithLifecycle()
    val keysViewModel: GatewayKeysViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val keysState by keysViewModel.state.collectAsStateWithLifecycle()
    val usageViewModel: UsageViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val usageState by usageViewModel.state.collectAsStateWithLifecycle()
    val routingViewModel: RoutingViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val routingState by routingViewModel.state.collectAsStateWithLifecycle()
    val keyPoolViewModel: KeyPoolViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val keyPoolState by keyPoolViewModel.state.collectAsStateWithLifecycle()
    val profileViewModel: ChatProfileViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val profileState by profileViewModel.state.collectAsStateWithLifecycle()
    val pluginImporter = remember(context) { PluginImporter(context.applicationContext) }
    val officialPlugins: PluginManagementViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = viewModelFactory {
        initializer { PluginManagementViewModel(savedState = createSavedStateHandle(),
            reconcileImports = { snapshot -> withContext(Dispatchers.IO) { pluginImporter.reconcile(snapshot) } },
            removeImport = { spec, snapshot -> withContext(Dispatchers.IO) { pluginImporter.removeIfUnreferenced(spec, snapshot) } },
            rejectImport = { spec -> withContext(Dispatchers.IO) { pluginImporter.markRejected(spec) } }) }
    })
    val pluginsState by officialPlugins.state.collectAsStateWithLifecycle()
    val stabilityViewModel: StabilityViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val stabilityState by stabilityViewModel.state.collectAsStateWithLifecycle()
    val externalEditor: ExternalEditorViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val externalState by externalEditor.state.collectAsStateWithLifecycle()
    val providerCache: ProviderListCacheViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val appUpdateViewModel: AppUpdateViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    var providerBusy by remember { mutableStateOf(false) }
    AppUpdateInstallHandler(
        viewModel = appUpdateViewModel,
        enabled = shell.page == AppPage.MORE,
        appIdle = {
            val currentChat = chatViewModel.state.value
            val currentPlugins = officialPlugins.state.value
            val currentUsage = usageViewModel.state.value
            currentChat.ready && !currentChat.busy && !currentChat.sending &&
                !appShell.state.value.loadingModels && !providerBusy &&
                !currentPlugins.loading && !currentPlugins.busy && !currentPlugins.pending &&
                !currentPlugins.authBusy && currentPlugins.authWorkers == 0 &&
                !externalEditor.state.value.opening && !externalEditor.awaitingReturn &&
                !keysViewModel.state.value.loading && !currentUsage.busy
        },
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, externalEditor, providerCache, appShell, officialPlugins) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && externalEditor.awaitingReturn) scope.launch {
                providerCache.invalidate()
                if (externalEditor.returned()) { officialPlugins.refresh(); appShell.refreshModels() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun openBrowserEditor() = externalEditor.open { link ->
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    }

    SideEffect {
        officialPlugins.onChanged = {
            scope.launch { providerCache.invalidate(); appShell.refreshModels() }
        }
    }
    var gatewaySectionName by rememberSaveable { mutableStateOf<String?>(null) }
    var moreSectionName by rememberSaveable { mutableStateOf<String?>(null) }
    var chatSettings by rememberSaveable { mutableStateOf(false) }
    val sectionName = when (shell.page) {
        AppPage.GATEWAY -> gatewaySectionName
        AppPage.MORE -> moreSectionName
        else -> null
    }
    val chatPage = shell.page == AppPage.CHAT
    val section = GatewaySection.entries.firstOrNull { it.name == sectionName }
    val route = DashboardRoute(shell.page, section)
    val pageStates = rememberSaveableStateHolder()
    val running = gateway.phase == GatewayEngineController.Phase.RUNNING
    val clientReady = running && !stopping && connection.ready
    val owner = if (clientReady) NativeCoreSession.providerSessionId() else null
    val liveSession = if (clientReady) connection.providerSession else null
    val visibleKeysState = keysState.takeIf { it.session == liveSession } ?: GatewayKeysUiState(session = liveSession)
    val catalogSession = shell.catalogSession?.takeIf { shell.catalogValid && it == liveSession }
    val catalogShell = if (shell.catalogValid && catalogSession == null) shell.copy(
        catalogValid = false, modelsNotice = "核心连接已变化，模型目录尚未确认。",
    ) else shell
    val confirmedModel = shell.selectedModel.takeIf { selected ->
        catalogSession != null && !shell.loadingModels && shell.models.any { it.id == selected }
    }.orEmpty()
    val pluginSession = liveSession
    LaunchedEffect(liveSession) { appShell.connectionChanged() }
    LaunchedEffect(pluginSession) { officialPlugins.attach(pluginSession) }
    LaunchedEffect(section, pluginSession) {
        if (section == GatewaySection.PLUGINS && pluginSession != null && !officialPlugins.state.value.loading && !officialPlugins.state.value.busy) {
            officialPlugins.refresh()
        }
    }

    fun selectConfirmedModel(id: String, expected: ProviderSessionKey) {
        if (!chatViewModel.state.value.sending && appShell.isConfirmedModel(id, expected)) {
            appShell.selectModel(id)
        }
    }

    fun openSection(destination: GatewaySection) {
        if (destination == GatewaySection.USAGE && clientReady && !usageViewModel.state.value.loading) {
            usageViewModel.refresh(usageViewModel.state.value.requestLimit)
        }
        if (shell.page == AppPage.MORE) moreSectionName = destination.name
        else gatewaySectionName = destination.name
    }
    fun back(): Boolean {
        if (providerBusy) return false
        when {
            shell.page == AppPage.GATEWAY && section != null -> gatewaySectionName = null
            shell.page == AppPage.MORE && section != null -> moreSectionName = null
            else -> {
                gatewaySectionName = null
                appShell.selectPage(AppPage.GATEWAY)
            }
        }
        return true
    }
    LaunchedEffect(liveSession) { keysViewModel.attach(liveSession) }
    LaunchedEffect(clientReady, owner) {
        usageViewModel.attach(owner)
        if (clientReady) {
            usageViewModel.refresh(usageViewModel.state.value.requestLimit)
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = UiSpacing.medium, vertical = UiSpacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                    ) {
                        if (section != null) AppIconButton(enabled = !providerBusy, onClick = { back() }) {
                            AppIcon(AppSymbol.BACK, description = "返回${pageTitle(shell.page)}")
                        } else AppIcon(shell.page.symbol(), selected = true)
                        Column(Modifier.weight(1f)) {
                            Text(
                                section?.title ?: "Magpie Mobile",
                                style = if (section == null) MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = cc.fplj.magpiemobile.theme.BrandFont,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                ) else MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                            if (section != null) Text(
                                section.detail, style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val statusColors = MaterialTheme.colorScheme
                        val statusInk = when {
                            gateway.phase == GatewayEngineController.Phase.FAILED -> statusColors.error
                            clientReady && !stopping -> statusColors.tertiary
                            else -> statusColors.onSurfaceVariant
                        }
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = statusInk.copy(alpha = 0.10f),
                        ) {
                            Row(
                                Modifier.padding(horizontal = UiSpacing.inset, vertical = UiSpacing.tiny),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
                            ) {
                                Surface(Modifier.size(UiSpacing.small), shape = MaterialTheme.shapes.small, color = statusInk) {}
                                Text(
                                    if (stopping) "停止中" else if (clientReady) "已连接" else gatewayLabel(gateway.phase),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (statusInk == statusColors.tertiary) statusColors.onSurface else statusInk,
                                )
                            }
                        }
                        if (chatPage) {
                            AppIconButton(onClick = { chatSettings = true }) {
                                AppIcon(AppSymbol.TUNE, description = "模型与对话配置")
                            }
                        }
                    }
                    if (chat.sending) Text(
                        when (chat.reply?.phase) {
                            ChatReplyPhase.STOPPING -> "正在停止接收"
                            ChatReplyPhase.FINISHING -> "正在结束本轮"
                            else -> "正在回复 · 可切换页面"
                        },
                        Modifier.padding(horizontal = UiSpacing.medium, vertical = UiSpacing.tiny),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        bottomBar = {
            if (!imeVisible) {
                AppNavigationBar(shell.page, enabled = !providerBusy) { page ->
                    if (!providerBusy) {
                        if (shell.page == page) {
                            if (page == AppPage.GATEWAY) gatewaySectionName = null
                            if (page == AppPage.MORE) moreSectionName = null
                        }
                        appShell.selectPage(page)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().paperAtmosphere().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
            PageMotionHost(
                targetState = route,
                backTarget = dashboardBackTarget(route),
                backEnabled = !imeVisible,
                canNavigateBack = !providerBusy,
                motion = ::dashboardMotion,
                onBack = ::back,
            ) { destination ->
                val destinationSection = destination.section
                pageStates.SaveableStateProvider(destination.saveableKey) {
                    if (destination.page == AppPage.CHAT) {
                        val groups = remember(shell.models) { modelPickerGroupsFromCatalog(shell.models) }
                        ChatPanel(
                            viewModel = chatViewModel,
                            modelGroups = groups,
                            selectedModel = shell.selectedModel,
                            onSelectModel = { id ->
                                catalogSession?.let { selectConfirmedModel(id, it) }
                            },
                            onSend = { model, expected ->
                                if (appShell.state.value.selectedModel == model &&
                                    appShell.isConfirmedModel(model, expected)) {
                                    val profile = profileViewModel.state.value
                                    if (profile.storageError.isNotEmpty()) chatViewModel.profileUnavailable()
                                    else {
                                        val options = cc.fplj.magpiemobile.core.ChatRequestOptions.fromProfile(profile.activeProfile)
                                        chatViewModel.send(model, expectedSession = expected, requestOptions = options)
                                    }
                                }
                            },
                            canConnect = catalogSession != null,
                            catalogSession = catalogSession,
                            providerBusy = providerBusy,
                            onOpenGateway = { gatewaySectionName = null; appShell.selectPage(AppPage.GATEWAY) },
                            onOpenProviders = { appShell.selectPage(AppPage.PROVIDERS) },
                            gatewayConnected = clientReady,
                            loadingCatalog = clientReady && shell.loadingModels,
                            onRefreshCatalog = appShell::refreshModels,
                            modifier = Modifier.widthIn(max = UiSpacing.contentWidth).fillMaxSize()
                                .padding(horizontal = UiSpacing.medium, vertical = UiSpacing.small),
                        )
                    } else Column(
                        Modifier.widthIn(max = UiSpacing.contentWidth).fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(
                                horizontal = if (compactHeight) UiSpacing.medium else UiSpacing.card,
                                vertical = if (compactHeight) UiSpacing.small else UiSpacing.medium,
                            ),
                        verticalArrangement = Arrangement.spacedBy(
                            when {
                                compactHeight -> UiSpacing.small
                                destination.page == AppPage.PROVIDERS -> UiSpacing.inset
                                else -> UiSpacing.compactSection
                            },
                        ),
                    ) {
                        if (destinationSection != null) {
                            when (destinationSection) {
                                GatewaySection.CONNECTION -> {
                                    SectionCard("核心连接") {
                                        Text(connection.message, style = MaterialTheme.typography.bodyMedium)
                                        if (running && !connection.ready && connection.phase != NativeCoreSession.Phase.CONNECTING)
                                            Button(onClick = onRetryCoreConnection) { Text("重新连接") }
                                    }
                                    GatewayEndpointCard(
                                        running && !stopping,
                                        clientReady,
                                        liveSession?.let(NativeCoreSession::maskedGatewayKeyFor),
                                        confirmedModel,
                                        expectedSession = liveSession,
                                    )
                                }
                                GatewaySection.KEYS -> GatewayKeysCard(clientReady, keysViewModel, visibleKeysState)
                                GatewaySection.USAGE -> {
                                    RecentRequestsCard(clientReady, usageViewModel, usageState)
                                    UsageInsightsCard(clientReady, usageViewModel, usageState)
                                    ModelSpeedsCard(usageState)
                                }
                                GatewaySection.ROUTING -> {
                                    SectionCard("网关配置") {
                                        Text(
                                            when {
                                                !clientReady -> "连接网关后，即可打开官方编辑器。"
                                                !connection.webEditor -> "当前核心未提供网页编辑器。"
                                                else -> "在官方网页中配置模型别名、回退和多账号。"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        EditorChoiceCard(
                                            clientReady && connection.webEditor && !providerBusy, externalState,
                                            { appShell.selectPage(AppPage.PROVIDERS) }, ::openBrowserEditor,
                                            nativeSelected = false,
                                        )
                                    }
                                    RoutingExamples(routingViewModel, routingState, keyPoolViewModel, keyPoolState, confirmedModel)
                                }
                                GatewaySection.MODELS -> {
                                    ModelCatalogCard(catalogShell, clientReady, !chat.sending, appShell::refreshModels, ::selectConfirmedModel)
                                    ReferenceCatalogCard(clientReady, usageState, usageViewModel::loadCatalog)
                                }
                                GatewaySection.PLUGINS -> {
                                    PluginManagementPanel(officialPlugins, pluginsState, clientReady,
                                        ::openBrowserEditor)
                                }
                                GatewaySection.SYSTEM -> {
                                    SystemStabilityCard(stabilityViewModel, stabilityState)
                                    DiagnosticsPanel(layout, gateway, clientReady)
                                }
                            }
                        } else when (destination.page) {
                            AppPage.GATEWAY -> GatewayOverview(
                                gateway = gateway, stopping = stopping, connection = connection,
                                catalog = catalogShell, chatSending = chat.sending,
                                onRetryConnection = onRetryCoreConnection, onRefreshModels = appShell::refreshModels,
                                onSelectModel = ::selectConfirmedModel,
                                stability = stabilityState, notificationNotice = notificationNotice,
                                onAllowNotifications = onAllowNotifications, onStart = onStartGateway,
                                onStop = onStopGateway, onOpen = ::openSection,
                                onProviders = { appShell.selectPage(AppPage.PROVIDERS) },
                                onChat = { appShell.selectPage(AppPage.CHAT) },
                            )
                            AppPage.PROVIDERS -> {
                                EditorChoiceCard(clientReady && connection.webEditor && !providerBusy, externalState,
                                    { appShell.selectPage(AppPage.PROVIDERS) }, ::openBrowserEditor)
                                if (!clientReady) {
                                    SectionCard("先连接本机网关") {
                                        Text("启动网关并完成核心连接后，即可添加与编辑提供商。", style = MaterialTheme.typography.bodyMedium)
                                        TextButton(onClick = { appShell.selectPage(AppPage.GATEWAY) }) { Text("前往网关") }
                                    }
                                }
                                ProvidersPanel(enabled = clientReady, operationBusy = chat.sending,
                                    onBusyChanged = { providerBusy = it }, onProvidersChanged = appShell::refreshModels,
                                    externalRevision = externalState.returnRevision,
                                    onExternalEditor = if (clientReady && connection.webEditor) ::openBrowserEditor else null)
                            }
                            AppPage.CHAT -> Unit // The conversation above owns its own scroll area.
                            AppPage.MORE -> {
                                DestinationGroup("模型与工具", listOf(GatewaySection.MODELS, GatewaySection.PLUGINS), ::openSection)
                                DestinationGroup("本机管理", listOf(GatewaySection.SYSTEM), ::openSection)
                                SectionCard("连接与配置") {
                                    EditorChoiceCard(clientReady && connection.webEditor && !providerBusy, externalState,
                                        { appShell.selectPage(AppPage.PROVIDERS) }, ::openBrowserEditor, nativeSelected = false)
                                }
                                PreferencesCard(shell, appShell)
                                AppUpdateCard(
                                    viewModel = appUpdateViewModel,
                                    appIdleSnapshot = chat.ready && !chat.busy && !chat.sending &&
                                        !shell.loadingModels && !providerBusy &&
                                        !pluginsState.loading && !pluginsState.busy && !pluginsState.pending &&
                                        !pluginsState.authBusy && pluginsState.authWorkers == 0 &&
                                        !externalState.opening && !externalEditor.awaitingReturn && !keysState.loading &&
                                        !usageState.busy,
                                    appIdle = {
                                        val currentChat = chatViewModel.state.value
                                        val currentPlugins = officialPlugins.state.value
                                        val currentUsage = usageViewModel.state.value
                                        currentChat.ready && !currentChat.busy && !currentChat.sending &&
                                            !appShell.state.value.loadingModels && !providerBusy &&
                                            !currentPlugins.loading && !currentPlugins.busy && !currentPlugins.pending &&
                                            !currentPlugins.authBusy && currentPlugins.authWorkers == 0 &&
                                            !externalEditor.state.value.opening && !externalEditor.awaitingReturn &&
                                            !keysViewModel.state.value.loading && !currentUsage.busy
                                    },
                                    onGateway = { appShell.selectPage(AppPage.GATEWAY) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    MotionDialog(
        visible = chatPage && chatSettings,
        onDismissRequest = { chatSettings = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.padding(UiSpacing.medium).widthIn(max = UiSpacing.contentWidth)
                .fillMaxWidth().fillMaxHeight(0.85f),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(UiSpacing.medium)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("模型与对话配置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { chatSettings = false }) { Text("关闭") }
                }
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(UiSpacing.medium),
                ) {
                    ModelCatalogCard(catalogShell, clientReady, !chat.sending, appShell::refreshModels, ::selectConfirmedModel)
                    ChatProfileCard(profileViewModel, profileState)
                }
            }
        }
    }
}

@Composable
internal fun AppNavigationBar(current: AppPage, enabled: Boolean, onSelect: (AppPage) -> Unit) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    NavigationBar(containerColor = colors.surfaceContainerLow, tonalElevation = 0.dp) {
        AppPage.entries.forEach { page ->
            val selected = page == current
            val interactions = remember { MutableInteractionSource() }
            val scale = animateFloatAsState(
                targetValue = if (selected) 1.08f else 1f,
                animationSpec = tween(UiMotion.release, easing = UiMotion.easing), label = "tab-icon",
            )
            val symbol = page.symbol()
            NavigationBarItem(
                selected = selected,
                enabled = enabled,
                modifier = Modifier.testTag("nav-${page.name}"),
                interactionSource = interactions,
                onClick = {
                    if (!selected) view.selectionTick()
                    onSelect(page)
                },
                icon = {
                    PressFeedback(interactions) {
                        AppIcon(symbol, Modifier.graphicsLayer {
                            scaleX = scale.value
                            scaleY = scale.value
                        }, selected = selected)
                    }
                },
                label = { Text(pageTitle(page)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onPrimary,
                    selectedTextColor = colors.primary,
                    indicatorColor = colors.primary,
                ),
            )
        }
    }
}

private fun AppPage.symbol() = when (this) {
    AppPage.GATEWAY -> AppSymbol.GATEWAY
    AppPage.PROVIDERS -> AppSymbol.PROVIDERS
    AppPage.CHAT -> AppSymbol.CHAT
    AppPage.MORE -> AppSymbol.MORE
}

private fun pageTitle(page: AppPage): String = when (page) {
    AppPage.GATEWAY -> "网关"; AppPage.PROVIDERS -> "提供商"; AppPage.CHAT -> "聊天"; AppPage.MORE -> "更多"
}

internal fun gatewayLabel(phase: GatewayEngineController.Phase): String = when (phase) {
    GatewayEngineController.Phase.STOPPED -> "网关未运行"
    GatewayEngineController.Phase.STARTING -> "正在启动…"
    GatewayEngineController.Phase.RUNNING -> "运行中"
    GatewayEngineController.Phase.BACKOFF -> "正在恢复…"
    GatewayEngineController.Phase.FAILED -> "运行失败"
}
