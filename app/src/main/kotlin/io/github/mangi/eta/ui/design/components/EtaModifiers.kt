package io.github.mangi.eta.ui.design.components

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens

/** 读取系统动画缩放；关闭动画时直接落到终态，但仍保留颜色/边框反馈。 */
@Composable
internal fun rememberEtaMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f
    }
}

@Composable
fun Modifier.etaFocusRing(
    focused: Boolean,
    shape: Shape = RectangleShape,
): Modifier = if (focused) {
    border(EtaDimens.focusRing, Eta.colors.ring, shape)
} else {
    this
}

/**
 * Fluent Acrylic 的静态层：半透明底 + 中性渐变洗光 + 1px 渐变高光描边。
 * 只给卡片/浮层用，不给整页铺；真正的模糊层由 [EtaGlassSurface] 提供。
 */
@Composable
fun Modifier.etaGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
): Modifier = modifier
    .clip(shape)
    .background(Eta.colors.glass)
    .background(
        Brush.verticalGradient(
            listOf(
                Eta.colors.glassHighlight,
                Color.Transparent,
                Eta.colors.glass.copy(alpha = EtaAlpha.glassWash),
            ),
        ),
    )
    .border(
        EtaDimens.border,
        Brush.verticalGradient(
            listOf(Eta.colors.glassHighlight, Eta.colors.glassBorder),
        ),
        shape,
    )

/**
 * 玻璃表面容器：模糊的中性洗光层在下，静态玻璃面在上，内容不参与模糊。
 * minSdk 34，Compose 的 [Modifier.blur] 在该版本可用；模糊只作用于这层渐变，不读屏外内容。
 */
@Composable
fun EtaGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier = modifier.clip(shape)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .blur(EtaDimens.glassBlur)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Eta.colors.glassHighlight,
                            Color.Transparent,
                            Eta.colors.glass.copy(alpha = EtaAlpha.glassWash),
                        ),
                    ),
                ),
        )
        Box(modifier = Modifier.matchParentSize().etaGlassSurface(shape))
        content()
    }
}

/** 玻璃表面的列布局版本，保持调用方的 ColumnScope 内容契约不变。 */
@Composable
fun EtaGlassColumn(
    shape: Shape,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    EtaGlassSurface(shape, modifier) {
        Column(
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}
