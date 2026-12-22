package io.github.mangi.eta.ui.app

import android.util.Log
import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.ExperimentalTransitionApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.EtaNavKey
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.reflect.KClass

/** 全屏侧滑返回方向（跟着布局方向 LTR/RTL 走）：和系统 PredictiveBackHandler 无关，只是 entry 声明的全屏手势方向。 */
enum class EtaNavSwipeDirection { LeftToRight, RightToLeft }

/** 路由条目 DSL，等价于旧 NavDisplay 的 entry<T>(swipeDismiss) { route -> ... }。 */
class EtaNavEntryScope {
    val entries = mutableMapOf<KClass<*>, EtaNavEntry<*>>()

    inline fun <reified T : EtaNavKey> entry(
        swipeDismiss: EtaNavSwipeDirection? = null,
        noinline content: @Composable (T) -> Unit,
    ) {
        entries[T::class] = EtaNavEntry(swipeDismiss, content)
    }
}

class EtaNavEntry<T : EtaNavKey>(
    val swipeDismiss: EtaNavSwipeDirection?,
    val content: @Composable (T) -> Unit,
)

/** 推入/返回方向由导航动作决定；不能从已被 pop 的栈里反推（旧栈顶已不在栈中）。 */
private enum class EtaNavDirection { Push, Pop }

/**
 * 当前过渡是不是「手势驱动」。用普通 var 而不是快照状态：transitionSpec 在过渡开始那一刻读它，
 * 我们按「先置位、再 seekTo/animateTo」的顺序写，所以无需重组就能拿到新值。
 */
private class GestureTransitionFlag {
    var active = false
}

/**
 * 手势过渡（AnimatedContent 的 ContentTransform）时长：SeekableTransitionState 按 fraction 采样
 * 这些 transition，所以 enter/exit 必须同时长且线性，fraction 才等于「手指位移 / 屏宽」。
 */
private const val GestureTransitionMs = 300

/** 上一页在跟手滑出时从左侧 1/3 屏宽处视差跟进。 */
private const val GestureParallaxDivisor = 3f

/**
 * 松手后把剩余 fraction 收完的时长上限/下限。默认 animateTo 是「剩余 fraction × 过渡时长」线性跑完，
 * 300ms 的过渡在 0.3 处松手只剩 210ms 线性 → 观感就是「嗖一下过去」。
 * 按剩余距离给时长（上限 480ms、下限 180ms）+ easeOut 减速，滑出的卡片是缓缓停住而不是被抽走。
 */
private const val GestureSettleMs = 480
private const val GestureSettleMinMs = 180

/**
 * 全屏侧滑返回的松手阈值：横移超过屏宽的一半算 1.0，过 0.3 即提交（≈ 屏宽 15%）。
 * 取 0.3 而不是 0.5：能滑过屏宽六分之一就算有心返回，太晚提交会像没反应。
 */
private const val FullScreenDismissThreshold = 0.3f

/**
 * 全屏侧滑返回的跟手手势。和系统边缘预测返回共用同一个 [EtaDismissProgressState]：
 * 系统手势回传 progress，这里按横移距离折算 progress，共用同一份变换（平移方向 /
 * 缩放 / 模糊 / 圆角 / 底板全由 backState 决定）。设置里的「全屏侧滑返回」就是
 * swipeDismiss 这个字段：只有当前 entry 声明了它（且还有上一页）才会挂这个手势。
 *
 * 用 `detectHorizontalDragGestures` 的非挂起回调 + `scope.launch` 驱动共享状态：`awaitEachGesture`
 * 的 restricted suspension scope 不允许调用 backState 的挂起函数（编译期报错），回调里 launch 即可。
 */
