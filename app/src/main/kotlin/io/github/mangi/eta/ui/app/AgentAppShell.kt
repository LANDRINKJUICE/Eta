package io.github.mangi.eta.ui.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import io.github.mangi.eta.ui.components.EtaPopupItem
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.TtsProvider
import io.github.mangi.eta.data.repository.SpeechSettingsRepository
import io.github.mangi.eta.ui.components.AdaptiveTopAppBar
import io.github.mangi.eta.ui.components.AgentTopBarChatHeader
import io.github.mangi.eta.ui.components.ChatImagePreviewHost
import io.github.mangi.eta.ui.components.pane.ConversationSidePaneScaffold
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.TopBarBackButton
import io.github.mangi.eta.ui.components.TopBarBackdrop
import io.github.mangi.eta.ui.components.captureGlassBackdrop
import io.github.mangi.eta.ui.components.progressiveTopBarBackdrop
import io.github.mangi.eta.ui.components.rememberGlassBackdrop
import io.github.mangi.eta.ui.layout.rememberIsWideScreen
import io.github.mangi.eta.ui.model.AgentModelPickerUiState
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBackdrop
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaTopBarDefaults
import io.github.mangi.eta.ui.design.components.etaPopoverSurface
import io.github.mangi.eta.ui.design.components.EtaPopupScrim
import io.github.mangi.eta.ui.design.components.ProvideEtaWindowBackOwner
import io.github.mangi.eta.ui.design.components.etaMotionMs
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.mangi.eta.ui.state.displayName

/**
 * Agent App 统一壳层。
 *
 * - 负责全局 Scaffold、状态栏/横向安全边距、顶层工具栏。
 * - 首页工具栏只保留历史入口与溢出菜单，保持聊天舞台干净。
 * - 非首页子路由统一提供返回按钮与标题，避免每个页面各自像独立设置页。
 * - Settings 由标准二级页骨架自己提供 TopAppBar，壳层在此路由不重复绘制。
 */
