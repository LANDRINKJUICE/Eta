package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** shadcn Input Group 的搜索形态：中性填充 + 放大镜 + 清除，无永久描边。 */
@Composable
fun EtaSearchField(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    val fieldBorder by animateColorAsState(
        targetValue = if (focused) colors.ring else colors.muted,
        animationSpec = tween(durationMillis = etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.cssDefault),
        label = "eta_field_border",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.touchTarget)
            .clip(EtaShapes.large)
            .background(if (enabled) colors.muted else colors.disabledBackground)
            .border(if (focused) EtaDimens.border else EtaDimens.zero, fieldBorder, EtaShapes.large)
            .then(Modifier.etaFocusRing(focused, EtaShapes.large))
            .onFocusChanged { focused = it.isFocused; onFocusChanged(it.isFocused) }
            .padding(horizontal = EtaSpacing.m),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EtaIcon(icon = Icons.Rounded.Search, tint = colors.mutedForeground, size = EtaDimens.iconSmall)
            Box(modifier = Modifier.weight(1f).padding(horizontal = EtaSpacing.s)) {
                if (state.text.isEmpty()) {
                    EtaText(text = placeholder, style = Eta.typography.body1, color = colors.mutedForeground)
                }
                BasicTextField(
                    state = state,
                    enabled = enabled,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = Eta.typography.body1.copy(color = colors.foreground),
                    cursorBrush = SolidColor(colors.brandCompound),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.text.isNotEmpty()) {
                EtaIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.tool_clear_text),
                    onClick = { state.clearText() },
                )
            }
        }
    }
}