private fun Modifier.fullScreenSwipeDismissGesture(
    routeKey: EtaNavKey,
    backState: EtaDismissProgressState,
    direction: EtaNavSwipeDirection,
    closeMs: Int,
    motionEnabled: Boolean,
    onDismiss: () -> Unit,
    coroutineScope: CoroutineScope,
): Modifier = pointerInput(routeKey, backState, direction, closeMs, motionEnabled) {
    val edge = if (direction == EtaNavSwipeDirection.LeftToRight) {
        BackEventCompat.EDGE_LEFT
    } else {
        BackEventCompat.EDGE_RIGHT
    }
    val sign = if (direction == EtaNavSwipeDirection.LeftToRight) 1f else -1f
    // 屏宽为 1.0：和系统边缘手势同一把尺子（进度 = 手指位移 / 屏宽）→ translationX 1:1 跟手。
    val widthPx = size.width.coerceAtLeast(1).toFloat()
    var totalDx = 0f
    var tracking = false

    fun resetToRest() {
        coroutineScope.launch {
            backState.animateProgressTo(
                target = 0f,
                // 和系统边缘手势同一条回弹：snappy 带一点点过冲，松手回位不是死板贴回去。
                spec = if (motionEnabled) EtaMotion.snappy() else tween(0),
            )
            // 取消才清方向边：提交后不能清——被退出的那页在退场转场里还要读 edge 决定 translationX 方向。
            backState.updateEdge(BackEventCompat.EDGE_NONE)
        }
    }

    detectHorizontalDragGestures(
        onDragStart = { _ ->
            tracking = true
            totalDx = 0f
            coroutineScope.launch { backState.beginDrag(edge) }
        },
        onHorizontalDrag = { change, dragAmount ->
            if (!tracking) return@detectHorizontalDragGestures
            totalDx += dragAmount
            // 方向必须与 swipeDismiss 一致：LeftToRight 从左缘向右滑（EDGE_LEFT）、RightToLeft 反之。
            // 方向反了不是本手势：不 consume、不拖状态，让子级或别的模块处理这一串事件。
            if (totalDx * sign <= 0f) return@detectHorizontalDragGestures
            coroutineScope.launch {
                backState.dragTo((totalDx * sign / widthPx).coerceIn(0f, 1f))
            }
            change.consume()
        },
        onDragEnd = {
            if (tracking) {
                tracking = false
                if (backState.value() >= FullScreenDismissThreshold) {
                    // 提交：和系统预测返回同一条收尾——先补到 1 再走同一 onDismiss（poppedRoute + onBack），
                    // 这样 AnimatedContent 的退场过渡、LaunchedEffect 的 reset 都走现成流程。
                    coroutineScope.launch {
                        backState.animateProgressTo(1f, tween(closeMs, easing = EtaMotion.easeOut))
                        onDismiss()
                    }
                } else {
                    resetToRest()
                }
            }
        },
        onDragCancel = {
            if (tracking) {
                tracking = false
                resetToRest()
            }
        },
    )
}

/**
 * Eta 导航宿主：按栈顶路由渲染对应条目。
 *
 * 系统返回（全面屏边缘手势 / 返回键）由 PredictiveBackHandler 消费：栈里还有页面就 pop，
 * 只有栈底（Home）才交还给 Activity 退出。另有全屏侧滑（swipeDismiss）——它走同一份
 * backState / 同一套跟手变换，不是旧版那套和系统边缘手势打架的 draggable。
 */
