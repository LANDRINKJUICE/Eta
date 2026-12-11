package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
    /**
     * 留空时数据层会补上的值。
     *
     * 这些字段的语义是"留空 = 用默认值"，默认值不写出来就没人知道空着会发生什么。
     * 值直接取数据层常量，界面不另抄一份。只在字段为空时显示：填了值以后默认值不再生效，留着会误导。
     */
    placeholder: String? = null,
    onChange: (String) -> Unit,
) {
    var visible by rememberSaveable(label) { mutableStateOf(false) }
    val fieldState = rememberDraftTextFieldState(value, onChange)
    Column(modifier = Modifier.fillMaxWidth()) {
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
        if (placeholder != null && value.isBlank()) {
            Text(
                text = stringResource(R.string.settings_text_field_default_hint, placeholder),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
    }
}
