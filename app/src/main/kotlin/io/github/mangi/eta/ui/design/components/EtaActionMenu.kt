package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

data class EtaActionMenuItem(
    val text: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
)

/** shadcn DropdownMenu 的手机形态：从底部弹出的动作列表，显隐动画与返回由 [EtaSheetDialog] 统一。 */
@Composable
fun EtaActionMenu(
    show: Boolean,
    title: String?,
    items: List<EtaActionMenuItem>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    EtaSheetDialog(onDismiss = onDismiss, title = title, show = show) {
        items.forEachIndexed { index, item ->
            // 按 index 设 key：每行占独立 remember 槽，重排/增删不会把 pressed/focus 贴错行。
            // 菜单项文本可能重复，且 onSelect 用的是下标，不能用 item 内容做 key。
            key(index) {
                EtaActionMenuRow(item = item, index = index, onSelect = onSelect)
            }
        }
    }
}

@Composable
private fun EtaActionMenuRow(
    item: EtaActionMenuItem,
    index: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale = rememberEtaPressScale(pressed, item.enabled)
    val pressedBg = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = item.enabled,
    )
    // 缩放放在 selectable 之后的内层视觉上：热区保持 48dp 不跟着缩。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.touchTarget)
            .selectable(
                selected = false,
                interactionSource = interaction,
                indication = null,
                enabled = item.enabled,
                role = Role.Button,
                onClick = { onSelect(index) },
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .background(pressedBg)
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EtaText(
            text = item.text,
            style = Eta.typography.body1,
            color = when {
                !item.enabled -> colors.disabled
                item.destructive -> colors.destructive
                else -> colors.foreground
            },
        )
    }
}
