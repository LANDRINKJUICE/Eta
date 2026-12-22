package io.github.mangi.eta.ui.components.pane
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.fastRoundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.chrisbanes.haze.HazeState
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.app.LocalTopLayer
import io.github.mangi.eta.ui.app.rememberEtaPredictiveDismissState
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import io.github.mangi.eta.ui.components.TopLayerHost
import io.github.mangi.eta.ui.components.TopLayerState
import androidx.compose.runtime.getValue

private object ConversationPaneMetrics {
    val PaneMaxWidth = EtaSpacing.xxs * 170
    val PaneWidthFraction = 0.84f
    const val ChatScrimAlpha = 0.16f
    const val SettleDampingRatio = 1f
    // 与 EtaMotion.layout 同刚度；侧栏推移不该比全局布局弹簧慢半拍。
    const val SettleStiffness = 420f
    const val SettleVisibilityThresholdPx = 0.5f
    const val SettlePositionThresholdFraction = 0.5f
}

@Composable
fun ConversationSidePaneScaffold(
    state: ConversationPaneUiState,
    visible: Boolean,
    backHandlerEnabled: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSearchChange: (String) -> Unit,
    onNewConversation: () -> Unit = {},
    onConversationSelected: (String) -> Unit,
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModelProviders: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
    onOpenCharacters: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    activeModelLabel: String? = null,
    hasPermissionAttention: Boolean = false,
    hazeState: HazeState? = null,
    content: @Composable () -> Unit,
) {
    // 直接观察当前场景生命周期状态本身，需在进入 CREATED/STOPPED 时仍能收到变更，故不使用 collectAsStateWithLifecycle。
    val sceneLifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val existingTopLayer = LocalTopLayer.current
    // remember 不能放在条件里，否则 LocalTopLayer 在重组间切换会破坏 slot table。
    val fallbackTopLayer = remember { TopLayerState() }
    val activeTopLayer = existingTopLayer ?: fallbackTopLayer

    CompositionLocalProvider(LocalTopLayer provides activeTopLayer) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val paneWidth = minOf(maxWidth * ConversationPaneMetrics.PaneWidthFraction, ConversationPaneMetrics.PaneMaxWidth)
        val paneWidthPx = with(density) { paneWidth.toPx() }
        val anchors = remember(paneWidthPx) {
            DraggableAnchors {
                ConversationPaneAnchor.Closed at 0f
                ConversationPaneAnchor.Open at paneWidthPx
            }
        }
        val paneDragState = remember {
            AnchoredDraggableState(
                initialValue = if (visible) ConversationPaneAnchor.Open else ConversationPaneAnchor.Closed,
                anchors = anchors,
            )
        }
        val settleAnimation = remember {
            spring<Float>(
                dampingRatio = ConversationPaneMetrics.SettleDampingRatio,
                stiffness = ConversationPaneMetrics.SettleStiffness,
                visibilityThreshold = ConversationPaneMetrics.SettleVisibilityThresholdPx,
            )
        }
        val flingBehavior = AnchoredDraggableDefaults.flingBehavior(
            state = paneDragState,
            positionalThreshold = { distance ->
                distance * ConversationPaneMetrics.SettlePositionThresholdFraction
            },
            animationSpec = settleAnimation,
        )
        val currentVisible by rememberUpdatedState(visible)
        val currentOnOpen by rememberUpdatedState(onOpen)
        val currentOnDismiss by rememberUpdatedState(onDismiss)
        val dragInteractions = remember { MutableInteractionSource() }
        val isDragging by dragInteractions.collectIsDraggedAsState()
        val isRevealed by remember(paneDragState) {
            derivedStateOf {
                val offset = paneDragState.offset
                !offset.isNaN() && offset > 0.5f
            }
        }
        val panelListState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        // 搜索展开态属于整个侧栏，不能只放在 dock 内部：返回键与拖拽手势都在 scaffold 这里，
        // 必须能读到它才能做到「返回先收搜索、展开时横滑选字不被拖拽抢走」。
        var searchExpanded by rememberSaveable { mutableStateOf(false) }
        // 搜索态的副作用（键盘、焦点、清空查询）只在 scaffold 这一处做，避免两处重复实现。
        val setSearchExpanded: (Boolean) -> Unit = { expanded ->
            if (searchExpanded != expanded) {
                searchExpanded = expanded
                if (expanded) {
                    keyboard?.show()
                } else {
                    if (state.searchQuery.isNotEmpty()) onSearchChange("")
                    focusManager.clearFocus()
                    keyboard?.hide()
                }
            }
        }
        val closePane: () -> Unit = {
            // 搜索展开时返回/点遮罩先收搜索，不关闭侧栏；否则再侧滑时状态已错乱、划不动。
            if (searchExpanded) {
                setSearchExpanded(false)
            } else {
                focusManager.clearFocus()
                keyboard?.hide()
                if (currentVisible) {
                    currentOnDismiss()
                } else {
                    scope.launch { paneDragState.animateTo(ConversationPaneAnchor.Closed, settleAnimation) }
                }
            }
        }
        // 搜索展开时预测返回必须整段让位：否则手势提交后 paneBackProgress 会停在 1，
        // 而 closePane 只收搜索不关侧栏；下一帧 searchExpanded 翻 false，钳 0 解除，
        // offset 会瞬间变成 0 再被 resetKey 拉回，这就是「返回后屏幕闪一下」。
        // 用一个只认搜索态的 NavigationBackHandler 接管这一层返回，不参与位移计算。
        val searchBackState = rememberNavigationEventState(NavigationEventInfo.None)
        NavigationBackHandler(
            state = searchBackState,
            isBackEnabled = searchExpanded && backHandlerEnabled && sceneLifecycleState == Lifecycle.State.RESUMED,
            onBackCompleted = { setSearchExpanded(false) },
        )
        // 读取函数：手势期间只在绘制/布局期读进度，不触发整棵侧栏重组。
        val paneBackState = rememberEtaPredictiveDismissState(
            enabled = isRevealed && backHandlerEnabled && !searchExpanded &&
                sceneLifecycleState == Lifecycle.State.RESUMED,
            onDismiss = closePane,
            // 搜索展开时预测返回已禁用，但保留 Pair：收搜索那一帧 enabled 重新变 true，
            // 这里会顺带复位，避免上一次提交停在 1 的进度漏进下一次侧滑。
            resetKey = Pair(isRevealed, searchExpanded),
        )
        val paneBackProgress: () -> Float = { paneBackState.value() }
        // 上一次预测返回提交后进度停在 1；若不清掉，重新侧滑时
        // offset = foregroundOffset*(1-progress) 会让侧栏在整个拖动过程都不动，
        // 直到 isRevealed 翻转才突然出现——这正是「点开输入框返回后再侧滑划不动」。
        // 手动拖动开始就复位，预测返回手势不置 isDragging，不会互相干扰。
        LaunchedEffect(isDragging) {
            if (isDragging) paneBackState.reset()
        }
        LaunchedEffect(isRevealed) {
            if (isRevealed) {
                focusManager.clearFocus()
                keyboard?.hide()
            } else if (searchExpanded) {
                // 侧栏关闭时收掉残留搜索态，避免下次划开时输入框已聚焦、手势被吞。
                setSearchExpanded(false)
            }
        }

        SideEffect {
            paneDragState.updateAnchors(anchors)
        }

        LaunchedEffect(visible, paneWidthPx) {
            if (!visible && isRevealed) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
            val target = if (visible) ConversationPaneAnchor.Open else ConversationPaneAnchor.Closed
            if (paneDragState.targetValue != target || paneDragState.settledValue != target) {
                paneDragState.animateTo(target, settleAnimation)
            }
        }

        LaunchedEffect(paneDragState) {
            conversationPaneSettledValues(paneDragState) { isDragging }.collectLatest { settledValue ->
                val settledOpen = settledValue == ConversationPaneAnchor.Open
                if (settledOpen != currentVisible) {
                    if (settledOpen) {
                        currentOnOpen()
                    } else {
                        focusManager.clearFocus()
                        keyboard?.hide()
                        currentOnDismiss()
                    }
                }
            }
        }

        // drawWithContent 是非组合 lambda，颜色必须在组合期取好。
        val scrimColor = Eta.colors.scrim
        Box(
            modifier = Modifier.fillMaxSize()
                .clipToBounds()
                // 侧栏的半透明玻璃面要透出首页同款底色，不能被实底 card 盖住：
                // 0.86 的 panel 叠在 card 上还是那块死板的实底。
                .background(Eta.colors.background)
                // 手势由共同容器拥有，侧栏和聊天舞台均可拖动；子级先处理滚动与选择。
                .anchoredDraggable(
                    state = paneDragState,
                    reverseDirection = false,
                    orientation = Orientation.Horizontal,
                    // 搜索框聚焦时输入框需要横滑选字；让 anchoredDraggable 让位，避免手势打架。
                    enabled = !searchExpanded && backHandlerEnabled && sceneLifecycleState == Lifecycle.State.RESUMED,
                    flingBehavior = flingBehavior,
                    interactionSource = dragInteractions,
                ),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            // 两个槽位并排测量和放置，由同一位移推移；不在聊天内容下面叠放侧栏。
            // 侧栏保留组合，避免每次起手重新创建列表和搜索框。
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    ConversationPanePanel(
                        state = state,
                        width = paneWidth,
                        listState = panelListState,
                        isRevealed = isRevealed,
                        searchExpanded = searchExpanded,
                        onSearchExpandedChange = setSearchExpanded,
                        activeModelLabel = activeModelLabel,
                        hasPermissionAttention = hasPermissionAttention,
                        hazeState = hazeState,
                        onSearchChange = onSearchChange,
                        onNewConversation = onNewConversation,
                        onConversationSelected = onConversationSelected,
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
                        modifier = Modifier
                            .focusProperties { onEnter = { if (!isRevealed) cancelFocusChange() } }
                            .focusGroup()
                            .then(if (!isRevealed) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .drawWithContent {
                                drawContent()
                                val progress = conversationPaneMotion(paneDragState.offset, paneWidthPx).progress *
                                    (1f - paneBackProgress())
                                drawRect(scrimColor.copy(alpha = scrimColor.alpha * ConversationPaneMetrics.ChatScrimAlpha * progress))
                            }
                            .background(Eta.colors.background),
                    ) {
                        Box(
                            modifier = Modifier
                                .focusProperties {
                                    onEnter = { if (isRevealed) cancelFocusChange() }
                                }
                                .focusGroup()
                                .then(if (isRevealed) Modifier.clearAndSetSemantics {} else Modifier),
                        ) {
                            content()
                        }
                        if (isRevealed) {
                            Box(
                                modifier = Modifier.fillMaxSize().clickable(
                                    interactionSource = null,
                                    indication = null,
                                    onClickLabel = stringResource(R.string.action_close),
                                    onClick = closePane,
                                ),
                            )
                        }
                    }
                },
            ) { measurables, constraints ->
                val panel = measurables[0].measure(
                    Constraints.fixed(paneWidthPx.fastRoundToInt(), constraints.maxHeight),
                )
                val page = measurables[1].measure(
                    Constraints.fixed(constraints.maxWidth, constraints.maxHeight),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // 物理左侧是会话区；不随 RTL 改变两个槽位的关系。
                    val dragMotion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                    // 与拖拽进度相乘而不是二选一：手势提交后进度停在终值，
                    // 侧栏自己的关闭动画还要继续把 foregroundOffset 收到 0，二选一会卡在半开位置。
                    val offset = (dragMotion.foregroundOffset * (1f - paneBackProgress())).fastRoundToInt()
                    panel.placeWithLayer(offset - panel.width, 0)
                    page.placeWithLayer(offset, 0)
                }
            }
        }
        if (fallbackTopLayer != null) {
            TopLayerHost(fallbackTopLayer)
        }
    }
    }
}
