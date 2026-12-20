package io.github.mangi.eta.ui.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.EtaNavKey
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/** 侧滑返回方向；RTL 布局下从另一侧滑入。 */
enum class EtaNavSwipeDirection { LeftToRight, RightToLeft }

/** 路由条目 DSL，等价于旧 NavDisplay 的 entry<T>(swipeDismiss) { route -> ... }。 */
class EtaNavEntryScope {
    internal val entries = mutableMapOf<KClass<*>, EtaNavEntry<*>>()

    inline fun <reified T : EtaNavKey> entry(
        swipeDismiss: EtaNavSwipeDirection? = null,
        noinline content: @Composable (T) -> Unit,
    ) {
        entries[T::class] = EtaNavEntry(swipeDismiss, content)
    }
}

internal class EtaNavEntry<T : EtaNavKey>(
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
    @Suppress("UNCHECKED_CAST")
    val entry = scope.entries[current::class] as? EtaNavEntry<EtaNavKey> ?: return

    AnimatedContent(
        targetState = current,
        transitionSpec = {
            fadeIn(tween(EtaMotion.fast)) togetherWith fadeOut(tween(EtaMotion.fast))
        },
        label = "eta_nav_display",
    ) { route ->
        val density = LocalDensity.current
        var offsetX by remember(route) { mutableFloatStateOf(0f) }
        val dismissThreshold = with(density) { NavDismissThreshold.toPx() }
        val dragEnabled = entry.swipeDismiss != null

        Box(
            modifier = modifier
                .fillMaxSize()
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        if (dragEnabled) {
                            offsetX = (offsetX + delta).coerceAtLeast(0f)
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
