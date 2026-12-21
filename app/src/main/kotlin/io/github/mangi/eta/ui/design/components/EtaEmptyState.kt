package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** shadcn Empty：图标底 + 标题 + 说明 + 可选操作。 */
@Composable
fun EtaEmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(EtaDimens.emptyIconSize)
                .clip(EtaShapes.full)
                .background(Eta.colors.muted)
                .border(EtaDimens.border, Eta.colors.glassBorder, EtaShapes.full),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = icon,
                tint = Eta.colors.mutedForeground,
                size = EtaDimens.emptyIconGlyph,
            )
        }
        EtaText(
            text = title,
            style = Eta.typography.body1Strong,
            modifier = Modifier.padding(top = EtaSpacing.m),
        )
        if (description != null) {
            EtaText(
                text = description,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        }
        if (action != null) {
            Box(modifier = Modifier.padding(top = EtaSpacing.m)) {
                action()
            }
        }
    }
}
