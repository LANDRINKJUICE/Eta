package io.github.mangi.eta.ui.app

import android.util.Log
import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.EtaNavKey
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import kotlinx.coroutines.CoroutineScope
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
 * 返回手势里当前页的跟手变换：progress 现在是「手指位移 / 屏宽」，所以 translationX 直接取
 * `屏宽 * p` —— 手指到哪页就跟到哪（1:1 像素）；缩放/透明只是给滑出的卡片一点层次。
 * 只做 transform：都是同一个 progress 的线性函数，跟手阶段不叠 easing（easing 只属于松手后）。
 */
private const val BackScaleFraction = 0.06f
private const val BackAlphaFraction = 0.08f

// 手势进度过半后当前页最多模糊 10dp：晚一点起糊，避免刚碰边缘整页发虚。
private const val BackBlurStart = 0.5f
private val BackBlurMaxRadius = 10.dp

/**
 * 手势里模糊半径每帧都在变：每帧 new 一个 BlurEffect 就每帧 new 一个
 * android.graphics.RenderEffect（`asAndroidRenderEffect()` 是实例级缓存）。
 * 半径按 16 档量化后复用同一个 BlurEffect，0.625dp 一档对模糊观感无差。
 */
private class BackBlurEffectCache {
    private var bucket = 0
    private var effect: RenderEffect? = null

    fun renderEffect(fraction: Float, maxRadiusPx: Float): RenderEffect? {
        val next = (fraction * BlurBuckets).roundToInt().coerceIn(0, BlurBuckets)
        if (next == bucket) return effect
        bucket = next
        val radius = maxRadiusPx * next / BlurBuckets
        effect = if (next == 0) null else BlurEffect(radius, radius, TileMode.Clamp)
        return effect
    }

    private companion object {
        const val BlurBuckets = 16
    }
}

/** 边缘手势的位移方向：左缘向右、右缘向左，跟手往哪滑页面就往哪缩。 */
private fun backShiftDirection(edge: Int): Float = when (edge) {
    BackEventCompat.EDGE_LEFT -> 1f
    BackEventCompat.EDGE_RIGHT -> -1f
    else -> 1f
}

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
 * 返回手势时垫在当前页底下的上一页真实内容：当前页按手指位移 1:1 滑开，露出的必须是上一页
 * 而不是一块占位色，否则「返回」像滑进空白。上一页是静态绘制（不随 p 做 transform）：
 * 它内部的 Haze 源不移动就不会每帧重采样；只在手势期间组合，松手/取消后随 active=false 卸掉。
 * [active] 在这里读，翻转只重组这一层，不牵动 [EtaNavDisplay] 的整棵页面树。
 */
@Composable
private fun BackGesturePreview(
    active: State<Boolean>,
    previous: EtaNavKey?,
    previousEntry: EtaNavEntry<EtaNavKey>?,
) {
    if (previous == null || !active.value) return
    if (previousEntry != null) {
        previousEntry.content(previous)
    } else {
        Box(modifier = Modifier.fillMaxSize().background(Eta.colors.muted))
    }
}

