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
import androidx.compose.foundation.background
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
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import androidx.compose.ui.unit.Dp

/**
 * shadcn Input 结构 + Fluent 32dp 视觉高度：标签由调用方用 [EtaField] 提供，
 * 这里只负责输入框本体与错误边框。
 */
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
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.muted else colors.disabledBackground)
            .border(
                EtaDimens.border,
                when {
                    isError -> colors.destructive
                    focused -> colors.ring
                    else -> colors.input.copy(alpha = 0.55f)
                },
                EtaShapes.medium,
            )
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
        contentAlignment = Alignment.CenterStart,
    ) {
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
            lineLimits = if (singleLine) {
                TextFieldLineLimits.SingleLine
            } else {
                TextFieldLineLimits.Default
            },
            textStyle = Eta.typography.body1.copy(
                color = if (enabled) colors.foreground else colors.disabled,
            ),
            cursorBrush = SolidColor(colors.brandCompound),
            keyboardOptions = KeyboardOptions(imeAction = imeAction),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = label }
                .onFocusChanged { focused = it.isFocused },
        )
    }
}

/** shadcn Textarea 结构 + Fluent 32dp 起始高度；多行文本由 BasicTextField 自己滚动。 */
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
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight, max = EtaDimens.textAreaMaxHeight)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.muted else colors.disabledBackground)
            .border(
                EtaDimens.border,
                when {
                    isError -> colors.destructive
                    focused -> colors.ring
                    else -> colors.input.copy(alpha = 0.55f)
                },
                EtaShapes.medium,
            )
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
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
