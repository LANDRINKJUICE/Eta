package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * 密码输入框：EtaTextField 的边框/焦点形态 + BasicSecureTextField 的遮蔽。
 * 可见性开关在调用方持有状态，切后台/重组不会把密钥明文带进截图。
 */
@Composable
fun EtaSecureTextField(
    state: TextFieldState,
    label: String,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    inputTransformation: InputTransformation? = null,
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
            .heightIn(min = EtaDimens.touchTarget)
            .clip(EtaShapes.medium)
            .background(if (enabled) colors.muted else colors.disabledBackground)
            .border(
                EtaDimens.border,
                if (isError) colors.destructive else fieldBorder,
                EtaShapes.medium,
            )
            .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
            .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xxs),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                BasicSecureTextField(
                    state = state,
                    enabled = enabled,
                    inputTransformation = inputTransformation,
                    textObfuscationMode = if (visible) {
                        TextObfuscationMode.Visible
                    } else {
                        TextObfuscationMode.Hidden
                    },
                    textStyle = Eta.typography.body1.copy(
                        color = if (enabled) colors.foreground else colors.disabled,
                    ),
                    cursorBrush = SolidColor(colors.brandCompound),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = label }
                        .onFocusChanged { focused = it.isFocused },
                )
            }
            EtaIconButton(
                icon = if (visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                contentDescription = stringResource(
                    if (visible) R.string.page_hide_bb0e7e else R.string.page_show_71b677,
                ),
                onClick = { onVisibleChange(!visible) },
            )
        }
    }
}
