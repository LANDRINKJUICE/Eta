package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

enum class EtaButtonVariant {
    Primary,
    Secondary,
    Destructive,
}

/**
 * Fluent Button 形态：32dp 视觉高 / 6dp 圆角 / 1px 描边 / 按下 0.95 弹簧缩放。
 * Primary 用中性主色 + 深一档描边；Secondary 用卡片面 + 边框；Destructive 用低饱和语义色。
 */
@Composable
fun EtaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: EtaButtonVariant = EtaButtonVariant.Primary,
    enabled: Boolean = true,
    fillWidth: Boolean = false,
    loading: Boolean = false,
    loadingText: String? = null,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val interactive = enabled && !loading
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && interactive && motionEnabled) 0.95f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_button_press",
    )
    val background = when {
        loading || !enabled -> colors.disabledBackground
        variant == EtaButtonVariant.Primary -> if (pressed) colors.primaryPressed else colors.primary
        variant == EtaButtonVariant.Secondary -> if (pressed) colors.muted else colors.card
        else -> if (pressed) {
            colors.destructiveBorder.copy(alpha = EtaAlpha.pressedStrong)
        } else {
            colors.destructiveSubtle
        }
    }
    val borderColor = when {
        !enabled -> colors.borderSubtle
        loading -> colors.border
        variant == EtaButtonVariant.Primary -> colors.primaryPressed.copy(alpha = EtaAlpha.divider)
        variant == EtaButtonVariant.Secondary -> colors.border
        else -> colors.destructiveBorder
    }
    val contentColor = when {
        !enabled -> colors.disabled
        loading -> colors.mutedForeground
        variant == EtaButtonVariant.Primary -> colors.primaryForeground
        variant == EtaButtonVariant.Secondary -> colors.secondaryForeground
        else -> colors.destructive
    }
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .heightIn(min = EtaDimens.touchTarget)
            .widthIn(min = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = interactive,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = EtaDimens.controlHeight)
                .clip(EtaShapes.medium)
                .background(background)
                .border(EtaDimens.border, borderColor, EtaShapes.medium)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (loading) {
                EtaProgressIndicator(
                    size = EtaDimens.iconSmallButton,
                    color = contentColor,
                )
                if (loadingText != null) {
                    Spacer(modifier = Modifier.width(EtaSpacing.xs))
                    EtaText(
                        text = loadingText,
                        style = Eta.typography.button,
                        color = contentColor,
                        maxLines = 1,
                    )
                }
            } else {
                EtaText(
                    text = text,
                    style = Eta.typography.button,
                    color = contentColor,
                    maxLines = 1,
                )
            }
        }
    }
}
