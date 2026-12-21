package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes

/** shadcn Checkbox：16dp 方框 + 4dp 圆角；外层 48dp 触控热区。 */
@Composable
fun EtaCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
) {
    val colors = Eta.colors
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) 0.94f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_checkbox_press",
    )
    Box(
        modifier = modifier
            .size(EtaDimens.touchTarget)
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .size(EtaDimens.checkboxSize)
                .clip(EtaShapes.small)
                .background(
                    when {
                        checked && enabled -> colors.brandCompound
                        !enabled -> colors.disabledBackground
                        else -> colors.card
                    },
                )
                .border(
                    EtaDimens.border,
                    when {
                        checked -> colors.brandCompound
                        enabled -> colors.input
                        else -> colors.disabledBorder
                    },
                    EtaShapes.small,
                )
                .then(Modifier.etaFocusRing(focused, EtaShapes.small)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                EtaIcon(
                    icon = Icons.Rounded.Check,
                    tint = colors.onCompound,
                    size = EtaDimens.checkboxGlyph,
                    contentDescription = contentDescription,
                )
            }
        }
    }
}
