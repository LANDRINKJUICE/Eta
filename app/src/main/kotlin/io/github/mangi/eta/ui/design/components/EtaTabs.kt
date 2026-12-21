package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** Fluent TabList + shadcn Tabs：muted 轨道 + 选中的 card 块，不再用描边胶囊。 */
@Composable
fun EtaTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Eta.colors
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .clip(EtaShapes.large)
            .background(colors.muted)
            .padding(EtaSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val focused by interaction.collectIsFocusedAsState()
            val motionEnabled = rememberEtaMotionEnabled()
            val pressScale by animateFloatAsState(
                targetValue = if (pressed && enabled && motionEnabled) 0.98f else 1f,
                animationSpec = EtaMotion.snappy(),
                label = "eta_tab_press_$index",
            )
            val background by animateColorAsState(
                targetValue = when {
                    !enabled -> Color.Transparent
                    selected -> colors.card
                    pressed -> colors.foreground.copy(alpha = EtaAlpha.pressed)
                    else -> Color.Transparent
                },
                // 颜色过渡也随系统动画缩放换算，半速/关闭时一致。
                animationSpec = tween(
                    durationMillis = etaMotionMs(EtaMotion.colorMs),
                    easing = EtaMotion.easeOut,
                ),
                label = "eta_tab_bg_$index",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = EtaDimens.touchTarget)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = {
                            // 切到不同项才震；重复点当前项不震。
                            if (index != selectedIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                            onSelect(index)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = EtaDimens.touchTarget)
                        // 缩放/底色都在 clickable 之后的内层：热区不缩、命中不变。
                        .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                        .clip(EtaShapes.medium)
                        .background(background)
                        .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                        .padding(horizontal = EtaSpacing.s),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaText(
                        text = label,
                        style = if (selected) Eta.typography.body1Strong else Eta.typography.body1,
                        color = when {
                            !enabled -> colors.disabled
                            selected -> colors.foreground
                            else -> colors.mutedForeground
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
