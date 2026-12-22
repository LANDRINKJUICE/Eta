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
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.KeyboardActionHandler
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * 需要键盘动作或行尾操作的单行输入。形态与 [EtaTextField] 一致，
 * 但不改动通用输入框的 API，避免把终端表单的特殊行为扩散到所有调用方。
 */
@Composable
fun EtaActionTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: () -> Unit = {},
    textStyle: TextStyle = Eta.typography.body1,
    trailingIcon: (@Composable () -> Unit)? = null,
    minHeight: Dp = EtaDimens.touchTarget,
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    val fieldBorder by animateColorAsState(
        targetValue = if (focused) colors.ring else colors.input,
        animationSpec = tween(durationMillis = etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.cssDefault),
        label = "eta_field_border",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.muted else colors.disabledBackground)
            .border(
                EtaDimens.border,
                if (isError) colors.destructive else fieldBorder,
                EtaShapes.medium,
            )
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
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
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = textStyle.copy(
                        color = if (enabled) colors.foreground else colors.disabled,
                    ),
                    cursorBrush = SolidColor(colors.brandCompound),
                    keyboardOptions = keyboardOptions,
                    onKeyboardAction = KeyboardActionHandler { onKeyboardAction() },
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