@Composable
internal fun AgentAppShell(
    currentRoute: AppRoute?,
    isCurrentRoute: Boolean,
    conversationPaneState: ConversationPaneUiState?,
    isConversationPaneOpen: Boolean,
    onBack: () -> Unit,
    onOpenConversationPane: () -> Unit,
    onDismissConversationPane: () -> Unit,
    onSearchConversations: (String) -> Unit,
    onNewConversation: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    runtimeStates: Map<RuntimePanelEntry, RuntimePanelState>,
    onOpenRuntime: (RuntimePanelEntry) -> Unit,
    onStopRuntime: (RuntimePanelEntry) -> Unit,
    onCopyPanelLink: (RuntimePanelEntry) -> Unit,
    onRefreshRuntimeEntries: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
    onOpenCharacters: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModelProviders: () -> Unit,
    modifier: Modifier = Modifier,
    homeTitle: String? = null,
    homeCharacter: io.github.mangi.eta.ui.components.RoleplayChatUi? = null,
    homeModelPickerState: AgentModelPickerUiState? = null,
    isHomeStreaming: Boolean = false,
    hasPermissionAttention: Boolean = false,
    onHomeModelSelected: (String) -> Unit = {},
    onOpenCharacter: () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    // 首页聊天区与侧栏共用同一份 Haze source：侧栏打开时页面被整体推右，
    // 两者在同一个窗口里，侧栏的模糊层也要能引用这份 state 才能与首页的玻璃质感一致。
    val homeHazeState = rememberHazeState()

    val pageContent: @Composable () -> Unit = {
        val pageBackdrop = rememberGlassBackdrop()
        val isHome = currentRoute is AppRoute.Home
        val topBar: @Composable (EtaBackdrop?) -> Unit = { effectiveBackdrop ->
            if (currentRoute !is AppRoute.Settings) {
                AgentTopBar(
                    route = currentRoute,
                    isCurrentRoute = isCurrentRoute,
                    backdrop = effectiveBackdrop,
                    hazeState = homeHazeState.takeIf { isHome },
                    onBack = onBack,
                    onOpenConversationPane = onOpenConversationPane,
                    onNewConversation = onNewConversation,
                    onOpenTerminal = onOpenTerminal,
                    onOpenBrowser = onOpenBrowser,
                    runtimeStates = runtimeStates,
                    onOpenRuntime = onOpenRuntime,
                    onStopRuntime = onStopRuntime,
                    onCopyPanelLink = onCopyPanelLink,
                    onRefreshRuntimeEntries = onRefreshRuntimeEntries,
                    homeTitle = homeTitle,
                    homeCharacter = homeCharacter,
                    homeModelPickerState = homeModelPickerState,
                    isHomeStreaming = isHomeStreaming,
                    onHomeModelSelected = onHomeModelSelected,
                    onOpenCharacter = onOpenCharacter,
                )
            }
        }
        // 只有 Home 顶栏模糊消息流：内容先画、顶栏后画，Haze 才能在同一窗口取到源。
        if (isHome) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val topBarInset = with(LocalDensity.current) {
                        WindowInsets.systemBars
                            .only(WindowInsetsSides.Top)
                            .getTop(this)
                            .toDp() + EtaDimens.topBarHeight
                    }
                    CompositionLocalProvider(LocalHomeHazeState provides homeHazeState) {
                        content(PaddingValues(top = topBarInset))
                    }
                }
                topBar(pageBackdrop)
            }
        } else {
            Column(
                // 只由顶栏自己消费系统栏 inset。这里再套一层会把整棵子树推低一个状态栏高度，
                // 且与 HomeTopBar / AdaptiveTopAppBar / EtaScaffoldPage 的 inset 叠成两三倍。
                modifier = Modifier.fillMaxSize(),
            ) {
                topBar(pageBackdrop)
                CompositionLocalProvider(LocalGlassPageBackdrop provides pageBackdrop) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                            .captureGlassBackdrop(pageBackdrop),
                    ) {
                        content(PaddingValues())
                    }
                }
            }
        }
    }

    val shellContent: @Composable () -> Unit = {
        if (conversationPaneState != null && currentRoute is AppRoute.Home) {
            ConversationSidePaneScaffold(
                state = conversationPaneState,
                visible = isConversationPaneOpen,
                backHandlerEnabled = isCurrentRoute,
                onOpen = onOpenConversationPane,
                onDismiss = onDismissConversationPane,
                onSearchChange = onSearchConversations,
                onNewConversation = onNewConversation,
                onConversationSelected = onSelectConversation,
                onConversationTogglePin = onConversationTogglePin,
                onConversationRename = onConversationRename,
                onConversationExport = onConversationExport,
                onConversationDelete = onConversationDelete,
                onOpenSettings = onOpenSettings,
                onOpenModelProviders = onOpenModelProviders,
                onOpenTools = onOpenTools,
                onOpenSkills = onOpenSkills,
                onOpenScheduledTasks = onOpenScheduledTasks,
                onOpenCharacters = onOpenCharacters,
                onOpenPermissions = onOpenPermissions,
                activeModelLabel = homeModelPickerState?.selectedModel?.displayName,
                hasPermissionAttention = hasPermissionAttention,
                hazeState = homeHazeState,
            ) {
                pageContent()
            }
        } else {
            pageContent()
        }
    }

    if (LocalChatImagePreviewer.current != null) {
        Box(modifier = modifier.fillMaxSize()) {
            shellContent()
        }
    } else {
        ChatImagePreviewHost(modifier = modifier) {
            shellContent()
        }
    }
}

@Composable
private fun AgentTopBar(
    route: AppRoute?,
    isCurrentRoute: Boolean,
    backdrop: EtaBackdrop?,
    hazeState: HazeState? = null,
    onBack: () -> Unit,
    onOpenConversationPane: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    runtimeStates: Map<RuntimePanelEntry, RuntimePanelState>,
    onOpenRuntime: (RuntimePanelEntry) -> Unit,
    onStopRuntime: (RuntimePanelEntry) -> Unit,
    onCopyPanelLink: (RuntimePanelEntry) -> Unit,
    onRefreshRuntimeEntries: () -> Unit,
    homeTitle: String?,
    homeCharacter: io.github.mangi.eta.ui.components.RoleplayChatUi?,
    homeModelPickerState: AgentModelPickerUiState?,
    isHomeStreaming: Boolean,
    onHomeModelSelected: (String) -> Unit,
    onOpenCharacter: () -> Unit,
) {
    val isHome = route is AppRoute.Home
    if (isHome && homeModelPickerState != null) {
        HomeTopBar(
            backdrop = backdrop,
            hazeState = hazeState,
            isCurrentRoute = isCurrentRoute,
            onOpenConversationPane = onOpenConversationPane,
            onNewConversation = onNewConversation,
            onOpenTerminal = onOpenTerminal,
            onOpenBrowser = onOpenBrowser,
            runtimeStates = runtimeStates,
            onOpenRuntime = onOpenRuntime,
            onStopRuntime = onStopRuntime,
            onCopyPanelLink = onCopyPanelLink,
            onRefreshRuntimeEntries = onRefreshRuntimeEntries,
        ) {
            AgentTopBarChatHeader(
                conversationTitle = homeTitle,
                character = homeCharacter,
                state = homeModelPickerState,
                isStreaming = isHomeStreaming,
                onModelSelected = onHomeModelSelected,
                onOpenCharacter = onOpenCharacter,
            )
        }
        return
    }

    AdaptiveTopAppBar(
        title = titleForRoute(route),
        backdrop = backdrop,
        expandable = route !is AppRoute.Terminal && !rememberIsWideScreen(),
        navigationIcon = { TopBarBackButton(onClick = onBack) },
        actions = {},
    )
}

