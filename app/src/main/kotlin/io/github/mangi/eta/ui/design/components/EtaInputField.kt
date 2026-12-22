package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * Eta 输入框的可扩展形态：在 [EtaTextField] 的 shadcn 结构 / Fluent 尺寸上，
 * 补上表单页需要的输入变换、键盘类型和行尾动作。仅用于这些能力确实需要的页面。
 */
@Composable
fun EtaInputField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = true,
    inputTransformation: InputTransformation? = null,
    imeAction: ImeAction = ImeAction.Default,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    trailingIcon: (@Composable () -> Unit)? = null,
    minHeight: Dp = EtaDimens.touchTarget,
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    // shadcn Input：border 与 ring 同步 150ms 过渡（input.tsx:10-12 transition-[color,box-shadow]）。
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> colors.destructive
            focused -> colors.ring
            else -> colors.input
        },
        animationSpec = tween(durationMillis = etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.cssDefault),
        label = "eta_field_border",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.background else colors.disabledBackground)
            .border(
                EtaDimens.border,
                borderColor,
                EtaShapes.medium,
            )
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.text.isEmpty() && placeholder != null) {
                    EtaText(
                        text = placeholder,
                        style = Eta.typography.body1,
                        color = colors.mutedForeground,
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    state = state,
                    enabled = enabled,
                    inputTransformation = inputTransformation,
                    lineLimits = if (singleLine) {
                        TextFieldLineLimits.SingleLine
                    } else {
                        TextFieldLineLimits.Default
                    },
                    textStyle = Eta.typography.body1.copy(
                        color = if (enabled) colors.foreground else colors.disabled,
                    ),
                    cursorBrush = SolidColor(colors.brandCompound),
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label }
                        .onFocusChanged { focused = it.isFocused },
                )
            }
            if (trailingIcon != null) {
                Box(modifier = Modifier.padding(start = EtaSpacing.xs)) {
                    trailingIcon()
                }
            }
        }
    }
}
