package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import androidx.compose.ui.unit.Dp

/** 基础入口与 [EtaInputField] 共用一份实现，避免边框/焦点逻辑分叉；48dp 是最小可点高度。 */
@Composable
fun EtaTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Default,
    minHeight: androidx.compose.ui.unit.Dp = EtaDimens.touchTarget,
) {
    EtaInputField(
        state = state,
        label = label,
        modifier = modifier,
        placeholder = placeholder,
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        imeAction = imeAction,
        minHeight = minHeight,
    )
}

/** shadcn Textarea 结构 + 72dp 起始高度；多行文本由 BasicTextField 自己滚动。 */
@Composable
fun EtaTextArea(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    focusRequester: FocusRequester? = null,
    minHeight: Dp = EtaDimens.textAreaMinHeight,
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
            .heightIn(min = minHeight, max = EtaDimens.textAreaMaxHeight)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.background else colors.disabledBackground)
            .border(
                EtaDimens.border,
                borderColor,
                EtaShapes.medium,
            )
            .clickable(interactionSource = null, indication = null) {
                focusRequester?.requestFocus()
            }
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
        contentAlignment = Alignment.TopStart,
    ) {
        if (state.text.isEmpty()) {
            EtaText(
                text = label,
                style = Eta.typography.body1,
                color = colors.mutedForeground,
                maxLines = 1,
            )
        }
        BasicTextField(
            state = state,
            enabled = enabled,
            lineLimits = TextFieldLineLimits.Default,
            textStyle = Eta.typography.body1.copy(
                color = if (enabled) colors.foreground else colors.disabled,
            ),
            cursorBrush = SolidColor(colors.brandCompound),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused }
                .then(
                    if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
                ),
        )
    }
}

@Composable
fun EtaField(
    label: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    error: String? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = modifier) {
        EtaText(
            text = label,
            style = Eta.typography.body1Strong,
            color = if (error != null) Eta.colors.destructive else Eta.colors.foreground,
            modifier = Modifier.padding(bottom = EtaSpacing.xs),
        )
        content()
        if (error != null) {
            EtaText(
                text = error,
                style = Eta.typography.caption1,
                color = Eta.colors.destructive,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        } else if (description != null) {
            EtaText(
                text = description,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        }
    }
}
