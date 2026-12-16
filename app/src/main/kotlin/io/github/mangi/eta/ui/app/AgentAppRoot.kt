package io.github.mangi.eta.ui.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.DeviceLocationProvider
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTaskDetailScreen
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTaskEditorScreen
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTasksScreen
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.agent.terminal.linux.DshRuntimeManager
import io.github.mangi.eta.agent.terminal.linux.OpenCodeRuntimeManager
import io.github.mangi.eta.agent.terminal.linux.MagpieGatewayManager
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.screens.sites.SiteDetailScreen
import io.github.mangi.eta.ui.screens.sites.SitesScreen
import io.github.mangi.eta.ui.screens.capabilities.CapabilitiesScreen
import io.github.mangi.eta.ui.screens.capabilities.CapabilityDetailScreen
import io.github.mangi.eta.ui.screens.capabilities.CapabilityEndpointDetailScreen
import io.github.mangi.eta.ui.screens.capabilities.DeepSeekEndpointScreen
import io.github.mangi.eta.ui.screens.settings.AppearanceSettingsScreen
import io.github.mangi.eta.ui.IncomingShareRequest
import io.github.mangi.eta.ui.screens.settings.SettingsScreen
import io.github.mangi.eta.ui.components.ChatImagePreviewHost
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentHomeAction
import io.github.mangi.eta.ui.model.AgentMemoryAction
import io.github.mangi.eta.ui.model.AgentSkillsAction
import io.github.mangi.eta.ui.model.AgentSystemEnhanceAction
import io.github.mangi.eta.ui.model.AgentToolsAction
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.model.LOCAL_NETWORK_PERMISSION_ITEM_ID
import io.github.mangi.eta.ui.model.PermissionHealthAction
import io.github.mangi.eta.ui.model.PermissionStatusUi
import io.github.mangi.eta.ui.model.roleplayChatUi
import io.github.mangi.eta.ui.navigation.AgentNavigator
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.screens.providers.CommunityCatalogProviderScreen
import io.github.mangi.eta.ui.screens.providers.CommunityCatalogScreen
import io.github.mangi.eta.ui.screens.providers.ModelProviderDetailScreen
import io.github.mangi.eta.ui.screens.providers.ModelProviderListScreen
import io.github.mangi.eta.ui.screens.backup.DataBackupScreen
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.ui.screens.characters.CharacterDetailScreen
import io.github.mangi.eta.ui.screens.characters.CharacterEditorScreen
import io.github.mangi.eta.ui.screens.characters.CharacterLibraryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterMemoryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterPersonaScreen
import io.github.mangi.eta.ui.screens.enhance.SystemEnhanceScreen
import io.github.mangi.eta.ui.screens.home.AgentHomeScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerDetailScreen
import io.github.mangi.eta.ui.screens.mcp.McpServersScreen
import io.github.mangi.eta.ui.screens.memory.AgentMemoryScreen
import io.github.mangi.eta.ui.screens.presets.PresetAuditScreen
import io.github.mangi.eta.ui.screens.presets.PresetTemplatesScreen
import io.github.mangi.eta.ui.screens.presets.PresetVersionHistoryScreen
import io.github.mangi.eta.ui.screens.presets.PresetEditorScreen
import io.github.mangi.eta.ui.screens.presets.PresetScreen
import io.github.mangi.eta.ui.screens.permissions.PermissionHealthScreen
import io.github.mangi.eta.ui.screens.settings.AssistantOverlaySettingsScreen
import io.github.mangi.eta.ui.screens.settings.ConversationTitleSettingsScreen
import io.github.mangi.eta.ui.screens.skills.AgentSkillsScreen
import io.github.mangi.eta.ui.screens.subagent.SubagentSettingsScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxEnvironmentScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxFilesScreen
import io.github.mangi.eta.ui.screens.terminal.SharedFoldersScreen
import io.github.mangi.eta.ui.screens.terminal.TerminalEntryScreen
import io.github.mangi.eta.ui.screens.terminal.WorkspaceScreen
import io.github.mangi.eta.ui.screens.imagegen.ImageGenGalleryScreen
import io.github.mangi.eta.ui.screens.imagegen.ImageGenSettingsScreen
import io.github.mangi.eta.ui.screens.tools.AgentToolsScreen
import io.github.mangi.eta.ui.screens.voice.SpeechOssScreen
import io.github.mangi.eta.ui.screens.voice.SpeechRecognitionScreen
import io.github.mangi.eta.ui.screens.voice.SpeechSettingsScreen
import io.github.mangi.eta.ui.screens.voice.SpeechSynthesisScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.mangi.eta.ui.state.AgentAppState
import io.github.mangi.eta.ui.state.ArchivedConversationRequest
import io.github.mangi.eta.ui.state.CharacterLibraryViewModel
import io.github.mangi.eta.ui.state.CommunityCatalogViewModel
import io.github.mangi.eta.ui.state.ConversationMarkdownExporter
import io.github.mangi.eta.ui.state.buildToolsState

/**
 * Agent App 根组件：持有本地导航栈，并把 Screen actions 交给 [AgentAppState]。
 */
