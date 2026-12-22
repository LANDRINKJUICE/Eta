package io.github.mangi.eta.ui.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.design.components.EtaNavBackStack
import io.github.mangi.eta.ui.design.components.EtaNavKey
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection

/**
 * 侧滑返回方向 = miuix-nav 的 NavSwipeDirection（物理方向，不随 RTL 镜像）。
 * KernelSU manager 也是这么传的：LTR → LeftToRight，RTL → RightToLeft。
 */
typealias EtaNavSwipeDirection = NavSwipeDirection

/**
 * Eta 导航宿主：直接用 KernelSU manager 同款的 miuix-nav [NavDisplay]。
 *
 * 过渡（MiuixDefault：整页从右滑入、下层 1/4 视差 + 10% 渐隐）、预测返回、全屏侧滑、
 * 页面圆角裁剪（系统圆角）都是库自带的实现 —— 不再自己手写动画。
 * KSU 的用法：NavDisplay(backStack, effects = NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius()), onBack) { entry<T>(swipeDismiss = ...) { ... } }
 */
@Composable
fun EtaNavDisplay(
    backStack: EtaNavBackStack<out EtaNavKey>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    entries: NavEntryBuilder.() -> Unit,
) {
    @Suppress("UNCHECKED_CAST")
    val navBackStack = backStack as NavBackStack
    NavDisplay(
        backStack = navBackStack,
        modifier = modifier.fillMaxSize(),
        onBack = onBack,
        effects = NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius()),
        content = entries,
    )
}
