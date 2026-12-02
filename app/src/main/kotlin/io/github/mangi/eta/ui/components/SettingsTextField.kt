package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.TextField

@Composable
internal fun SettingsTextField(
    label: String,
    value: String,
    secret: Boolean = false,
    singleLine: Boolean = true,
    /** 多行时的最大可见行数；null 表示不限制（沿用旧行为）。 */
    maxLines: Int? = null,
    enabled: Boolean = true,
    inputTransformation: InputTransformation? = if (singleLine) TrimWhitespace else null,
    onChange: (String) -> Unit,
) {
    var visible by rememberSaveable(label) { mutableStateOf(false) }
    val fieldState = rememberDraftTextFieldState(value, onChange)
    if (secret) {
        SecureTextField(
            state = fieldState,
            inputTransformation = inputTransformation,
            label = label,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            visible = visible,
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = stringResource(
                            if (visible) R.string.page_hide_bb0e7e else R.string.page_show_71b677,
                        ),
                    )
                }
            },
        )
    } else {
        TextField(
            state = fieldState,
            inputTransformation = inputTransformation,
            label = label,
            lineLimits = when {
                singleLine -> TextFieldLineLimits.SingleLine
                maxLines != null -> TextFieldLineLimits.MultiLine(maxHeightInLines = maxLines)
                else -> TextFieldLineLimits.Default
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