@Composable
fun AgentAppRoot(
    assistantConversationKey: String? = null,
    requestedConversationId: String? = null,
    onRequestedConversationOpened: () -> Unit = {},
    requestedArchivedConversation: ArchivedConversationRequest? = null,
    onArchivedConversationOpened: () -> Unit = {},
    requestedScheduledTaskId: String? = null,
    onScheduledTaskOpened: () -> Unit = {},
    sharedContent: IncomingShareRequest? = null,
    onSharedContentAccepted: () -> Unit = {},
    openSpeechSettings: Boolean = false,
    openTerminal: Boolean = false,
    onTerminalOpened: () -> Unit = {},
    onSpeechSettingsOpened: () -> Unit = {},
    onAssistantConversationOpened: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val uiScope = rememberCoroutineScope()
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Home)
    LaunchedEffect(openSpeechSettings) {
        if (openSpeechSettings) {
            if (backStack.lastOrNull() != AppRoute.SpeechSettings) backStack.add(AppRoute.SpeechSettings)
            onSpeechSettingsOpened()
        }
    }
    LaunchedEffect(openTerminal) {
        if (openTerminal) {
            if (backStack.lastOrNull() != AppRoute.Terminal) backStack.add(AppRoute.Terminal)
            onTerminalOpened()
        }
    }
    val navigator = remember(backStack) { AgentNavigator(backStack) }
    var navigationResetKey by rememberSaveable { mutableIntStateOf(0) }
    val appViewModel = viewModel<AgentAppViewModel>()
    val agentState = appViewModel.state
    val skills = appViewModel.skills
    val memory = appViewModel.memory
    val presets = appViewModel.presets
    val permissionHealth = appViewModel.permissionHealth
    val configuration = LocalConfiguration.current
    // 预设工具分组跟着开关出现/消失。
    // key 必须用 Compose 状态（presets.state 是 mutableStateOf），不能直接读 Prefs：
    // Prefs 是普通字段，读它不订阅、不会触发重组，key 永远不变——等于没加。
    val presetToolsEnabled = presets.state.allowModelEdit
    val toolsState = remember(configuration, presetToolsEnabled) { buildToolsState(context) }
    val characterStore = viewModel<CharacterLibraryViewModel>().store
    val communityCatalogStore = viewModel<CommunityCatalogViewModel>().store
    val requestExecutionNotifications = rememberExecutionNotificationRequest()
    val requestLocalNetworkPermission = rememberLocalNetworkPermissionRequest(permissionHealth::refreshPermissionHealth)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionHealth.refreshPermissionHealth()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                RootAccess.refresh(context)
                permissionHealth.refreshPermissionHealth()
                agentState.refreshRuntimeResults()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var conversationPaneOpen by rememberSaveable { mutableStateOf(false) }
    var conversationRenameTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var conversationDeleteTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var conversationExportTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var messageDeleteTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    var messageRegenerateTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    var magpieInstalled by remember { mutableStateOf(false) }
    var magpiePendingAction by remember { mutableStateOf<MagpiePendingAction?>(null) }
    var magpieBusy by remember { mutableStateOf(false) }
    var dshInstalled by remember { mutableStateOf(false) }
    var dshPendingAction by remember { mutableStateOf<DshPendingAction?>(null) }
    var dshBusy by remember { mutableStateOf(false) }
    var openCodeInstalled by remember { mutableStateOf(false) }
    var openCodePendingAction by remember { mutableStateOf<OpenCodePendingAction?>(null) }
    var openCodeBusy by remember { mutableStateOf(false) }
    // 三个面板的运行状态：菜单项要显示，长按确认框也要用，所以放在这里统一维护。
    var magpieRunning by remember { mutableStateOf(false) }
    var dshRunning by remember { mutableStateOf(false) }
    var openCodeRunning by remember { mutableStateOf(false) }
    // 长按菜单项弹出的工具菜单（与 Linux 工具环境页同一套）：关闭 X / 复制密码。
    var runtimeMenuTarget by remember { mutableStateOf<RuntimePanelEntry?>(null) }
    // 长按菜单项要停止的那个程序；确认后才会真的停。
    var runtimeStopTarget by remember { mutableStateOf<RuntimePanelEntry?>(null) }
    var runtimeStopping by remember { mutableStateOf(false) }
    val conversationExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val target = conversationExportTarget
        conversationExportTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        uiScope.launch {
            try {
                val markdown = agentState.exportConversationMarkdown(target.id)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                withContext(Dispatchers.IO) {
                    output.use { it.write(markdown.toByteArray(Charsets.UTF_8)) }
                }
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_exported),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_export_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    // 预设绑定用于输入框标签与预设页；启动时读一次，之后由预设页写入时同步。
    LaunchedEffect(Unit) {
        presets.refresh()
    }

    // Magpie 网关：跟随当前选择的 Linux 发行版，切换发行版后自动重建。
    val magpieAppContext = context.applicationContext
    val magpieDistribution by remember(magpieAppContext) {
        LinuxEnvironmentSettingsRepository.selectedFlow(magpieAppContext)
    }.collectAsStateWithLifecycle(
        initialValue = LinuxEnvironmentSettingsRepository.current(magpieAppContext),
    )
    val magpieManager = remember(magpieAppContext, magpieDistribution) {
        MagpieGatewayManager(magpieAppContext, magpieDistribution)
    }
    // 菜单项以 magpieInstalled 为准：它由下面的探测填充，未就绪时天然不显示。
    var magpieFirstRunConfirmed by remember { mutableStateOf(false) }

    /** 探测安装状态与首次运行授权。首帧、回到前台、切回首页、启动失败时都走这里。 */
    suspend fun refreshMagpieState() {
        magpieInstalled = magpieManager.installed()
        // 安装与卸载都会重置授权标记，这里一并同步，避免内存与磁盘不一致。
        magpieFirstRunConfirmed = SettingsDataStore.magpieFirstRunConfirmed()
    }

    LaunchedEffect(magpieManager) {
        refreshMagpieState()
    }

    // 装完 Magpie 后回到会话页要立刻看到菜单项：随 Activity 回到前台重新探测。
    val magpieLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(magpieLifecycleOwner, magpieManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                uiScope.launch { refreshMagpieState() }
            }
        }
        magpieLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { magpieLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // dsh 与 Magpie 一样跟随当前 Linux 发行版，切换发行版后自动重建。
    val dshAppContext = context.applicationContext
    val dshDistribution by remember(dshAppContext) {
        LinuxEnvironmentSettingsRepository.selectedFlow(dshAppContext)
    }.collectAsStateWithLifecycle(
        initialValue = LinuxEnvironmentSettingsRepository.current(dshAppContext),
    )
    val dshManager = remember(dshAppContext, dshDistribution) {
        DshRuntimeManager(dshAppContext, dshDistribution)
    }
    // 菜单项以 dshInstalled 为准：它由下面的探测填充，未就绪时天然不显示。
    var dshFirstRunConfirmed by remember { mutableStateOf(false) }

    /** 探测安装状态与首次运行授权。首帧、回到前台、切回首页、启动失败时都走这里。 */
    suspend fun refreshDshState() {
        dshInstalled = dshManager.installed()
        // 安装与卸载都会重置授权标记，这里一并同步，避免内存与磁盘不一致。
        dshFirstRunConfirmed = SettingsDataStore.dshFirstRunConfirmed()
    }

    LaunchedEffect(dshManager) {
        refreshDshState()
    }

    // 装完 dsh 后回到会话页要立刻看到菜单项：随 Activity 回到前台重新探测。
    val dshLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(dshLifecycleOwner, dshManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                uiScope.launch { refreshDshState() }
            }
        }
        dshLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { dshLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Opencode 与 dsh 一样跟随当前 Linux 发行版：程序目录在容器里，切换发行版后要重建。
    val openCodeAppContext = context.applicationContext
    val openCodeDistribution by remember(openCodeAppContext) {
        LinuxEnvironmentSettingsRepository.selectedFlow(openCodeAppContext)
    }.collectAsStateWithLifecycle(
        initialValue = LinuxEnvironmentSettingsRepository.current(openCodeAppContext),
    )
    val openCodeManager = remember(openCodeAppContext, openCodeDistribution) {
        OpenCodeRuntimeManager(openCodeAppContext, openCodeDistribution)
    }
    // 菜单项以 openCodeInstalled 为准：它由下面的探测填充，未就绪时天然不显示。
    var openCodeFirstRunConfirmed by remember { mutableStateOf(false) }

    /** 探测安装状态与首次运行授权。首帧、回到前台、切回首页、启动失败时都走这里。 */
    suspend fun refreshOpenCodeState() {
        openCodeInstalled = openCodeManager.installed()
        openCodeFirstRunConfirmed = SettingsDataStore.openCodeFirstRunConfirmed()
    }

    LaunchedEffect(openCodeManager) {
        refreshOpenCodeState()
    }

    // 装完 Opencode 后回到会话页要立刻看到菜单项：随 Activity 回到前台重新探测。
    val openCodeLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(openCodeLifecycleOwner, openCodeManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                uiScope.launch { refreshOpenCodeState() }
            }
        }
        openCodeLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { openCodeLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(requestedConversationId) {
        val conversationId = requestedConversationId ?: return@LaunchedEffect
        agentState.selectConversation(conversationId)
        conversationPaneOpen = false
        navigator.popToHome()
        onRequestedConversationOpened()
    }

    LaunchedEffect(requestedArchivedConversation) {
        val request = requestedArchivedConversation ?: return@LaunchedEffect
        // 外部入口的结果要先导入归档才有会话；找不到时停在当前界面，不切到无关的会话。
        if (agentState.openArchivedConversation(request.source, request.conversationKey)) {
            conversationPaneOpen = false
            navigator.popToHome()
        }
        onArchivedConversationOpened()
    }

    LaunchedEffect(requestedScheduledTaskId) {
        val taskId = requestedScheduledTaskId ?: return@LaunchedEffect
        conversationPaneOpen = false
        navigator.push(AppRoute.ScheduledTaskDetail(taskId))
        onScheduledTaskOpened()
    }

    LaunchedEffect(assistantConversationKey) {
        val conversationKey = assistantConversationKey ?: return@LaunchedEffect
        val opened = agentState.openAssistantConversation(conversationKey)
        if (opened) {
            conversationPaneOpen = false
            // 接管落到主聊天舞台：与主界面同一页面、同一侧边对话列表，不再开独立对话页。
            navigator.popToHome()
        }
        onAssistantConversationOpened(opened)
    }

    LaunchedEffect(sharedContent) {
        val request = sharedContent ?: return@LaunchedEffect
        focusManager.clearFocus()
        conversationPaneOpen = false
        if (backStack.lastOrNull() != AppRoute.Home) {
            navigator.popToHome()
            navigationResetKey++
        }
        agentState.acceptSharedContent(request)
        onSharedContentAccepted()
    }

    fun pushRoute(
        route: AppRoute,
        restoreConversationPaneOnBack: Boolean = conversationPaneOpen,
    ) {
        conversationPaneOpen = restoreConversationPaneOnBack
        navigator.push(route)
    }

    fun popRoute() {
        if (!navigator.pop()) {
            (context as? Activity)?.finish()
        }
    }

    fun selectConversation(conversationId: String) {
        focusManager.clearFocus()
        agentState.selectConversation(conversationId)
        navigator.popToHome()
        conversationPaneOpen = false
    }

    fun createConversation() {
        focusManager.clearFocus()
        agentState.createConversation()
        navigator.popToHome()
        conversationPaneOpen = false
    }

    fun openConversationBrowser() {
        focusManager.clearFocus()
        val sessionKey = agentState.conversationPaneState.selectedConversationId
            ?: BrowserSessionRegistry.MANUAL_SESSION_KEY
        context.startActivity(AgentBrowserActivity.createIntent(context, sessionKey))
    }

    /**
     * 启动网关并打开面板。不用 LaunchedEffect 驱动：清空它自身的 key 会立刻取消协程，
     * 启动流程会死在第一个挂起点上。这里直接从交互处 launch，busy 只用于挡重入。
     */
    val openMagpieGateway: () -> Unit = {
        if (!magpieBusy) {
            magpieBusy = true
            uiScope.launch {
                try {
                    val installed = magpieManager.installed()
                    magpieInstalled = installed
                    if (!installed) return@launch
                    val ready = magpieManager.start()
                    magpieRunning = ready || magpieManager.running() || magpieManager.reachable()
                    if (ready) {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(magpieManager.panelUrl())),
                            )
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, R.string.provider_i18n_no_browser, Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        // 启动失败：重新确认安装状态，避免菜单停留在过期判断上。
                        refreshMagpieState()
                        Toast.makeText(context, R.string.magpie_not_running, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    magpieBusy = false
                }
            }
        }
    }

    /**
     * 启动 dsh 网页面板并用系统浏览器打开。与 Magpie 一样直接从交互处 launch，
     * busy 只用于挡重入；面板地址由 dshManager.start() 从 dsh 日志里读出来。
     */
    val openDsh: () -> Unit = {
        if (!dshBusy) {
            dshBusy = true
            uiScope.launch {
                try {
                    val installed = dshManager.installed()
                    dshInstalled = installed
                    if (!installed) {
                        Toast.makeText(context, R.string.dsh_not_installed, Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val url = dshManager.start()
                    dshRunning = url != null || dshManager.running()
                    if (url != null) {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, R.string.provider_i18n_no_browser, Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        // 启动失败：重新确认安装状态，避免菜单停留在过期判断上。
                        refreshDshState()
                        // 有错误码就一起显示，否则用户只看到「未能启动」，不知道是少了 root、
                        // 还是后台任务到上限。
                        val reason = dshManager.startFailure
                        val message = if (reason != null) {
                            context.getString(R.string.dsh_not_running_reason, reason)
                        } else {
                            context.getString(R.string.dsh_not_running)
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    dshBusy = false
                }
            }
        }
    }

    /**
     * 启动 Opencode 网页面板并用系统浏览器打开。
     *
     * 面板地址由 [OpenCodeRuntimeManager.openPanel] 从它自己的日志里读出来，
     * 再用它的官方 pairing 通道换成免输密码的一次性入口；换不到就退回裸地址。
     */
    val openOpenCode: () -> Unit = {
        if (!openCodeBusy) {
            openCodeBusy = true
            uiScope.launch {
                try {
                    val installed = openCodeManager.installed()
                    openCodeInstalled = installed
                    if (!installed) {
                        Toast.makeText(context, R.string.open_code_not_installed, Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val url = openCodeManager.openPanel()
                    openCodeRunning = url != null || openCodeManager.running()
                    if (url != null) {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, R.string.provider_i18n_no_browser, Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        // 启动失败：重新确认安装状态，避免菜单停留在过期判断上。
                        refreshOpenCodeState()
                        Toast.makeText(context, R.string.open_code_not_running, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    openCodeBusy = false
                }
            }
        }
    }

    /** 三处运行状态；菜单与长按确认框都读它。 */
    fun magpieRuntimeState(): RuntimePanelState =
        if (magpieRunning) RuntimePanelState.RUNNING else RuntimePanelState.STOPPED

    fun dshRuntimeState(): RuntimePanelState =
        if (dshRunning) RuntimePanelState.RUNNING else RuntimePanelState.STOPPED

    fun openCodeRuntimeState(): RuntimePanelState =
        if (openCodeRunning) RuntimePanelState.RUNNING else RuntimePanelState.STOPPED

    /**
     * 菜单里可见的面板入口与各自状态；顺序由 [RuntimePanelEntry] 决定。
     *
     * 只放「已安装」的项，值是该实例当前在不在跑——菜单项直接把它显示出来，
     * 用户不必先长按一次才知道按下去会怎样。
     */
    val runtimeStates: Map<RuntimePanelEntry, RuntimePanelState> = buildMap {
        if (magpieInstalled) {
            put(RuntimePanelEntry.MAGPIE, magpieRuntimeState())
        }
        if (dshInstalled) {
            put(RuntimePanelEntry.DSH, dshRuntimeState())
        }
        if (openCodeInstalled) {
            put(RuntimePanelEntry.OPENCODE, openCodeRuntimeState())
        }
    }

    /** 探测三处安装状态与运行状态：在 Linux 工具页装好或卸载后要立刻反映。 */
    suspend fun refreshRuntimeEntries() {
        if (!magpieBusy) refreshMagpieState()
        if (!dshBusy) refreshDshState()
        if (!openCodeBusy) refreshOpenCodeState()
        // 运行状态单独探一次：安装状态没变也要更新「运行中 / 未运行」。
        magpieRunning = magpieManager.running() || magpieManager.reachable()
        dshRunning = dshManager.running()
        openCodeRunning = openCodeManager.running()
    }

    /**
     * 长按菜单项后停止对应程序。停下来是真停：每条守护记录逐条停，
     * 再按实例标记与启动路径扫 /proc 补收，最后回读确认。
     */
    fun stopRuntime(entry: RuntimePanelEntry) {
        if (runtimeStopping) return
        runtimeStopping = true
        uiScope.launch {
            // 先看它本来在不在跑：没在跑时别回「已停止」，那是在骗人。
            val wasRunning = when (entry) {
                RuntimePanelEntry.MAGPIE -> magpieRuntimeState() == RuntimePanelState.RUNNING
                RuntimePanelEntry.DSH -> dshRuntimeState() == RuntimePanelState.RUNNING
                RuntimePanelEntry.OPENCODE -> openCodeRuntimeState() == RuntimePanelState.RUNNING
            }
            val stopped = try {
                when (entry) {
                    RuntimePanelEntry.MAGPIE -> magpieManager.stop()
                    RuntimePanelEntry.DSH -> dshManager.stop()
                    RuntimePanelEntry.OPENCODE -> openCodeManager.stop()
                }
            } finally {
                runtimeStopping = false
            }
            val label = context.getString(entry.labelRes)
            val message = when {
                !stopped -> R.string.runtime_stop_failed
                !wasRunning -> R.string.runtime_not_running
                else -> R.string.runtime_stopped
            }
            Toast.makeText(context, context.getString(message, label), Toast.LENGTH_SHORT).show()
            refreshRuntimeEntries()
        }
    }

    @Composable
    fun RoutedShell(
        route: AppRoute,
        applyShellPadding: Boolean = true,
        content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
    ) {
        val isHome = route is AppRoute.Home
        val hasPermissionAttention = permissionHealth.permissionHealthState.items.any { item ->
            item.id in CorePermissionAttentionIds &&
                (item.status == PermissionStatusUi.Missing || item.status == PermissionStatusUi.Warning)
        }
        AgentAppShell(
            currentRoute = route,
            isCurrentRoute = backStack.lastOrNull() == route,
            conversationPaneState = agentState.conversationPaneState,
            isConversationPaneOpen = conversationPaneOpen,
            onBack = { popRoute() },
            onOpenConversationPane = { conversationPaneOpen = true },
            onDismissConversationPane = { conversationPaneOpen = false },
            onSearchConversations = { query -> agentState.updateSearchQuery(query) },
            onNewConversation = { createConversation() },
            onOpenTerminal = { pushRoute(AppRoute.Terminal) },
            onOpenBrowser = { openConversationBrowser() },
            runtimeStates = runtimeStates,
            onOpenRuntime = { entry ->
                when (entry) {
                    RuntimePanelEntry.MAGPIE ->
                        if (magpieFirstRunConfirmed) {
                            openMagpieGateway()
                        } else if (!magpieBusy) {
                            magpiePendingAction = MagpiePendingAction.ConfirmFirstRun
                        }
                    RuntimePanelEntry.DSH ->
                        if (dshFirstRunConfirmed) {
                            openDsh()
                        } else if (!dshBusy) {
                            dshPendingAction = DshPendingAction.ConfirmFirstRun
                        }
                    RuntimePanelEntry.OPENCODE ->
                        if (openCodeFirstRunConfirmed) {
                            openOpenCode()
                        } else if (!openCodeBusy) {
                            openCodePendingAction = OpenCodePendingAction.ConfirmFirstRun
                        }
                }
            },
            onStopRuntime = { entry -> runtimeMenuTarget = entry },
            onRefreshRuntimeEntries = {
                if (!magpieBusy && !dshBusy && !openCodeBusy) {
                    uiScope.launch { refreshRuntimeEntries() }
                }
            },
            onSelectConversation = { conversationId -> selectConversation(conversationId) },
            onConversationTogglePin = { conversation ->
                agentState.toggleConversationPin(conversation.id)
            },
            onConversationRename = { conversation ->
                conversationRenameTarget = conversation
            },
            onConversationExport = { conversation ->
                conversationExportTarget = conversation
                conversationExportLauncher.launch(
                    ConversationMarkdownExporter.defaultFileName(
                        title = conversation.title.ifBlank { conversation.preview },
                        fallback = resources.getString(R.string.conversation_export_default_name),
                    ),
                )
            },
            onConversationDelete = { conversation ->
                conversationDeleteTarget = conversation
            },
            onOpenTools = { pushRoute(AppRoute.Tools) },
            onOpenSkills = { pushRoute(AppRoute.Skills) },
            onOpenScheduledTasks = { pushRoute(AppRoute.ScheduledTasks) },
            onOpenCharacters = { pushRoute(AppRoute.Characters) },
            onOpenPermissions = { pushRoute(AppRoute.Permissions) },
            onOpenSettings = { pushRoute(AppRoute.Settings) },
            onOpenModelProviders = { pushRoute(AppRoute.ModelProviders) },
            homeTitle = if (isHome) agentState.currentConversationTitle else null,
            homeCharacter = if (isHome) agentState.homeState.roleplayChatUi() else null,
            homeModelPickerState = if (isHome) agentState.modelPickerState else null,
            isHomeStreaming = isHome && agentState.homeState.isStreaming,
            hasPermissionAttention = isHome && hasPermissionAttention,
            onHomeModelSelected = agentState::selectModel,
            onOpenCharacter = {
                agentState.homeState.roleplay?.let { pushRoute(AppRoute.CharacterDetail(it.characterId)) }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (applyShellPadding) Modifier.padding(padding) else Modifier)
            ) {
                content(padding)
            }
        }
    }

    val swipeBackDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        NavSwipeDirection.RightToLeft
    } else {
        NavSwipeDirection.LeftToRight
    }
    ChatImagePreviewHost {
        val previewer = LocalChatImagePreviewer.current
        LaunchedEffect(previewer, navigationResetKey) {
            snapshotFlow { backStack.lastOrNull() }.collect { route ->
                if (previewer?.request != null) {
                    previewer.closeImmediately()
                }
                // 从 Linux 工具页返回首页时刷新三处面板状态：安装或卸载都发生在那一页。
                if (route == AppRoute.Home) {
                    refreshMagpieState()
                    refreshDshState()
                    refreshOpenCodeState()
                }
            }
        }
        key(navigationResetKey) {
            val activeSwipeDismiss = LocalAppearanceSettings.current.swipeDismissEnabled
                .let { enabled -> swipeBackDirection.takeIf { enabled } }
            NavDisplay(
                backStack = backStack,
                onBack = { popRoute() },
                effects = NavDisplayEffects(
                    cornerClipRadius = rememberNavSystemCornerRadius(),
                ),
            ) {
                    entry<AppRoute.Home>(swipeDismiss = activeSwipeDismiss) {
                        RoutedShell(route = AppRoute.Home, applyShellPadding = false) { shellPadding ->
                            AgentHomeScreen(
                                state = agentState.homeState,
                                modelPickerState = agentState.modelPickerState,
                                isBranching = agentState.isBranchingCurrentConversation,
                                conversationKey = agentState.conversationPaneState.selectedConversationId,
                                presetLabel = run {
                                    // 绑定失效时不能只是让 chip 消失：用户会以为"没用预设"，
                                    // 而运行时其实带着一份失效的绑定在跑。这里显式说一句。
                                    val conversation = agentState.conversationPaneState.selectedConversationId
                                    // 两种失效要分开说：已删 → 去重选；还在但空 → 去填内容。
                                    // 后者名字找得到，只判"名字在不在"永远说不出来。
                                    when {
                                        presets.isBindingMissing(conversation) ->
                                            stringResource(R.string.preset_binding_missing)
                                        presets.isBindingEmpty(conversation) ->
                                            stringResource(R.string.preset_empty_body)
                                        else -> presets.labelFor(conversation)
                                    }
                                },
                                topInset = shellPadding.calculateTopPadding(),
                                onAction = { action ->
                                    when (action) {
                                        is AgentHomeAction.ReasoningEffortChanged ->
                                            agentState.updateReasoningEffort(action.effort)
                                        AgentHomeAction.CompactContext -> agentState.compactCurrentContext()
                                        AgentHomeAction.LoadEarlierMessages -> agentState.loadEarlierMessages()
                                        is AgentHomeAction.HistoryViewportChanged -> agentState.updateHistoryViewport(action.atLatest)
                                        AgentHomeAction.RetryConversationLoad -> agentState.retryConversationLoad()
                                        is AgentHomeAction.ModelSelected -> agentState.selectModel(action.modelId)
                                        is AgentHomeAction.SubmitMessage -> { requestExecutionNotifications(); agentState.sendCurrentMessage(action.text) }
                                        is AgentHomeAction.InterruptAndSubmitMessage -> { requestExecutionNotifications(); agentState.interruptAndSendCurrentMessage(action.text) }
                                        is AgentHomeAction.SteerQueuedMessage -> { requestExecutionNotifications(); agentState.steerQueuedMessage(action.id) }
                                        is AgentHomeAction.RecallQueuedMessage -> agentState.recallQueuedMessage(action.id, action.currentDraftText)
                                        is AgentHomeAction.RemoveQueuedMessage -> agentState.removeQueuedMessage(action.id)
                                        AgentHomeAction.StopRun -> agentState.stopCurrentRun()
                                        is AgentHomeAction.ImageAttached -> agentState.attachImage(action.uri)
                                        is AgentHomeAction.RemoveImage -> agentState.removePendingImage(action.id)
                                        is AgentHomeAction.FilesAttached -> agentState.attachFiles(action.uris)
                                        is AgentHomeAction.FolderAttached -> agentState.attachFolder(action.uri)
                                        is AgentHomeAction.FilePathAttached -> agentState.attachFilePath(action.path)
                                        is AgentHomeAction.RemoveFileReference ->
                                            agentState.removePendingFileReference(action.id)
                                        is AgentHomeAction.EditMessage -> agentState.beginMessageEdit(action.id)
                                        AgentHomeAction.CancelMessageEdit -> agentState.cancelMessageEdit()
                                        is AgentHomeAction.DeleteMessage -> {
                                            agentState.messageRevisionImpact(action.id)?.let { impact ->
                                                messageDeleteTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                            }
                                        }
                                        is AgentHomeAction.RegenerateMessage -> {
                                            val impact = agentState.messageRevisionImpact(action.id)
                                            if (agentState.homeState.roleplay != null || impact?.laterTurnCount == 0) {
                                                agentState.regenerateMessage(action.id)
                                            } else if (impact != null) {
                                                messageRegenerateTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                            }
                                        }
                                        is AgentHomeAction.BranchConversation ->
                                            agentState.branchConversation(action.conversationId, action.messageId)
                                        is AgentHomeAction.SelectReplyCandidate -> agentState.selectReplyCandidate(action.id, action.index)
                                        AgentHomeAction.OpenTools -> pushRoute(AppRoute.Tools)
                                        AgentHomeAction.OpenSkills -> pushRoute(AppRoute.Skills)
                                        AgentHomeAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                                        AgentHomeAction.OpenSystemEnhance -> pushRoute(AppRoute.SystemEnhance)
                                        AgentHomeAction.OpenSettings -> pushRoute(AppRoute.Settings)
                                        AgentHomeAction.OpenPresets -> pushRoute(AppRoute.Presets)
                                        AgentHomeAction.OpenBrowser -> openConversationBrowser()
                                        AgentHomeAction.ExpandRunTrace -> Unit
                                    }
                                },
                                isLoadingConversation = agentState.isLoadingConversation,
                                conversationLoadFailed = agentState.conversationLoadFailed,
                                historyLoadState = agentState.historyLoadState,
                                isDrawerOpen = conversationPaneOpen,
                            )
                        }
                    }
                    entry<AppRoute.Browser> { route ->
                        // 保留已保存路由的恢复入口；新打开操作直接进入原生浏览器窗口。
                        LaunchedEffect(route) {
                            context.startActivity(AgentBrowserActivity.createIntent(context, route.sessionKey))
                            backStack.remove(route)
                            if (backStack.isEmpty()) backStack.add(AppRoute.Home)
                        }
                    }
                    entry<AppRoute.Terminal>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) { requestExecutionNotifications() }
                        RoutedShell(route = AppRoute.Terminal) {
                            TerminalEntryScreen(
                                terminalStore = appViewModel.terminalStore,
                                consoleStore = appViewModel.consoleStore,
                                onOpenEnvironment = { pushRoute(AppRoute.LinuxEnvironment) },
                            )
                        }
                    }
                    entry<AppRoute.Tools>(swipeDismiss = activeSwipeDismiss) {
                        AgentToolsScreen(
                            state = toolsState,
                            onAction = { action ->
                                when (action) {
                                    AgentToolsAction.NavigateBack -> popRoute()
                                    AgentToolsAction.OpenBrowser -> openConversationBrowser()
                                    is AgentToolsAction.OpenCapability ->
                                        pushRoute(AppRoute.Capabilities(action.capability))
                                    AgentToolsAction.OpenImageGenSettings -> pushRoute(AppRoute.ImageGenSettings)
                                    AgentToolsAction.OpenEnhancements -> pushRoute(AppRoute.SystemEnhance)
                                    AgentToolsAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                                }
                            },
                        )
                    }
                    entry<AppRoute.Capabilities>(swipeDismiss = activeSwipeDismiss) { route ->
                        val capability = route.capability
                        if (capability == null) {
                            CapabilitiesScreen(
                                onBack = ::popRoute,
                                onOpenCapability = { target -> pushRoute(AppRoute.Capabilities(target)) },
                                onOpenSites = { pushRoute(AppRoute.Sites) },
                            )
                        } else {
                            CapabilityDetailScreen(
                                capability = capability,
                                onBack = ::popRoute,
                                // TODO: 待站点编辑器路由（预填 capability）落地后替换；现在只能落到站点页的导入入口。
                                onCreateSite = { pushRoute(AppRoute.Sites) },
                                onEditEndpoint = { endpointId ->
                                    pushRoute(AppRoute.CapabilityEndpoint(capability, endpointId.orEmpty()))
                                },
                                onEditDeepSeek = { pushRoute(AppRoute.CapabilityDeepSeek(capability)) },
                            )
                        }
                    }
                    entry<AppRoute.CapabilityEndpoint>(swipeDismiss = activeSwipeDismiss) { route ->
                        CapabilityEndpointDetailScreen(
                            capability = route.capability,
                            endpointId = route.endpointId.ifBlank { null },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.CapabilityDeepSeek>(swipeDismiss = activeSwipeDismiss) { route ->
                        DeepSeekEndpointScreen(capability = route.capability, onBack = ::popRoute)
                    }
                    entry<AppRoute.ImageGenSettings>(swipeDismiss = activeSwipeDismiss) {
                        ImageGenSettingsScreen(
                            onBack = ::popRoute,
                            onOpenGallery = { pushRoute(AppRoute.ImageGenGallery) },
                        )
                    }
                    entry<AppRoute.ImageGenGallery>(swipeDismiss = activeSwipeDismiss) {
                        ImageGenGalleryScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.Subagents>(swipeDismiss = activeSwipeDismiss) {
                        SubagentSettingsScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.ConversationTitleSettings>(swipeDismiss = activeSwipeDismiss) {
                        ConversationTitleSettingsScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.AssistantOverlaySettings>(swipeDismiss = activeSwipeDismiss) {
                        AssistantOverlaySettingsScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.Skills>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            skills.refreshSkills()
                        }
                        AgentSkillsScreen(
                            state = skills.skillsState,
                            onAction = { action ->
                                when (action) {
                                    AgentSkillsAction.NavigateBack -> popRoute()
                                    is AgentSkillsAction.ImportZip -> skills.importSkillZip(action.uri)
                                    AgentSkillsAction.ConfirmZipReplacement -> skills.confirmSkillZipReplacement()
                                    AgentSkillsAction.CancelZipReplacement -> skills.cancelSkillZipReplacement()
                                    AgentSkillsAction.DismissNotice -> skills.dismissSkillNotice()
                                    is AgentSkillsAction.ToggleSkill -> skills.toggleSkill(action.skillId, action.enabled)
                                    is AgentSkillsAction.DeleteSkill -> skills.deleteSkill(action.skillId)
                                    is AgentSkillsAction.ReinstallBuiltin -> skills.reinstallBuiltin(action.skillId)
                                }
                            },
                        )
                    }
                    entry<AppRoute.Characters>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            characterStore.loadLibrary()
                        }
                        CharacterLibraryScreen(characterStore, { if (navigator.current() == AppRoute.Characters) pushRoute(it) }, ::popRoute)
                    }
                    entry<AppRoute.CharacterDetail>(swipeDismiss = activeSwipeDismiss) { route ->
                        LaunchedEffect(route.characterId) {
                            characterStore.loadDetail(route.characterId)
                        }
                        CharacterDetailScreen(route.characterId, characterStore, { if (navigator.current() == route) pushRoute(it) }, ::popRoute) { binding, greeting ->
                            if (navigator.current() == route) {
                                agentState.startCharacterConversation(binding, greeting)
                                conversationPaneOpen = false
                                navigator.popToHome()
                                // 开始新故事直接呈现首页；重置导航呈现态，避免多层退栈扫过角色列表。
                                navigationResetKey++
                            }
                        }
                    }
                    entry<AppRoute.CharacterEditor>(swipeDismiss = activeSwipeDismiss) { route ->
                        LaunchedEffect(route.characterId) {
                            characterStore.loadEditor(route.characterId)
                        }
                        CharacterEditorScreen(route.characterId, characterStore, ::popRoute) { id ->
                            if (navigator.current() == route) navigator.replace(AppRoute.CharacterDetail(id))
                        }
                    }
                    entry<AppRoute.CharacterPersona>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            characterStore.loadPersona()
                        }
                        CharacterPersonaScreen(characterStore) {
                            if (navigator.current() == AppRoute.CharacterPersona) popRoute()
                        }
                    }
                    entry<AppRoute.CharacterMemory>(swipeDismiss = activeSwipeDismiss) { route ->
                        LaunchedEffect(route.characterId) {
                            characterStore.loadMemory(route.characterId)
                        }
                        CharacterMemoryScreen(route.characterId, characterStore, ::popRoute)
                    }
                    entry<AppRoute.Permissions>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            permissionHealth.refreshPermissionHealth()
                        }
                        PermissionHealthScreen(
                            state = permissionHealth.permissionHealthState,
                            onAction = { action ->
                                when (action) {
                                    PermissionHealthAction.NavigateBack -> popRoute()
                                    is PermissionHealthAction.OpenItemAction -> {
                                        when (action.itemId) {
                                            LOCAL_NETWORK_PERMISSION_ITEM_ID -> requestLocalNetworkPermission()
                                            "calendar" -> locationPermissionLauncher.launch(io.github.mangi.eta.agent.device.CalendarPermissions.requested)
                                            "notification_policy" -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                            "accessibility" -> {
                                                runCatching {
                                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                                }
                                            }
                                            "overlay" -> {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                            Uri.parse("package:${context.packageName}")
                                                        )
                                                    )
                                                }
                                            }
                                            "background" -> {
                                                if (RootAccess.isGranted && Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus")) {
                                                    uiScope.launch(Dispatchers.IO) {
                                                        BoundedRootCommandExecutor(AndroidAgentLogger).use {
                                                            it.execute(
                                                                "am start --user current -n " +
                                                                    "com.oplus.battery/com.oplus.powermanager.fuelgaue.PowerControlActivity " +
                                                                    "--es title Eta --es pkgName io.github.mangi.eta --es drainType APP",
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    runCatching {
                                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                                    }
                                                }
                                            }
                                            "app_list" -> {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                            Uri.parse("package:${context.packageName}")
                                                        )
                                                    )
                                                }
                                            }
                                            "location" -> {
                                                when (DeviceLocationProvider.accessState(context)) {
                                                    DeviceLocationProvider.AccessState.DENIED -> {
                                                        locationPermissionLauncher.launch(
                                                            arrayOf(
                                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                            )
                                                        )
                                                    }
                                                    DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(
                                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                                    Uri.parse("package:${context.packageName}")
                                                                )
                                                            )
                                                        }
                                                    }
                                                    DeviceLocationProvider.AccessState.DISABLED -> {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                            )
                                                        }
                                                    }
                                                    DeviceLocationProvider.AccessState.AVAILABLE -> {
                                                        permissionHealth.refreshPermissionHealth()
                                                    }
                                                }
                                            }
                                            "notification_history" -> {
                                                runCatching {
                                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                                }
                                            }
                                            "usage_access" -> {
                                                runCatching {
                                                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                                }
                                            }
                                            "notifications" -> {
                                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                                            }
                                            "root" -> pushRoute(AppRoute.SystemEnhance)
                                        }
                                    }
                                }
                            },
                        )
                    }
                    entry<AppRoute.SystemEnhance>(swipeDismiss = activeSwipeDismiss) {
                        SystemEnhanceScreen(
                            onAction = { action ->
                                when (action) {
                                    AgentSystemEnhanceAction.NavigateBack -> popRoute()
                                    AgentSystemEnhanceAction.RequestRoot -> { RootAccess.request(context) }
                                    AgentSystemEnhanceAction.RefreshRoot -> { RootAccess.refresh(context) }
                                }
                            },
                        )
                    }
                    entry<AppRoute.Workspace>(swipeDismiss = activeSwipeDismiss) {
                        WorkspaceScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.Settings>(swipeDismiss = activeSwipeDismiss) {
                        SettingsScreen(
                            context = context,
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute
                        )
                    }
                    entry<AppRoute.SpeechSettings>(swipeDismiss = activeSwipeDismiss) {
                        SpeechSettingsScreen(
                            onBack = ::popRoute,
                            onNavigate = { route -> pushRoute(route) },
                        )
                    }
                    entry<AppRoute.SpeechRecognition>(swipeDismiss = activeSwipeDismiss) {
                        SpeechRecognitionScreen(
                            onBack = ::popRoute,
                            onOpenOss = { pushRoute(AppRoute.SpeechOss) },
                        )
                    }
                    entry<AppRoute.SpeechSynthesis>(swipeDismiss = activeSwipeDismiss) {
                        SpeechSynthesisScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.SpeechOss>(swipeDismiss = activeSwipeDismiss) {
                        SpeechOssScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.AppearanceSettings>(swipeDismiss = activeSwipeDismiss) {
                        AppearanceSettingsScreen(onBack = ::popRoute)
                    }
                    entry<AppRoute.DataBackup>(swipeDismiss = activeSwipeDismiss) {
                        DataBackupScreen(
                            context = context,
                            onBack = ::popRoute,
                            onExport = agentState::exportBackup,
                            onImport = agentState::importBackup,
                        )
                    }
                    entry<AppRoute.Memory>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            memory.refreshMemory()
                        }
                        AgentMemoryScreen(
                            state = memory.memoryState,
                            onAction = { action ->
                                when (action) {
                                    AgentMemoryAction.NavigateBack -> popRoute()
                                    is AgentMemoryAction.ToggleEnabled -> memory.setMemoryEnabled(action.enabled)
                                    is AgentMemoryAction.DraftChanged -> memory.updateMemoryDraft(action.content)
                                    AgentMemoryAction.Save -> memory.saveMemory()
                                    AgentMemoryAction.Clear -> memory.clearMemory()
                                    AgentMemoryAction.DismissNotice -> memory.dismissMemoryNotice()
                                }
                            },
                        )
                    }
                    entry<AppRoute.Presets>(swipeDismiss = activeSwipeDismiss) {
                        LaunchedEffect(Unit) {
                            presets.refresh()
                        }
                        PresetScreen(
                            state = presets.state,
                            conversationId = agentState.conversationPaneState.selectedConversationId,
                            onBack = ::popRoute,
                            onSelect = { presetId ->
                                presets.bind(agentState.conversationPaneState.selectedConversationId, presetId)
                            },
                            onEdit = { presetId -> pushRoute(AppRoute.PresetEditor(presetId)) },
                            onCreate = {
                                presets.create(null) { created ->
                                    if (created != null) pushRoute(AppRoute.PresetEditor(created))
                                }
                            },
                            onImport = { uri ->
                                presets.importFromUri(uri) { created ->
                                    if (created != null) pushRoute(AppRoute.PresetEditor(created))
                                }
                            },
                            onAllowModelEditChange = { presets.setAllowModelEdit(it) },
                            onOpenAudit = { pushRoute(AppRoute.PresetAudit) },
                            onOpenTemplates = { pushRoute(AppRoute.PresetTemplates) },
                            onExportAll = { uri -> presets.exportAllToUri(uri) },
                            onImportAll = { uri -> presets.importAllFromUri(uri) },
                            onNoticeShown = presets::clearNotice,
                        )
                    }
                    entry<AppRoute.PresetTemplates>(swipeDismiss = activeSwipeDismiss) {
                        PresetTemplatesScreen(
                            state = presets.state,
                            onPick = { templateId ->
                                presets.createFromTemplate(templateId) { created ->
                                    created?.let { pushRoute(AppRoute.PresetEditor(it)) }
                                }
                            },
                            onBack = ::popRoute,
                            onNoticeShown = presets::clearNotice,
                        )
                    }
                    entry<AppRoute.PresetVersionHistory>(swipeDismiss = activeSwipeDismiss) { route ->
                        PresetVersionHistoryScreen(
                            presetId = route.presetId,
                            state = presets.state,
                            onLoad = presets::openHistory,
                            onRestore = { version -> presets.restoreVersion(route.presetId, version) },
                            onBack = ::popRoute,
                            onNoticeShown = presets::clearNotice,
                        )
                    }
                    entry<AppRoute.PresetAudit>(swipeDismiss = activeSwipeDismiss) {
                        PresetAuditScreen(
                            state = presets.state,
                            onLoad = presets::refreshAudit,
                            onBack = ::popRoute,
                        )
                    }
                    // 编辑器禁用侧滑返回：侧滑会绕过"未保存改动"确认，直接丢掉几千字正文。
                    entry<AppRoute.PresetEditor>(swipeDismiss = null) { route ->
                        PresetEditorScreen(
                            state = presets.state,
                            presetId = route.presetId,
                            onLoad = { presets.openEditor(route.presetId) },
                            onBack = {
                                presets.closeEditor()
                                popRoute()
                            },
                            onNameChange = presets::updateName,
                            onMainChange = presets::updateMain,
                            onBoostChange = presets::updateBoost,
                            onPolicyChange = presets::updatePolicy,
                            onArmChange = presets::updateArm,
                            onResetArms = presets::resetArms,
                            onFrameChange = presets::updateFrame,
                            onResetFrame = presets::resetFrame,
                            onOpenHistory = { pushRoute(AppRoute.PresetVersionHistory(route.presetId)) },
                            onDuplicate = {
                                presets.create(route.presetId) { created ->
                                    created?.let { pushRoute(AppRoute.PresetEditor(it)) }
                                }
                            },
                            onSave = presets::saveEditor,
                            onDiscardChanges = presets::discardEditorChanges,
                            onDelete = {
                                presets.delete(route.presetId) { ok -> if (ok) popRoute() }
                            },
                            onRestore = { presets.restoreBuiltin(route.presetId) },
                            onExport = { uri -> presets.exportToUri(uri, route.presetId) },
                            onNoticeShown = presets::clearNotice,
                        )
                    }
                    entry<AppRoute.LinuxEnvironment>(swipeDismiss = activeSwipeDismiss) {
                        LinuxEnvironmentScreen(
                            context = context,
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.SharedFolders>(swipeDismiss = activeSwipeDismiss) {
                        SharedFoldersScreen(
                            context = context,
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.LinuxFiles>(swipeDismiss = activeSwipeDismiss) { route ->
                        LinuxFilesScreen(
                            context = context,
                            distribution = route.distribution,
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.ModelProviders>(swipeDismiss = activeSwipeDismiss) {
                        ModelProviderListScreen(
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute
                        )
                    }
                    entry<AppRoute.CommunityCatalog>(swipeDismiss = activeSwipeDismiss) {
                        CommunityCatalogScreen(
                            store = communityCatalogStore,
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.CommunityCatalogProvider>(swipeDismiss = activeSwipeDismiss) { route ->
                        CommunityCatalogProviderScreen(
                            catalogId = route.catalogId,
                            store = communityCatalogStore,
                            onImported = { providerId -> navigator.replace(AppRoute.ModelProviderDetail(providerId)) },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.Sites>(swipeDismiss = activeSwipeDismiss) {
                        SitesScreen(
                            onBack = ::popRoute,
                            onOpenDetail = { siteId -> pushRoute(AppRoute.SiteDetail(siteId)) },
                        )
                    }
                    entry<AppRoute.SiteDetail>(swipeDismiss = activeSwipeDismiss) { route ->
                        SiteDetailScreen(siteId = route.siteId, onBack = ::popRoute)
                    }
                    entry<AppRoute.McpServers>(swipeDismiss = activeSwipeDismiss) {
                        McpServersScreen(
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.McpServerDetail>(swipeDismiss = activeSwipeDismiss) { route ->
                        McpServerDetailScreen(
                            serverId = route.serverId,
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.ScheduledTasks>(swipeDismiss = activeSwipeDismiss) {
                        ScheduledTasksScreen(
                            onNavigate = { route -> pushRoute(route) },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.ScheduledTaskDetail>(swipeDismiss = activeSwipeDismiss) { route ->
                        ScheduledTaskDetailScreen(
                            taskId = route.taskId,
                            onNavigate = { target -> pushRoute(target) },
                            onOpenRun = { run, task, isLive ->
                                val archiveKey = run.archiveConversationKey?.takeIf { it.isNotBlank() }
                                    ?: return@ScheduledTaskDetailScreen
                                uiScope.launch {
                                    val opened = agentState.openScheduledTaskRun(
                                        runId = run.id,
                                        archiveConversationKey = archiveKey,
                                        taskTitle = task.name,
                                        taskPrompt = task.prompt,
                                        isRunning = isLive,
                                    )
                                    if (opened) {
                                        focusManager.clearFocus()
                                        conversationPaneOpen = false
                                        navigator.popToHome()
                                        navigationResetKey++
                                    } else {
                                        Toast.makeText(
                                            context,
                                            resources.getString(R.string.ui_misc_scheduled_run_no_conversation),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                }
                            },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.ScheduledTaskEditor>(swipeDismiss = activeSwipeDismiss) { route ->
                        ScheduledTaskEditorScreen(
                            taskId = route.taskId,
                            presetId = route.presetId,
                            onSaved = { savedId ->
                                if (route.taskId.isNullOrBlank()) {
                                    navigator.replace(AppRoute.ScheduledTaskDetail(savedId))
                                } else {
                                    popRoute()
                                }
                            },
                            onBack = ::popRoute,
                        )
                    }
                    entry<AppRoute.ModelProviderDetail>(swipeDismiss = activeSwipeDismiss) { route ->
                        ModelProviderDetailScreen(
                            providerId = route.providerId,
                            onBack = ::popRoute
                        )
                    }
                    entry<AppRoute.ModelProviderNew>(swipeDismiss = activeSwipeDismiss) { route ->
                        ModelProviderDetailScreen(
                            newType = route.providerType,
                            onBack = ::popRoute
                        )
                    }
            }
        }
    }

    val sceneBackdrop = currentGlassOverlayBackdrop()
    var retainedNotice by remember { mutableStateOf<String?>(null) }
    characterStore.notice?.let { retainedNotice = it }
    GlassDialog(
        show = characterStore.notice != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.conversation_dock_characters),
        summary = retainedNotice,
        onDismissRequest = characterStore::dismissNotice,
        onDismissFinished = { if (characterStore.notice == null) retainedNotice = null },
    ) {
        GlassDialogButton(
            onClick = characterStore::dismissNotice,
            role = GlassDialogButtonRole.Normal,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.ui_misc_got_it),
                style = MiuixTheme.textStyles.button,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    var retainedRename by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    conversationRenameTarget?.let { retainedRename = it }
    val renameInputState = remember(retainedRename?.id) {
        TextFieldState(retainedRename?.title.orEmpty())
    }
    GlassDialog(
        show = conversationRenameTarget != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.conversation_rename_title),
        onDismissRequest = { conversationRenameTarget = null },
        onDismissFinished = { if (conversationRenameTarget == null) retainedRename = null },
    ) {
        Column {
            GlassTextField(
                state = renameInputState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.conversation_rename_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            DialogActions(
                confirmText = stringResource(R.string.action_save),
                confirmEnabled = renameInputState.text.isNotBlank() && retainedRename != null,
                onCancel = { conversationRenameTarget = null },
                onConfirm = {
                    retainedRename?.let { conversation ->
                        agentState.renameConversation(conversation.id, renameInputState.text.toString())
                    }
                    conversationRenameTarget = null
                },
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }

    var retainedDelete by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    conversationDeleteTarget?.let { retainedDelete = it }
    val deleteMessage = stringResource(
        if (retainedDelete?.isActiveRun == true) {
            R.string.conversation_stop_and_delete_message
        } else {
            R.string.conversation_delete_message
        },
    )
    val deleteConfirmText = stringResource(
        if (retainedDelete?.isActiveRun == true) {
            R.string.conversation_stop_and_delete
        } else {
            R.string.action_delete
        },
    )
    GlassDialog(
        show = conversationDeleteTarget != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.conversation_delete_title),
        summary = deleteMessage,
        onDismissRequest = { conversationDeleteTarget = null },
        onDismissFinished = { if (conversationDeleteTarget == null) retainedDelete = null },
    ) {
        DialogActions(
            confirmText = deleteConfirmText,
            destructive = true,
            onCancel = { conversationDeleteTarget = null },
            onConfirm = {
                retainedDelete?.let { conversation ->
                    if ((backStack.lastOrNull() as? AppRoute.Browser)?.sessionKey == conversation.id) {
                        navigator.popToHome()
                    }
                    agentState.deleteConversation(conversation.id)
                }
                conversationDeleteTarget = null
            },
        )
    }

    val magpieConfirmFirstRun = magpiePendingAction == MagpiePendingAction.ConfirmFirstRun
    GlassDialog(
        show = magpieConfirmFirstRun,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.magpie_run_confirm_title),
        summary = stringResource(R.string.magpie_run_confirm_message),
        onDismissRequest = { magpiePendingAction = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.magpie_run),
            onCancel = { magpiePendingAction = null },
            onConfirm = {
                magpiePendingAction = null
                // 首次放行：记下授权，然后直接启动，不再走状态位触发。
                uiScope.launch {
                    SettingsDataStore.setMagpieFirstRunConfirmed(true)
                    magpieFirstRunConfirmed = true
                }
                openMagpieGateway()
            },
        )
    }

    val dshConfirmFirstRun = dshPendingAction == DshPendingAction.ConfirmFirstRun
    GlassDialog(
        show = dshConfirmFirstRun,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.dsh_run_confirm_title),
        summary = stringResource(R.string.dsh_run_confirm_message),
        onDismissRequest = { dshPendingAction = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.dsh_run),
            onCancel = { dshPendingAction = null },
            onConfirm = {
                dshPendingAction = null
                // 首次放行：记下授权，然后直接启动，不再走状态位触发。
                uiScope.launch {
                    SettingsDataStore.setDshFirstRunConfirmed(true)
                    dshFirstRunConfirmed = true
                }
                openDsh()
           },
        )
    }

    val openCodeConfirmFirstRun = openCodePendingAction == OpenCodePendingAction.ConfirmFirstRun
    GlassDialog(
        show = openCodeConfirmFirstRun,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.open_code_run_confirm_title),
        summary = stringResource(R.string.open_code_run_confirm_message),
        onDismissRequest = { openCodePendingAction = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.open_code_run),
            onCancel = { openCodePendingAction = null },
            onConfirm = {
                openCodePendingAction = null
                // 首次放行：记下授权，然后直接启动，不再走状态位触发。
                uiScope.launch {
                    SettingsDataStore.setOpenCodeFirstRunConfirmed(true)
                    openCodeFirstRunConfirmed = true
                }
                openOpenCode()
            },
        )
    }

    // 长按菜单项弹出的工具菜单：与 Linux 工具环境页同一套（关闭 X / 复制密码）。
    val runtimeMenuLabel = runtimeMenuTarget?.let { stringResource(it.labelRes) }.orEmpty()
    GlassDialog(
        show = runtimeMenuTarget != null,
        backdrop = sceneBackdrop,
        title = runtimeMenuLabel,
        onDismissRequest = { runtimeMenuTarget = null },
    ) {
        Column {
            GlassDialogButton(
                onClick = {
                    runtimeStopTarget = runtimeMenuTarget
                    runtimeMenuTarget = null
                },
                role = GlassDialogButtonRole.Destructive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.linux_tool_stop, runtimeMenuLabel),
                    style = MiuixTheme.textStyles.button,
                )
            }
            if (runtimeMenuTarget == RuntimePanelEntry.OPENCODE) {
                GlassDialogButton(
                    onClick = {
                        runtimeMenuTarget = null
                        uiScope.launch {
                            val password = SettingsDataStore.openCodeServerPassword()
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("opencode", password))
                            Toast.makeText(context, R.string.open_code_password_copied, Toast.LENGTH_SHORT).show()
                        }
                    },
                    role = GlassDialogButtonRole.Normal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.open_code_copy_password),
                        style = MiuixTheme.textStyles.button,
                    )
                }
            }
        }
    }

    // 长按菜单项触发的停止确认：确认后才真的停，停完用 Toast 回报结果。
    val stopTargetLabel = runtimeStopTarget?.let { stringResource(it.labelRes) }.orEmpty()
    GlassDialog(
        show = runtimeStopTarget != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.runtime_stop_confirm_title, stopTargetLabel),
        summary = stringResource(R.string.runtime_stop_confirm_message, stopTargetLabel),
        onDismissRequest = { runtimeStopTarget = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.runtime_stop_confirm_action),
            onCancel = { runtimeStopTarget = null },
            onConfirm = {
                val target = runtimeStopTarget
                runtimeStopTarget = null
                if (target != null) stopRuntime(target)
            },
        )
    }

    var retainedDeleteMessage by remember { mutableStateOf<MessageMutationTarget?>(null) }
    messageDeleteTarget?.let { retainedDeleteMessage = it }
    val deleteMessageSummary = retainedDeleteMessage?.let { target ->
        if (target.laterTurnCount == 0) {
            stringResource(R.string.conversation_delete_message_body)
        } else {
            pluralStringResource(
                R.plurals.conversation_delete_later_turns,
                target.laterTurnCount,
                target.laterTurnCount,
            )
        }
    }
    GlassDialog(
        show = messageDeleteTarget != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.conversation_delete_message_title),
        summary = deleteMessageSummary,
        onDismissRequest = { messageDeleteTarget = null },
        onDismissFinished = { if (messageDeleteTarget == null) retainedDeleteMessage = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.action_delete),
            destructive = true,
            onCancel = { messageDeleteTarget = null },
            onConfirm = {
                retainedDeleteMessage?.let { target ->
                    agentState.deleteMessageTurn(target.messageId)
                }
                messageDeleteTarget = null
            },
        )
    }

    var retainedRegenerate by remember { mutableStateOf<MessageMutationTarget?>(null) }
    messageRegenerateTarget?.let { retainedRegenerate = it }
    val regenerateSummary = retainedRegenerate?.let { target ->
        if (target.laterTurnCount == 0) {
            stringResource(R.string.conversation_regenerate_current_turn)
        } else {
            pluralStringResource(
                R.plurals.conversation_regenerate_later_turns,
                target.laterTurnCount,
                target.laterTurnCount,
            )
        }
    }
    GlassDialog(
        show = messageRegenerateTarget != null,
        backdrop = sceneBackdrop,
        title = stringResource(R.string.conversation_regenerate_title),
        summary = regenerateSummary,
        onDismissRequest = { messageRegenerateTarget = null },
        onDismissFinished = { if (messageRegenerateTarget == null) retainedRegenerate = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.action_regenerate),
            destructive = true,
            onCancel = { messageRegenerateTarget = null },
            onConfirm = {
                retainedRegenerate?.let { target ->
                    agentState.regenerateMessage(target.messageId)
                }
                messageRegenerateTarget = null
            },
        )
    }
}

private val CorePermissionAttentionIds = setOf(
    "background",
    "overlay",
    "accessibility",
    "notifications",
)

/** Magpie 首次运行的待确认状态。确认后直接调用 openMagpieGateway。 */
private enum class MagpiePendingAction {
    ConfirmFirstRun,
}

/** Dsh 首次运行的待确认状态。确认后直接调用 openDsh。 */
private enum class DshPendingAction {
    ConfirmFirstRun,
}

/** Opencode 首次运行的待确认状态。确认后直接调用 openOpenCode。 */
private enum class OpenCodePendingAction {
    ConfirmFirstRun,
}

private data class MessageMutationTarget(
    val messageId: String,
    val laterTurnCount: Int,
)
