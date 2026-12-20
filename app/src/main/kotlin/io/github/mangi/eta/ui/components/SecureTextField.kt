package io.github.mangi.eta.ui.components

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
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaText

/** 保留旧名给既有测试；实现改为 Eta 边框/焦点 token 的密码输入框。 */
@Composable
internal fun SecureTextField(
    state: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    visible: Boolean = false,
    enabled: Boolean = true,
    inputTransformation: InputTransformation? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    BasicSecureTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        inputTransformation = inputTransformation,
        textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
        textStyle = Eta.typography.body1.copy(
            color = if (enabled) colors.foreground else colors.disabled,
        ),
        cursorBrush = SolidColor(colors.brandCompound),
        decorator = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = EtaDimens.touchTarget)
                    .clip(EtaShapes.medium)
                    .background(if (enabled) colors.card else colors.disabledBackground)
                    .border(
                        EtaDimens.border,
                        when {
                            focused -> colors.ring
                            else -> colors.input
                        },
                        EtaShapes.medium,
                    )
                    .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs)
                    .onFocusChanged { focused = it.isFocused },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    EtaText(
                        text = label,
                        style = Eta.typography.caption1,
                        color = colors.mutedForeground,
                        maxLines = 1,
                    )
                    inner()
                }
                if (trailingIcon != null) trailingIcon()
            }
        },
    )
}
