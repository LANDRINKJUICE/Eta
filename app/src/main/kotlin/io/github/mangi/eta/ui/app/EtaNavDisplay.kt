package io.github.mangi.eta.ui.app

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.mangi.eta.ui.design.EtaSpacing
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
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
    val scope = EtaNavEntryScope().apply(entries)
    val current = backStack.lastOrNull() ?: return

    // 全面屏边缘返回也是系统返回：用 PredictiveBackHandler 消费并拿 progress 做缩放预览。
    // 栈里还有页面时必须消费掉，否则 Activity 直接退桌面；返回完成后才真正 pop。
    val backProgress = rememberEtaPredictiveDismiss(enabled = backStack.size > 1, onDismiss = onBack)
    val backShiftPx = with(LocalDensity.current) { EtaSpacing.xl.toPx() }

    val previous = if (backProgress > 0f) backStack.getOrNull(backStack.size - 2) else null
    Box(modifier = modifier.fillMaxSize()) {
        if (previous != null) {
            @Suppress("UNCHECKED_CAST")
            val previousEntry = scope.entries.entries.firstOrNull { it.key.isInstance(previous) }?.value
                as? EtaNavEntry<EtaNavKey>
            if (previousEntry != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 0.97f + 0.03f * backProgress
                            scaleY = 0.97f + 0.03f * backProgress
                            alpha = 0.76f + 0.24f * backProgress
                            shape = RoundedCornerShape(EtaSpacing.l * backProgress)
                            clip = backProgress > 0f
                        },
                ) { previousEntry.content(previous) }
            }
        }
        AnimatedContent(
            targetState = current,
        transitionSpec = {
            // 大表面不弹：淡入 280ms easeOut / 退出 160ms easeIn；不做位移，避免转场闪白。
            fadeIn(tween(EtaMotion.pageMs, easing = EtaMotion.easeOut)) togetherWith
                fadeOut(tween(EtaMotion.closeMs, easing = EtaMotion.easeIn))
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val scale = 1f - 0.055f * backProgress
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - 0.10f * backProgress
                        translationX = backShiftPx * backProgress
                        shape = RoundedCornerShape(EtaSpacing.xl * backProgress)
                        clip = backProgress > 0f
                    },
            ) {
                entry.content(route)
            }
        }
    }
}
