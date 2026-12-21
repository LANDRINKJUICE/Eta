package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

enum class EtaBadgeVariant {
    Default,
    Secondary,
    Outline,
    Destructive,
    Success,
    Warning,
}

/** shadcn Badge 的 20dp 胶囊形态，颜色全部走语义 token。 */
@Composable
fun EtaBadge(
    text: String,
    modifier: Modifier = Modifier,
    variant: EtaBadgeVariant = EtaBadgeVariant.Secondary,
) {
    val colors = Eta.colors
    val background = when (variant) {
        EtaBadgeVariant.Default -> colors.primary
        EtaBadgeVariant.Secondary -> colors.secondary
        EtaBadgeVariant.Outline -> Color.Transparent
        EtaBadgeVariant.Destructive -> colors.destructiveSubtle
        EtaBadgeVariant.Success -> colors.successSubtle
        EtaBadgeVariant.Warning -> colors.warningSubtle
    }
    val content = when (variant) {
        EtaBadgeVariant.Default -> colors.primaryForeground
        EtaBadgeVariant.Secondary -> colors.secondaryForeground
        EtaBadgeVariant.Outline -> colors.foreground
        EtaBadgeVariant.Destructive -> colors.destructive
        EtaBadgeVariant.Success -> colors.success
        EtaBadgeVariant.Warning -> colors.warning
    }
    val borderColor = when (variant) {
        EtaBadgeVariant.Outline -> colors.border
        EtaBadgeVariant.Destructive -> colors.destructiveBorder.copy(alpha = EtaAlpha.divider)
        EtaBadgeVariant.Success -> colors.success.copy(alpha = EtaAlpha.divider)
        EtaBadgeVariant.Warning -> colors.warning.copy(alpha = EtaAlpha.divider)
        else -> colors.borderSubtle
    }
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.badgeHeight)
            .clip(EtaShapes.full)
            .background(background)
            .border(EtaDimens.border, borderColor, EtaShapes.full)
            .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xxs),
        contentAlignment = Alignment.Center,
    ) {
        EtaText(
            text = text,
            style = Eta.typography.caption1Strong,
            color = content,
            maxLines = 1,
        )
    }
}
