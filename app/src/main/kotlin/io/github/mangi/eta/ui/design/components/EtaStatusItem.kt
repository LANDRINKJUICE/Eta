package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * 说明文字需要区分正常/错误色的可点击行（测试结果、试听状态）。
 * 不修改 EtaInfoItem：只在状态色这一处有差异，独立组件不影响其它设置行。
 */
@Composable
fun EtaStatusItem(
    title: String,
    summary: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summaryError: Boolean = false,
    enabled: Boolean = true,
    endActions: (@Composable () -> Unit)? = null,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (pressed && enabled) {
                    colors.foreground.copy(alpha = EtaAlpha.pressed)
                } else {
                    colors.card
                },
            )
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .heightIn(
                min = if (summary != null) {
                    EtaDimens.itemMinHeightTwoLine
                } else {
                    EtaDimens.itemMinHeight
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            EtaText(
                text = title,
                style = Eta.typography.body1Strong,
                color = if (enabled) colors.foreground else colors.disabled,
                maxLines = 2,
            )
            if (summary != null) {
                EtaText(
                    text = summary,
                    style = Eta.typography.caption1,
                    color = if (summaryError) colors.destructive else colors.mutedForeground,
                    maxLines = 2,
                    modifier = Modifier.padding(top = EtaSpacing.xxs),
                )
            }
        }
        if (endActions != null) {
            Box(modifier = Modifier.padding(start = EtaSpacing.s)) {
                endActions()
            }
        }
    }
}
