package io.github.mangi.eta.ui.app

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.EtaNavKey
import io.github.mangi.eta.ui.design.components.EtaText
import kotlin.reflect.KClass

/** 侧滑返回方向；保留在 entry DSL 上供旧调用兼容，实际返回手势交给系统 PredictiveBackHandler。 */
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

/** 手势期间当前页的位移、缩放、淡出与圆角：progress 0..1 线性映射，松手由调用方提交。 */
private const val BackShiftFraction = 0.16f
private const val BackScaleFraction = 0.06f
private const val BackAlphaFraction = 0.15f

/** 手势期间垫在底下的上一页占位层：随进度从 0.94 放大回 1（只做变换，不组合上一页）。 */
private const val PreviousRestScale = 0.94f
private const val PreviousRestAlpha = 0.55f

/**
 * 返回手势时垫在当前页底下的“上一页”。不再组合上一页的 content：上一页往往是整条聊天流，
 * 手势第一帧全量组合必然掉帧（用户实测卡死）；这里只画一层随进度缩放淡入的底板。
 * [active] 由本函数读取，手势开始/结束只重组这一层，不牵动 [EtaNavDisplay] 的整棵页面树。
 */
@Composable
private fun BackGesturePlate(
    active: State<Boolean>,
    backState: EtaDismissProgressState,
    visible: Boolean,
) {
    if (!visible || !active.value) return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = backState.value().coerceIn(0f, 1f)
                val scale = PreviousRestScale + (1f - PreviousRestScale) * p
                scaleX = scale
                scaleY = scale
                alpha = PreviousRestAlpha + (1f - PreviousRestAlpha) * p
                // clip 只在手势期间打开一次；p 回到 0 时层已被移出组合，不用再写回去。
                clip = true
                shape = EtaNavBackShape
            }
            .background(Eta.colors.muted),
    )
}

/**
 * Eta 导航宿主：按栈顶路由渲染对应条目。
 *
 * 系统返回（全面屏边缘手势 / 返回键）由 PredictiveBackHandler 消费：栈里还有页面就 pop，
 * 只有栈底（Home）才交还给 Activity 退出。旧的自定义水平 draggable 已删（它和系统
 * 边缘手势打架，拖一半会露出空白页）。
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
    // 返回始终可用：swipeDismiss 只描述旧的自定义全屏滑动（已删），不能拿它关掉系统返回，
    // 否则在详情页按返回键会直接退桌面。
    val backState = rememberEtaPredictiveDismissState(
        enabled = backStack.size > 1,
        onDismiss = {
            poppedRoute = current
            onBack()
        },
    )

    // 不能把栈大小当 resetKey：pop 会让它立刻变，进度在提交帧被归零 → 旧页闪回原位。
    // 改为等退出转场播完（pageMs）再归零，期间只有被退出的那页读这个进度。
    LaunchedEffect(current, backStack.size) {
        val dismissed = poppedRoute ?: return@LaunchedEffect
        // 让 AnimatedContent 的退出转场先跑完（pageMs），再归零；中途再 push 会换 key 重跑。
        kotlinx.coroutines.delay(pageMs.toLong())
        if (poppedRoute == dismissed && backState.value() >= 1f) {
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

    Box(modifier = modifier.fillMaxSize().background(Eta.colors.background)) {
        BackGesturePlate(
            active = gestureActive,
            backState = backState,
            visible = previous != null,
        )
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                // pageMs/closeMs 已按系统动画缩放换算过：缩放为 0 时直接切页。
                if (direction == EtaNavDirection.Pop && poppedRoute != null) {
                    // 手势已经把上一页跟到终态（提交前补到了 1）：新栈顶直接落位，
                    // 不再 fadeIn+slideIn 一次——那会让刚跟手看到的上一页“闪一下再淡入”。
                    EnterTransition.None togetherWith
                        (fadeOut(tween(closeMs, easing = EtaMotion.easeIn)) +
                            slideOutHorizontally(tween(closeMs, easing = EtaMotion.easeIn)) { it / 6 })
                } else if (direction == EtaNavDirection.Push) {
                    (fadeIn(tween(pageMs, easing = EtaMotion.easeOut)) +
                        slideInHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { it / 6 }) togetherWith
                        fadeOut(tween(closeMs, easing = EtaMotion.easeIn))
                } else {
                    (fadeIn(tween(pageMs, easing = EtaMotion.easeOut)) +
                        slideInHorizontally(tween(pageMs, easing = EtaMotion.easeOut)) { -it / 12 }) togetherWith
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // 返回手势期间当前页跟随手指右移、缩小、降透明；退场后只有被退出的那页继续读它。
                        // poppedRoute == null 就是手势进行中（未提交）：当前页必须读，否则完全不跟手。
                        val p = if (poppedRoute == null || route == poppedRoute) {
                            backState.value().coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        translationX = size.width * BackShiftFraction * p
                        val scale = 1f - BackScaleFraction * p
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - BackAlphaFraction * p
                        clip = p > 0f
                        shape = EtaNavBackShape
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
