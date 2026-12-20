package io.github.mangi.eta.ui.design.components

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import io.github.mangi.eta.ui.design.EtaSpacing

/** 顶栏的尺寸与底色由 Eta token 推导，替代旧玻璃顶栏的常量来源。 */
object EtaTopBarDefaults {
    val HorizontalPadding = EtaSpacing.l
    val ButtonSize = EtaSpacing.xxxl + EtaSpacing.xs
    val BandOverhang = EtaSpacing.l

    fun bandBrush(color: Color): Brush = Brush.verticalGradient(
        0f to color.copy(alpha = 0.98f),
        0.62f to color.copy(alpha = 0.86f),
        1f to color.copy(alpha = 0f),
    )
}
