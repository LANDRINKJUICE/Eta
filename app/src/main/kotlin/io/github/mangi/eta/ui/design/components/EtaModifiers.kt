package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens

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
 * Fluent Acrylic / 玻璃表面：半透明底 + 1px 高光描边。
 * 只用于卡片、浮层这类需要质感的表面，不给整个页面铺。
 */
@Composable
fun Modifier.etaGlassSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
): Modifier = modifier
    .clip(shape)
    .background(Eta.colors.glass)
    .border(
        EtaDimens.border,
        Brush.verticalGradient(
            listOf(Eta.colors.glassHighlight, Eta.colors.glassBorder),
        ),
        shape,
    )