@Composable
private fun HomeTopBar(
    backdrop: EtaBackdrop?,
    hazeState: HazeState? = null,
    isCurrentRoute: Boolean,
    onOpenConversationPane: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    runtimeStates: Map<RuntimePanelEntry, RuntimePanelState>,
    onOpenRuntime: (RuntimePanelEntry) -> Unit,
    onStopRuntime: (RuntimePanelEntry) -> Unit,
    onCopyPanelLink: (RuntimePanelEntry) -> Unit,
    onRefreshRuntimeEntries: () -> Unit,
    centerContent: @Composable () -> Unit,
) {
    val surfaceColor = Eta.colors.background
    val progressiveSource = progressiveTopBarBackdrop(backdrop)
    // 底色只在主题切换时变：记住顶栏渐变，首页顶栏随运行时状态频繁重组时不必逐帧新建。
    val fallbackBrush = remember(surfaceColor) { EtaTopBarDefaults.bandBrush(surfaceColor) }
    TopBarBackdrop(
        progressiveBackdrop = progressiveSource,
        backgroundColor = surfaceColor,
        fallbackBrush = fallbackBrush,
        hazeState = hazeState,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top))
                .padding(horizontal = EtaTopBarDefaults.HorizontalPadding)
                .height(HomeTopBarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIconButton(
                icon = Icons.Rounded.Menu,
                contentDescription = stringResource(R.string.action_conversation_history),
                onClick = onOpenConversationPane,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = EtaSpacing.s),
                contentAlignment = Alignment.Center,
            ) {
                centerContent()
            }
            TopBarOverflowMenu(
                isCurrentRoute = isCurrentRoute,
                onNewConversation = onNewConversation,
                onOpenTerminal = onOpenTerminal,
                onOpenBrowser = onOpenBrowser,
                runtimeStates = runtimeStates,
                onOpenRuntime = onOpenRuntime,
                onStopRuntime = onStopRuntime,
                onCopyPanelLink = onCopyPanelLink,
                onRefreshRuntimeEntries = onRefreshRuntimeEntries,
            )
        }
    }
}