@OptIn(ExperimentalTransitionApi::class)
@Composable
fun EtaNavDisplay(
    backStack: EtaNavBackStack<out EtaNavKey>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    entries: EtaNavEntryScope.() -> Unit,
) {
    // 每次重组重建注册表：lambda 会捕获当前组合的 presets / activeSwipeDismiss 等值，
    // remember 住会把首帧的旧值冻结在里面。手势期间进度只在 graphicsLayer 里读，不会触发重组，
    // 所以重建只发生在真正的状态变化时。
    val scope = EtaNavEntryScope().apply(entries)
    // 页面离开组合（push 子页）后 rememberSaveable 状态会被丢弃；用 SaveableStateHolder
    // 保存每个 route 的 saveable 状态，返回时滚动位置/筛选等不再重置。
    val saveableStateHolder = rememberSaveableStateHolder()
    val current = backStack.lastOrNull() ?: return
    val previous = backStack.getOrNull(backStack.size - 2)

    // 用 SeekableTransitionState 手动驱动页面过渡：手势期 seekTo(previous, 手指进度)，
    // 普通 push/pop 用 animateTo(current)。两页都在 AnimatedContent 里（各带 SaveableStateProvider），
    // 手势中看到的是同一份上一页组合 —— 不再额外组合预览，提交时也不用重新组合，不会闪/乱跳。
    val transitionState = remember { SeekableTransitionState(current) }
    val transition = rememberTransition(transitionState)
    val gestureTransition = remember { GestureTransitionFlag() }

    // 提交时记下被退出的那一页：只有它在退场时读手势位移，新栈顶不能带着旧位移进场。
    var poppedRoute by remember { mutableStateOf<EtaNavKey?>(null) }
    // 方向从栈大小推导，避免在组合期写状态。
    val lastSize = remember { mutableIntStateOf(backStack.size) }
    val direction = when {
        poppedRoute != null -> EtaNavDirection.Pop
        backStack.size > lastSize.intValue -> EtaNavDirection.Push
        backStack.size < lastSize.intValue -> EtaNavDirection.Pop
        else -> EtaNavDirection.Push
    }
    // 时长在组合期算好：etaMotionMs 是 @Composable，transitionSpec / LaunchedEffect 里不能调用。
    val pageMs = etaMotionMs(EtaMotion.pageMs)
    val closeMs = etaMotionMs(EtaMotion.closeMs)

    // 用读取函数：手势期间只重绘 graphicsLayer，不重组整棵页面树。
    // 返回始终可用：swipeDismiss 只描述全屏侧滑的手势（系统边缘返回不认它），不能拿它关掉
    // 系统返回，否则在详情页按返回键会直接退桌面。
    val backState = rememberEtaPredictiveDismissState(
        enabled = backStack.size > 1,
        onDismiss = {
            poppedRoute = current
            onBack()
        },
        followTouchDistance = true,
    )

    // 当前栈顶 entry 的 swipeDismiss：设置里「全屏侧滑返回」→ activeSwipeDismiss（按 LTR/RTL 选方向）
    // → 每个 entry 的 swipeDismiss 字段。null = 这页不做全屏侧滑。上一页不存在（栈底）时也不做。
    @Suppress("UNCHECKED_CAST")
    val currentSwipeDismiss = (scope.entries.entries.firstOrNull { it.key.isInstance(current) }?.value
        as? EtaNavEntry<EtaNavKey>)?.swipeDismiss
    val motionEnabled = rememberEtaMotionEnabled()

    LaunchedEffect(backStack.size) {
        // lastSize 立刻跟上栈大小，否则快速连点返回时 direction 会一直读到旧基准。
        lastSize.intValue = backStack.size
    }
    // 永久离开栈的 route 清掉它的已保存状态，避免 SaveableStateHolder 无限累积。
    val lastKeys = remember { mutableStateOf<Set<String>>(emptySet()) }
    val currentKeys = backStack.map { it.toString() }.toSet()
    LaunchedEffect(currentKeys) {
        (lastKeys.value - currentKeys).forEach(saveableStateHolder::removeState)
        lastKeys.value = currentKeys
    }

    // 手势进度 → 过渡 fraction；普通导航/手势收尾 → animateTo(current)。
    // 用 snapshotFlow 而不是组合期读 backState：每帧只更新过渡，不重组整棵页面树。
    LaunchedEffect(transitionState, current) {
        // collectLatest：每帧新进度都会取消上一次尚未完成的 seekTo，跟手不会排队变迟钝。
        // 进度 clamp 到 0..1：取消回弹的弹簧会短暂冲过 0（负值），不能让过渡倒着 seek。
        snapshotFlow { backState.value().coerceIn(0f, 1f) to poppedRoute }.collectLatest { (progress, popped) ->
            when {
                // 手势提交：poppedRoute 非空，当前栈顶已换成上一页。把过渡收完再归零——
                // 固定延时归零会和转场结束抢先后，旧页会闪回满尺寸（用户说的「乱跳」）。
                popped != null -> {
                    // 提交后 onBack() 已经同步弹栈，新栈顶就是被滑出的上一页。这里必须读 backStack 的
                    // 当前栈顶，不能用本组合闭包里捕获的 current——那是被退出前的旧栈顶：弹栈后到
                    // 重组前，旧 effect 还会跑一拍，用旧 current 调 animateTo 会把过渡倒回旧页，
                    // 表现就是「返回结束后右边又弹回一大块旧界面」。
                    val top = backStack.lastOrNull() ?: return@collectLatest
                    gestureTransition.active = true
                    // 过渡若已停在 top（手势已滑到 1.0），不再 animateTo，避免重开一次过渡。
                    if (transitionState.currentState != top || transitionState.targetState != top) {
                        val remaining = (1f - transitionState.fraction).coerceIn(0f, 1f)
                        val settleMs = (remaining * GestureSettleMs).toInt()
                            .coerceIn(GestureSettleMinMs, GestureSettleMs)
                        // 对 fraction 用 easeOut：起手还有速度、末端自然减速落位，不硬停。
                        transitionState.animateTo(top, tween(settleMs, easing = EtaMotion.easeOut))
                    }
                    backState.reset()
                    gestureTransition.active = false
                    poppedRoute = null
                }
                progress > 0f && previous != null -> {
                    gestureTransition.active = true
                    transitionState.seekTo(
                        fraction = progress.coerceIn(0f, 1f),
                        targetState = previous,
                    )
                }
                transitionState.targetState != current -> {
                    if (transitionState.currentState == current) {
                        // 手势取消：进度已由 backState 弹簧回到 0，直接把过渡状态归位（不再播一次过渡）。
                        transitionState.snapTo(current)
                        gestureTransition.active = false
                    } else {
                        // 普通 push / pop（返回键、顶栏返回）。
                        gestureTransition.active = false
                        transitionState.animateTo(current)
                    }
                }
            }
        }
    }

    val swipeDismissScope = rememberCoroutineScope()
    // 全屏侧滑与系统边缘预测返回共用 backState 同一套 progress：拖动 /= 另一套动画。
    // 挂在根 Box 上（子级先过 Main pass），子级横向滚动消费后这里就落空 → 不抢子级手势。
    val swipeDismissModifier = if (currentSwipeDismiss != null && backStack.size > 1) {
        Modifier.fullScreenSwipeDismissGesture(
            // routeKey 进 pointerInput 的 key：换页后不重建手势块的话，它捕获的 onDismiss
            // 还是上一页的 current（poppedRoute 会记错页）。
            routeKey = current,
            backState = backState,
            direction = currentSwipeDismiss,
            closeMs = closeMs,
            motionEnabled = motionEnabled,
            onDismiss = {
                poppedRoute = current
                onBack()
            },
            coroutineScope = swipeDismissScope,
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier.fillMaxSize().background(Eta.colors.background).then(swipeDismissModifier),
    ) {
        transition.AnimatedContent(
            transitionSpec = {
                // 手势跟手与手势提交后的收尾用同一套线性位移过渡（flag 是普通 var，见 GestureTransitionFlag）。
                when {
                    gestureTransition.active -> ContentTransform(
                        // 上一页从左侧 1/3 屏宽处视差滑入；当前页 1:1 跟手向右滑出（fraction = 手指位移/屏宽）。
                        targetContentEnter = slideInHorizontally(
                            animationSpec = tween(GestureTransitionMs, easing = LinearEasing),
                        ) { (-it / GestureParallaxDivisor).toInt() },
                        initialContentExit = slideOutHorizontally(
                            animationSpec = tween(GestureTransitionMs, easing = LinearEasing),
                        ) { it },
                        // 上一页在底下（zIndex 更低）：当前页从它上面 1:1 滑开，而不是反过来盖住当前页。
                        targetContentZIndex = -1f,
                    )
                    direction == EtaNavDirection.Push -> {
                        (fadeIn(tween(pageMs, easing = EtaMotion.easeOut)) +
                            slideInHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { it / 6 }) togetherWith
                            fadeOut(tween(closeMs, easing = EtaMotion.easeIn))
                    }
                    else -> {
                        // 普通返回（无手势，点返回键）：新页从左侧 1/12 处淡入滑入、旧页淡出右滑。
                        // 两边都用 pageMs 的 easeOut：closeMs(150ms) 的滑出太快，看着像被「嗖」地抽走；
                        // 退场用 easeOut 而不是 easeIn，旧页是滑出去减速停住，不是加速消失。
                        (fadeIn(tween(pageMs, easing = EtaMotion.easeOut)) +
                            slideInHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { -it / 12 }) togetherWith
                            (fadeOut(tween(pageMs, easing = EtaMotion.easeOut)) +
                                slideOutHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { it / 6 })
                    }
                }
            },
            // route 是 data class，参数不同即不同 key；显式写出来防止将来有非 data class 路由被错误复用。
            contentKey = { it },
        ) { route ->
            // AnimatedContent 在转场期间会同时组合新旧两个 route；必须按 route 查条目，
            // 不能复用外层 current 的 entry，否则旧 route 会被投到新页面的 lambda 上触发 ClassCastException。
            @Suppress("UNCHECKED_CAST")
            val entry = scope.entries.entries.firstOrNull { it.key.isInstance(route) }?.value
                as? EtaNavEntry<EtaNavKey>
            if (entry == null) {
                Log.e("EtaNavDisplay", "no entry registered for route ${route::class.qualifiedName}")
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaText(
                        text = "页面未注册：${route::class.simpleName}",
                        style = Eta.typography.body1,
                        color = Eta.colors.mutedForeground,
                    )
                }
                return@AnimatedContent
            }
            // 每页都套 SaveableStateProvider：手势中 AnimatedContent 同时组合上一页时，
            // 它拿到的就是保存的滚动/筛选状态，提交后不用重新组合、也不会跳。
            Box(modifier = Modifier.fillMaxSize()) {
                saveableStateHolder.SaveableStateProvider(route.toString()) {
                    entry.content(route)
                }
            }
        }
    }
}
