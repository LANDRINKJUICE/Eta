package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes

/**
 * shadcn InputGroup 的 Eta 外壳：一片 14dp 圆角、1dp 描边、78% popover 玻璃底，
 * 里面放 inline-start / control / inline-end，或 block-start 快捷入口 + 输入行。
 * 背景透明度与输入胶囊一致：外层 Haze 负责真实模糊，这层只保留可读的容器边界。
 */
@Composable
fun EtaInputGroup(
    modifier: Modifier = Modifier,
    borderColor: Color = Eta.colors.input,
    containerColor: Color = Eta.colors.popover.copy(alpha = 0.78f),
    shape: Shape = EtaShapes.xlarge,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .border(EtaDimens.border, borderColor, shape),
        content = content,
    )
}
