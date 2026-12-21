package io.github.mangi.eta.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.components.EtaBackdrop
import io.github.mangi.eta.ui.design.components.EtaTopBarDefaults
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.layout.rememberIsWideScreen

/**
 * 自适应顶栏：宽屏与手机共用一套 Eta 排版；是否折叠由调用方按滚动状态决定。
 * 不再依赖玻璃模糊或第三方 ScrollBehavior，背景色来自 Eta token 或显式 backdrop。
 */
@Composable
fun AdaptiveTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    backdrop: EtaBackdrop? = null,
    expandable: Boolean = !rememberIsWideScreen(),
    subtitle: String = "",
    isContentScrolled: Boolean? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val colors = Eta.colors
    val expanded = expandable && isContentScrolled != true
    // 滚动阈值处颜色不硬跳：150ms 过渡，与全站按压/浮层同一节奏。
    val containerColor by animateColorAsState(
        targetValue = backdrop?.color ?: if (isContentScrolled == true) colors.card else colors.background,
        animationSpec = tween(
            durationMillis = etaMotionMs(EtaMotion.colorMs),
            easing = EtaMotion.easeOut,
        ),
        label = "adaptive_top_bar_color",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            // 底色必须在 inset 之前：窗口背景（Theme.Material 的深灰 #303030）会从状态栏那条缝里露出来，
            // 和页面主体 #0A0A0A 形成一道色差。先用 containerColor 铺满整条，再让 inset 往里缩内容。
            .background(containerColor)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (expanded) EtaDimens.itemMinHeightTwoLine else EtaDimens.topBarHeight)
                // 与 HomeTopBar 共用同一水平内边距 token，从首页进二级页图标呼吸位不变。
                .padding(horizontal = EtaTopBarDefaults.HorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navigationIcon()
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = title,
                    style = if (expanded) Eta.typography.title3 else Eta.typography.body1Strong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    EtaText(
                        text = subtitle,
                        style = Eta.typography.caption1,
                        color = colors.mutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(content = actions)
        }
        bottomContent()
    }
}
