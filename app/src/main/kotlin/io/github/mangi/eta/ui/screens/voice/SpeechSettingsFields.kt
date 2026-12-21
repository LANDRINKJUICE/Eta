package io.github.mangi.eta.ui.screens.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AsrProvider
import io.github.mangi.eta.data.model.TtsProvider
import io.github.mangi.eta.ui.components.TrimWhitespace
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextField
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun AsrProvider.label(): String = stringResource(
    when (this) {
        AsrProvider.QWEN_REALTIME -> R.string.speech_asr_qwen_realtime
        AsrProvider.QWEN_FLASH -> R.string.speech_asr_qwen_flash
        AsrProvider.QWEN_FILE -> R.string.speech_asr_qwen_file
        AsrProvider.DOUBAO -> R.string.speech_asr_doubao
        AsrProvider.MIMO -> R.string.speech_asr_mimo
        AsrProvider.DEEPSEEK -> R.string.speech_asr_deepseek
    },
)

@Composable
internal fun TtsProvider.label(): String = stringResource(
    when (this) {
        TtsProvider.NONE -> R.string.speech_tts_none
        TtsProvider.QWEN -> R.string.speech_tts_qwen
        TtsProvider.DOUBAO -> R.string.speech_tts_doubao
        TtsProvider.GEMINI -> R.string.speech_tts_gemini
        TtsProvider.MINIMAX -> R.string.speech_tts_minimax
        TtsProvider.MIMO -> R.string.speech_tts_mimo
        TtsProvider.DEEPSEEK -> R.string.speech_tts_deepseek
    },
)

@Composable
internal fun SpeechGroupCard(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (title != null) {
        EtaSectionHeader(text = title)
    }
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
        content = content,
    )
}

@Composable
internal fun SpeechNote(text: String, modifier: Modifier = Modifier) {
    EtaText(
        text = text,
        style = Eta.typography.caption1,
        color = Eta.colors.mutedForeground,
        modifier = modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
    )
}

@Composable
internal fun SpeechLoadingState(failure: String?) {
    if (failure != null) {
        EtaEmptyState(title = failure, icon = Icons.Rounded.ErrorOutline)
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = EtaSpacing.xxl),
            contentAlignment = Alignment.Center,
        ) {
            EtaProgressIndicator()
        }
    }
}

@Composable
internal fun SpeechFieldColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.padding(EtaSpacing.l),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
        content = content,
    )
}

/**
 * 语音页的输入框适配层：只把旧组件的字符串入参翻译成 Eta 输入组件，
 * 草稿状态与回写时机沿用 rememberDraftTextFieldState，页面回调原样调用。
 */
@Composable
internal fun SpeechTextField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    secret: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    maxLength: Int? = null,
    error: String? = null,
) {
    val state = rememberDraftTextFieldState(value) { typed ->
        if (maxLength == null || typed.length <= maxLength) onChange(typed)
    }
    if (!singleLine && maxLength != null) {
        LaunchedEffect(state, maxLength) {
            snapshotFlow { state.text.toString() }.collect { typed ->
                if (typed.length > maxLength) {
                    state.setTextAndPlaceCursorAtEnd(typed.take(maxLength))
                }
            }
        }
    }
    EtaField(label = label, error = error) {
        when {
            secret -> {
                var visible by rememberSaveable(label) { mutableStateOf(false) }
                EtaSecureTextField(
                    state = state,
                    label = label,
                    enabled = enabled,
                    isError = error != null,
                    inputTransformation = TrimWhitespace,
                    visible = visible,
                    onVisibleChange = { visible = it },
                )
            }
            singleLine -> EtaTextField(
                state = state,
                label = label,
                enabled = enabled,
                isError = error != null,
            )
            else -> EtaTextArea(
                state = state,
                // EtaTextArea 把 label 当占位符；字段名已由 EtaField 显示，避免同屏出现两次。
                label = "",
                enabled = enabled,
                isError = error != null,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }
}

@Composable
internal fun SpeechSaveBlock(store: SpeechSettingsStore, validate: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(top = EtaSpacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EtaButton(
            text = stringResource(R.string.speech_save),
            enabled = store.loaded && !store.saving,
            loading = store.saving,
            loadingText = stringResource(R.string.speech_saving),
            modifier = Modifier.fillMaxWidth(),
            onClick = { store.save(validate) },
        )
        store.message?.let { message ->
            EtaInfoBar(
                text = message,
                tone = if (store.messageIsError) EtaInfoTone.Danger else EtaInfoTone.Success,
                modifier = Modifier.padding(top = EtaSpacing.s),
            )
        }
    }
}
