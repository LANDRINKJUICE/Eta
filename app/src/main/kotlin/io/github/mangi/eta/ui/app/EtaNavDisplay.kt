package io.github.mangi.eta.ui.app

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.EtaNavKey
import io.github.mangi.eta.ui.design.components.EtaText
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/** 侧滑返回方向；RTL 布局下从另一侧滑入。 */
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

/**
 * Eta 导航宿主：按栈顶路由渲染对应条目，支持侧滑返回与淡入淡出转场。
 * 用 EtaNavBackStack 作为唯一状态源；回退由调用方通过 onBack 改栈。
 */
@Composable
fun EtaNavDisplay(
    backStack: EtaNavBackStack<out EtaNavKey>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    entries: EtaNavEntryScope.() -> Unit,
) {
    val scope = EtaNavEntryScope().apply(entries)
    val current = backStack.lastOrNull() ?: return

    AnimatedContent(
        targetState = current,
        transitionSpec = {
            // 大表面不弹：280ms easeOut 淡入 + 10px 上滑；退出 160ms easeIn 更快。
            (fadeIn(tween(EtaMotion.pageMs, easing = EtaMotion.easeOut)) +
                slideInVertically(tween(EtaMotion.pageMs, easing = EtaMotion.easeOut)) { it / 30 }) togetherWith
                (fadeOut(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn)) +
                    slideOutVertically(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn)) { it / 30 })
        },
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
        val density = LocalDensity.current
        var offsetX by remember(route) { mutableFloatStateOf(0f) }
        val dismissThreshold = with(density) { NavDismissThreshold.toPx() }
        val swipeDirection = entry.swipeDismiss
        val dragEnabled = swipeDirection != null
        // LTR 右手势是 delta>0；RTL 的返回手势从右边缘往左（delta<0），要翻符号才到得了阈值。
        val dragSign = if (swipeDirection == EtaNavSwipeDirection.RightToLeft) -1f else 1f

        Box(
            modifier = modifier
                .fillMaxSize()
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        if (dragEnabled) {
                            offsetX = (offsetX + delta * dragSign).coerceAtLeast(0f)
                        }
                    },
                    onDragStopped = {
                        if (dragEnabled && offsetX > dismissThreshold) onBack()
                        offsetX = 0f
                    },
                    enabled = dragEnabled,
                ),
        ) {
            entry.content(route)
        }
    }
}

private val NavDismissThreshold = io.github.mangi.eta.ui.design.EtaSpacing.xxxl * 4
