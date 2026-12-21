package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

enum class EtaInfoTone { Info, Success, Warning, Danger }

/** Fluent InfoBar 的轻量形态：底色语义块 + 文字 + 可选动作，不加边框与分割线。 */
@Composable
fun EtaInfoBar(
    text: String,
    modifier: Modifier = Modifier,
    tone: EtaInfoTone = EtaInfoTone.Info,
    icon: ImageVector? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Eta.colors
    val background = when (tone) {
        EtaInfoTone.Info -> colors.primarySubtle
        EtaInfoTone.Success -> colors.successSubtle
        EtaInfoTone.Warning -> colors.warningSubtle
        EtaInfoTone.Danger -> colors.destructiveSubtle
    }
    val contentColor = when (tone) {
        EtaInfoTone.Info -> colors.primarySubtleForeground
        EtaInfoTone.Success -> colors.success
        EtaInfoTone.Warning -> colors.warning
        EtaInfoTone.Danger -> colors.destructive
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(EtaShapes.large)
            .background(background)
            .border(EtaDimens.border, Eta.colors.glassBorder, EtaShapes.large)
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            EtaIcon(icon = icon, tint = contentColor, size = EtaDimens.iconSmall)
        }
        EtaText(
            text = text,
            style = Eta.typography.caption1,
            color = contentColor,
            modifier = Modifier.weight(1f).padding(start = if (icon != null) EtaSpacing.s else EtaDimens.zero),
        )
        if (actionText != null && onAction != null) {
            EtaTextButton(text = actionText, onClick = onAction)
        }
    }
}

/** shadcn Skeleton：加载占位块，形状/高度与真实卡片一致，避免加载完跳版。 */
@Composable
fun EtaSkeleton(
    modifier: Modifier = Modifier,
    shape: Shape = EtaShapes.medium,
) {
    val motionEnabled = rememberEtaMotionEnabled()
    val transition = rememberInfiniteTransition(label = "eta_skeleton")
    val alpha by transition.animateFloat(
        initialValue = EtaAlpha.skeletonMin,
        targetValue = if (motionEnabled) EtaAlpha.skeletonMax else EtaAlpha.skeletonMin,
        animationSpec = infiniteRepeatable(
            animation = tween(if (motionEnabled) EtaMotion.progressMs else 1),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eta_skeleton_alpha",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(Eta.colors.muted.copy(alpha = alpha)),
    )
}