/**
 * Eta 导航宿主：按栈顶路由渲染对应条目。
 *
 * 系统返回（全面屏边缘手势 / 返回键）由 PredictiveBackHandler 消费：栈里还有页面就 pop，
 * 只有栈底（Home）才交还给 Activity 退出。另有全屏侧滑（swipeDismiss）——它走同一份
 * backState / 同一套跟手变换，不是旧版那套和系统边缘手势打架的 draggable。
 */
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
    @Suppress("UNCHECKED_CAST")
    val previousEntry = previous?.let { prev ->
        scope.entries.entries.firstOrNull { it.key.isInstance(prev) }?.value as? EtaNavEntry<EtaNavKey>
    }
    val motionEnabled = rememberEtaMotionEnabled()

    // 退出转场播完后再归零：多等一个帧间隔，等 AnimatedContent 真正把旧页从组合里摘掉——
    // 卡在 closeMs 那一帧归零会和转场结束抢先后，旧页会闪回满尺寸。原来等 pageMs(260) 又太长：
    // 转场 150ms 就结束，多出的 110ms 里 poppedRoute 仍非空，direction 一直是 Pop（再 push 会被判成
    // 退场过渡），期间起新手势还会从旧 p 值起步。两处的 exit 时长都是 closeMs，改要同步。
    LaunchedEffect(current, backStack.size) {
        val dismissed = poppedRoute ?: return@LaunchedEffect
        kotlinx.coroutines.delay(closeMs.toLong() + 16L)
        if (poppedRoute == dismissed) {
            backState.reset()
            poppedRoute = null
        }
    }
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

    // 手势是否进行中交给 BackGesturePlate 自己读：翻转时只重组那一层，
    // 不能读在这个函数体内——否则整个 EtaNavDisplay 重组，会重建下面的 scope，
    // AnimatedContent 的页面内容 lambda 跟着换实例，手势首帧就要把页面树重跑一遍（卡一帧）。
    val gestureActive = remember { derivedStateOf { backState.value() > 0f && poppedRoute == null } }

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
        BackGesturePreview(
            active = gestureActive,
            previous = previous,
            previousEntry = previousEntry,
        )
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                // pageMs/closeMs 已按系统动画缩放换算过：缩放为 0 时直接切页。
                if (direction == EtaNavDirection.Pop && poppedRoute != null) {
                    // 手势已经把当前页 1:1 滑出屏外，底下就是上一页（BackGesturePreview 真内容）。
                    // 这一帧只需要把旧页摘掉、新页直接落位——再 fadeIn 会让已经看到的上一页闪一下。
                    ContentTransform(
                        targetContentEnter = EnterTransition.None,
                        initialContentExit = ExitTransition.None,
                        targetContentZIndex = -1f,
                    )
                } else if (direction == EtaNavDirection.Push) {
                    (fadeIn(tween(pageMs, easing = EtaMotion.easeOut)) +
                        slideInHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { it / 6 }) togetherWith
                        fadeOut(tween(closeMs, easing = EtaMotion.easeIn))
                } else {
                    // 普通返回（无手势，点返回键）：新页从左侧 1/12 处淡入滑入、旧页淡出右滑，
                    // 两边同为 closeMs，不再像旧版那样新页滑 260ms 而旧页 150ms 就没了（悬空像卡顿）；
                    // 有滑入才有方向感，纯 fade 会显得「动画没了」。
                    (fadeIn(tween(closeMs, easing = EtaMotion.easeOut)) +
                        slideInHorizontally(tween(closeMs, easing = EtaMotion.easeOut)) { -it / 12 }) togetherWith
                        (fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                            slideOutHorizontally(tween(closeMs, easing = EtaMotion.easeIn)) { it / 6 })
                }
            },
            // route 是 data class，参数不同即不同 key；显式写出来防止将来有非 data class 路由被错误复用。
            contentKey = { it },
            label = "eta_nav_display",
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
            // 模糊效果按 route 记忆：BlurEffect 实例缓存它的原生 RenderEffect，跨帧复用才不重建。
            val blurCache = remember(route) { BackBlurEffectCache() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // 返回手势期间当前页朝手指方向缩、圆角、降透明、渐糊；退场后只有被退出的那页继续读它。
                        // poppedRoute == null 就是手势进行中（未提交）：当前页必须读，否则完全不跟手。
                        val p = if (poppedRoute == null || route == poppedRoute) {
                            backState.value().coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val shiftDirection = backShiftDirection(backState.edge())
                        // progress = 手指位移 / 屏宽 → 乘以屏宽就是 1:1 像素跟手。
                        translationX = size.width * p * shiftDirection
                        val scale = 1f - BackScaleFraction * p
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - BackAlphaFraction * p
                        clip = p > 0f
                        shape = EtaNavBackShape
                        // 手势过半才起糊，半径随进度线性到 10dp；p=0 必须清空 renderEffect，
                        // 否则页面静止也常驻模糊层。
                        val blurFraction = ((p - BackBlurStart) / (1f - BackBlurStart)).coerceIn(0f, 1f)
                        renderEffect = blurCache.renderEffect(blurFraction, BackBlurMaxRadius.toPx())
                    },
            ) {
                saveableStateHolder.SaveableStateProvider(route.toString()) {
                    entry.content(route)
                }
            }
        }
    }
}

/** 返回手势中当前页的固定圆角（只动 transform，不在每帧新建 shape）。 */
private val EtaNavBackShape = RoundedCornerShape(EtaSpacing.l)