@Composable
private fun TopBarOverflowMenu(
    isCurrentRoute: Boolean,
    onNewConversation: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    runtimeStates: Map<RuntimePanelEntry, RuntimePanelState>,
    onOpenRuntime: (RuntimePanelEntry) -> Unit,
    onStopRuntime: (RuntimePanelEntry) -> Unit,
    onCopyPanelLink: (RuntimePanelEntry) -> Unit,
    onRefreshRuntimeEntries: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    // 长按面板项后弹出的二级菜单（关闭 X / 复制密码），与上级菜单同一套组件。
    var subMenuEntry by remember { mutableStateOf<RuntimePanelEntry?>(null) }
    LaunchedEffect(isCurrentRoute) {
        if (!isCurrentRoute) showMenu = false
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var anchorBounds by remember { mutableStateOf<Rect?>(null) }
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsStateWithLifecycle(initialValue = null)
    val hasSpeechPlayback = speechSettings?.let { it.tts != TtsProvider.NONE } == true
    val autoReadEnabled = speechSettings?.chatAutoSpeak == true
    val newConversationText = stringResource(R.string.action_new_conversation)
    val openTerminalText = stringResource(R.string.action_open_terminal)
    val openBrowserText = stringResource(R.string.action_open_browser)
    val autoReadText = stringResource(
        if (autoReadEnabled) R.string.speech_disable_auto_read else R.string.speech_enable_auto_read,
    )
    val submenuEnterMs = etaMotionMs(EtaMotion.fast)
    val submenuExitMs = etaMotionMs(EtaMotion.closeMs)

    Box(modifier = Modifier.onGloballyPositioned { anchorBounds = it.boundsInWindow() }) {
        EtaIconButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = stringResource(R.string.action_more),
            onClick = {
                // 展开前重新探测安装状态与运行状态：在别处装好、卸载或刚停掉，
                // 菜单项都要立刻反映真实情况，否则状态灯显示的是上一轮的旧值。
                onRefreshRuntimeEntries()
                showMenu = true
            },
        )
    }

    if (isCurrentRoute) {
        if (subMenuEntry == null) {
            AnchoredOverflowMenu(
                anchorBounds = anchorBounds,
                onDismissRequest = { showMenu = false },
                show = showMenu,
            ) {
                EtaPopupItem(
                    text = newConversationText,
                    icon = Icons.Rounded.AddComment,
                    onClick = { showMenu = false; onNewConversation() },
                )
                EtaPopupItem(
                    text = openTerminalText,
                    icon = Icons.Rounded.Computer,
                    onClick = { showMenu = false; onOpenTerminal() },
                )
                // 三个外部程序面板共用一套交互：点开 = 启动并打开，长按 = 停下来。
                // 运行中的项在行尾亮一颗呼吸灯，未运行就是普通单行项——
                // 状态看得见，但不占第二行、也不三项各写一句「长按停止」。
                RuntimePanelEntry.entries.forEach { entry ->
                    val state = runtimeStates[entry] ?: return@forEach
                    EtaPopupItem(
                        text = stringResource(entry.labelRes),
                        running = state == RuntimePanelState.RUNNING,
                        icon = ImageVector.vectorResource(entry.iconRes),
                        onClick = { showMenu = false; onOpenRuntime(entry) },
                        // 长按一律可用：停止失败后运行状态可能被判成「未运行」，
                        // 若这时禁用长按，用户就再也进不去菜单重试。
                        // 能不能关由子菜单里的「关闭 X」自己判断，没跑就提示未在运行。
                        onLongClick = {
                            subMenuEntry = entry
                        },
                    )
                }
                EtaPopupItem(
                    text = openBrowserText,
                    icon = Icons.Rounded.Public,
                    onClick = { showMenu = false; onOpenBrowser() },
                )
                if (hasSpeechPlayback) {
                    EtaPopupItem(
                        text = autoReadText,
                        icon = if (autoReadEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        onClick = {
                            showMenu = false
                            speechSettings?.let { current ->
                                scope.launch {
                                    SpeechSettingsRepository.save(current.copy(chatAutoSpeak = !current.chatAutoSpeak))
                                }
                            }
                        },
                    )
                }
            }
        }
        val activeSubMenuEntry = subMenuEntry
        if (activeSubMenuEntry != null) {
            AnchoredOverflowMenu(
                anchorBounds = anchorBounds,
                onDismissRequest = { subMenuEntry = null; showMenu = false },
                show = showMenu,
            ) {
                AnimatedContent(
                    targetState = activeSubMenuEntry,
                    transitionSpec = {
                        (fadeIn(tween(submenuEnterMs, easing = EtaMotion.easeOut)) +
                            scaleIn(tween(submenuEnterMs, easing = EtaMotion.easeOut), initialScale = 0.96f))
                            .togetherWith(
                                fadeOut(tween(submenuExitMs, easing = EtaMotion.easeIn)) +
                                    scaleOut(tween(submenuExitMs, easing = EtaMotion.easeIn), targetScale = 0.96f),
                            )
                    },
                    label = "runtime_submenu",
                ) { entry ->
                    // AnimatedContent 会把每个子项都摆到同一个 contentAlignment 位置（TopStart），
                    // 直接放多个 EtaPopupItem 会全部叠在同一格（用户看到「复制登录链接」和「关闭 X」压在一起）。
                    Column {
                        EtaPopupItem(
                            text = stringResource(entry.stopLabelRes),
                            icon = Icons.Rounded.Close,
                            onClick = {
                                subMenuEntry = null
                                showMenu = false
                                onStopRuntime(entry)
                            },
                        )
                        EtaPopupItem(
                            text = stringResource(R.string.action_copy_login_link),
                            icon = Icons.Rounded.ContentCopy,
                            onClick = {
                                subMenuEntry = null
                                showMenu = false
                                onCopyPanelLink(entry)
                            },
                        )
                        if (entry == RuntimePanelEntry.OPENCODE) {
                            EtaPopupItem(
                                text = stringResource(R.string.open_code_copy_password),
                                icon = Icons.Rounded.ContentCopy,
                                onClick = {
                                    subMenuEntry = null
                                    showMenu = false
                                    scope.launch {
                                        val password = SettingsDataStore.openCodeServerPassword()
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("opencode", password))
                                        Toast.makeText(
                                            context,
                                            R.string.open_code_password_copied,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnchoredOverflowMenu(
    anchorBounds: Rect?,
    onDismissRequest: () -> Unit,
    show: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // shadcn DropdownMenu/DropdownMenuContent：fade-in-0 + zoom-in-95 + slide-in-from-top-2，
    // tw-animate-css 默认 150ms / cubic-bezier(0.25,0.1,0.25,1)，退出反向同步。
    val openMs = etaMotionMs(EtaMotion.fast)
    val closeMs = etaMotionMs(EtaMotion.fast)
    // 关闭时保留组合把退出动画播完，否则点空白/返回会瞬间消失（用户点名的“更多选项僵硬”）。
    var rendered by remember { mutableStateOf(show) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(show, openMs, closeMs) {
        if (show) {
            rendered = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = openMs,
                    easing = EtaMotion.cssEase,
                ),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = closeMs,
                    easing = EtaMotion.cssEase,
                ),
            )
            rendered = false
        }
    }
    if (!show && !rendered) return
    val density = LocalDensity.current
    // shadcn `data-[side=bottom]:slide-in-from-top-2` = Tailwind spacing 2 = 8dp。
    val slideFromTopPx = with(density) { EtaSpacing.s.toPx() }
    val marginPx = with(density) { EtaSpacing.s.roundToPx() }
    val gapPx = with(density) { EtaSpacing.xs.roundToPx() }
    val buttonBounds = anchorBounds
    val positionProvider = remember(buttonBounds, density) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                providerAnchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val button = buttonBounds
                val windowBounds = IntRect(0, 0, windowSize.width, windowSize.height)
                val rawX = if (button == null) {
                    windowBounds.right - popupContentSize.width
                } else {
                    button.right.toInt() - popupContentSize.width
                }
                val rawY = if (button == null) marginPx else button.bottom.toInt() + gapPx
                val maxX = (windowBounds.right - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                val maxY = (windowBounds.bottom - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
                return IntOffset(
                    x = rawX.coerceIn(marginPx, maxX),
                    y = rawY.coerceIn(marginPx, maxY),
                )
            }
        }
    }
    // 先铺一层随 progress 淡入的遮罩（全屏 Popup，排在菜单窗口下面），菜单才有“浮起来”的层次。
    // 返回手势状态建在 Popup 的 composition 里才绑得上 popup 窗口的返回分发器（建在外层会挂到 Activity，
    // popup 有焦点时收不到）。遮罩是另一个全屏 window，只能经这个 holder 读同一份手势进度。
    val backState = remember { mutableStateOf<EtaDismissProgressState?>(null) }
    EtaPopupScrim(
        progress = { progress.value * (1f - (backState.value?.value() ?: 0f)) },
        onDismiss = onDismissRequest,
    )
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        ProvideEtaWindowBackOwner {
            val predictiveBack = rememberEtaPredictiveDismissState(
                enabled = show,
                onDismiss = onDismissRequest,
                resetKey = show,
            )
            SideEffect { backState.value = predictiveBack }
            Column(
                modifier = Modifier
                    // 下拉菜单用标准面板宽，不再是贴边展开的一整条横幅。
                    .width(EtaDimens.menuWidth)
                    // 从右上角（菜单按钮处）向下弹出：缩放原点在触发器一侧，而不是从中心放大。
                    .graphicsLayer {
                        // 手势期只在绘制期读 backProgress，不触发组合期重组。
                        val p = (progress.value * (1f - predictiveBack.value())).coerceIn(0f, 1f)
                        val scale = 0.95f + 0.05f * p
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(1f, 0f)
                        translationY = -(1f - p) * slideFromTopPx
                        alpha = p
                    }
                    .shadow(EtaDimens.cardShadow, EtaShapes.large, clip = false)
                    // popup 是独立 window，Haze 够不到：用半透明的 popover 透出底下内容，补出玻璃感。
                    .etaPopoverSurface(EtaShapes.large, background = Eta.colors.popover.copy(alpha = 0.93f))
                    .padding(vertical = EtaSpacing.xs),
                content = content,
            )
        }
    }
}

@Composable
private fun titleForRoute(route: AppRoute?): String = when (route) {
    is AppRoute.Home, is AppRoute.Browser -> ""
    is AppRoute.Terminal -> stringResource(R.string.route_terminal)
    is AppRoute.Tools -> stringResource(R.string.route_tools)
    is AppRoute.Capabilities -> stringResource(route.capability?.titleRes ?: R.string.capability_title)
    is AppRoute.CapabilityEndpoint -> stringResource(R.string.capability_endpoint_detail_title)
    is AppRoute.CapabilityDeepSeek -> stringResource(R.string.capability_row_deepseek)
    is AppRoute.ImageGenSettings -> stringResource(R.string.image_gen_settings_title)
    is AppRoute.ImageGenGallery -> stringResource(R.string.image_gen_gallery_title)
    is AppRoute.Skills -> stringResource(R.string.route_skills)
    is AppRoute.ScheduledTasks -> stringResource(R.string.route_scheduled_tasks)
    is AppRoute.ScheduledTaskDetail -> stringResource(R.string.route_scheduled_task_detail)
    is AppRoute.ScheduledTaskEditor -> stringResource(
        if (route.taskId.isNullOrBlank()) R.string.route_scheduled_task_new else R.string.route_scheduled_task_edit,
    )
    is AppRoute.Subagents -> stringResource(R.string.ui_misc_route_subagents)
    is AppRoute.ConversationTitleSettings -> stringResource(R.string.conversation_title_settings_title)
    is AppRoute.AssistantOverlaySettings -> stringResource(R.string.assistant_overlay_settings_title)
    is AppRoute.Characters -> stringResource(R.string.conversation_dock_characters)
    is AppRoute.CharacterDetail -> stringResource(R.string.ui_misc_route_character_detail)
    is AppRoute.CharacterEditor -> stringResource(R.string.ui_misc_route_character_editor)
    is AppRoute.CharacterPersona -> stringResource(R.string.ui_misc_route_character_persona)
    is AppRoute.CharacterMemory -> stringResource(R.string.ui_misc_route_character_memory)
    is AppRoute.Permissions -> stringResource(R.string.route_permissions)
    is AppRoute.SystemEnhance -> stringResource(R.string.route_system_enhancements)
    is AppRoute.Settings -> stringResource(R.string.route_settings)
    is AppRoute.SpeechSettings -> stringResource(R.string.speech_settings_title)
    is AppRoute.SpeechRecognition -> stringResource(R.string.speech_recognition_title)
    is AppRoute.SpeechSynthesis -> stringResource(R.string.speech_synthesis_title)
    is AppRoute.SpeechOss -> stringResource(R.string.speech_oss_title)
    is AppRoute.AppearanceSettings -> stringResource(R.string.appearance_title)
    is AppRoute.DataBackup -> stringResource(R.string.data_backup_title)
    is AppRoute.Memory -> stringResource(R.string.route_memory)
    is AppRoute.Presets -> stringResource(R.string.route_presets)
    is AppRoute.PresetEditor -> stringResource(R.string.route_preset_editor)
    is AppRoute.PresetTemplates -> stringResource(R.string.route_preset_templates)
    is AppRoute.PresetVersionHistory -> stringResource(R.string.route_preset_history)
    is AppRoute.PresetAudit -> stringResource(R.string.route_preset_audit)
    is AppRoute.LinuxEnvironment -> stringResource(R.string.route_linux_environment)
    is AppRoute.Workspace -> stringResource(R.string.capability_workspace)
    is AppRoute.SharedFolders -> stringResource(R.string.route_shared_folders)
    is AppRoute.LinuxFiles -> stringResource(R.string.route_linux_files)
    is AppRoute.ModelProviders -> stringResource(R.string.route_model_providers)
    is AppRoute.CommunityCatalog -> stringResource(R.string.catalog_i18n_title)
    is AppRoute.CommunityCatalogProvider -> stringResource(R.string.catalog_i18n_select_models)
    is AppRoute.Sites -> stringResource(R.string.route_sites)
    is AppRoute.SiteDetail -> stringResource(R.string.route_site_detail)
    is AppRoute.McpServers -> stringResource(R.string.route_mcp_servers)
    is AppRoute.McpServerDetail -> stringResource(R.string.route_mcp_server_detail)
    is AppRoute.ModelProviderDetail -> stringResource(R.string.route_provider_details)
    is AppRoute.ModelProviderNew -> stringResource(R.string.route_new_provider)
    null -> stringResource(R.string.app_name)
}

private val HomeTopBarHeight = EtaDimens.topBarHeight
