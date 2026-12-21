package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.chrisbanes.haze.HazeState
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.components.EtaBackdrop
import io.github.mangi.eta.ui.design.components.EtaTopBarDefaults
import io.github.mangi.eta.ui.design.components.etaHazeBlur
import io.github.mangi.eta.ui.layout.TopBarBackdropLayout

@Composable
internal fun progressiveTopBarBackdrop(backdrop: EtaBackdrop?): EtaBackdrop? =
    backdrop.takeIf { LocalAppearanceSettings.current.progressiveBlurEnabled }

@Composable
internal fun TopBarBackdrop(
    progressiveBackdrop: EtaBackdrop?,
    backgroundColor: Color,
    fallbackBrush: Brush,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
    captureModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // 渐变与 fallback 共用同一份 token，避免开/关 progressiveBlur 时顶栏深浅跳一下。
    // 两个 Brush 都按底色缓存：顶栏随运行时状态频繁重组，每帧新建渐变是白给的分配。
    val scrimBrush = remember(backgroundColor) { EtaTopBarDefaults.bandBrush(backgroundColor) }
    // Haze 的 tint 已经压了一层；这里只补顶部一小段对比，不能盖住后面的消息。
    val hazeScrimBrush = remember(backgroundColor) {
        Brush.verticalGradient(
            0f to backgroundColor.copy(alpha = 0.24f),
            0.55f to Color.Transparent,
        )
    }
    val background = when {
        progressiveBackdrop != null && hazeState != null -> {
            Modifier
                .etaHazeBlur(hazeState, blurRadius = EtaDimens.glassBlur)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = hazeScrimBrush)
                }
        }
        progressiveBackdrop != null -> {
            captureModifier
                .background(progressiveBackdrop.color)
                .drawWithContent {
                    drawContent()
                    drawRect(brush = scrimBrush)
                }
        }
        else -> Modifier.background(fallbackBrush)
    }
    TopBarBackdropLayout(
        modifier = modifier,
        backgroundHeight = { height -> height + EtaTopBarDefaults.BandOverhang.roundToPx() },
        backgroundModifier = background,
        content = content,
    )
}
