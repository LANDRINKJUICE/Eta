package io.github.mangi.eta.ui.screens.providers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.etaMotionMs

internal fun LazyListScope.providerHeadersEditor(
    headers: List<ProviderHeaderDraft>,
    onHeadersChange: (List<ProviderHeaderDraft>) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    item(key = "custom_headers") {
        ProviderHeadersSection(
            headers = headers,
            onHeadersChange = onHeadersChange,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
        )
    }
}

@Composable
internal fun ProviderHeadersSection(
    headers: List<ProviderHeaderDraft>,
    onHeadersChange: (List<ProviderHeaderDraft>) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    ProviderSection(title = stringResource(R.string.provider_i18n_custom_headers)) {
        val chevronRotation by animateFloatAsState(
            targetValue = if (expanded) 180f else 0f,
            animationSpec = tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut),
        )
        val headersCountTitle = if (headers.isEmpty()) {
            stringResource(R.string.provider_i18n_headers_unset)
        } else {
            pluralStringResource(R.plurals.provider_i18n_headers_count, headers.size, headers.size)
        }
        val headersSummary = stringResource(R.string.provider_i18n_headers_summary)
        val toggleDescription = stringResource(if (expanded) R.string.speech_collapse else R.string.speech_expand)
        val addHeaderTitle = stringResource(R.string.provider_i18n_add_header)
        EtaInfoItem(
            title = headersCountTitle,
            summary = headersSummary,
            endActions = {
                EtaIcon(
                    icon = Icons.Rounded.ExpandMore,
                    contentDescription = toggleDescription,
                    tint = Eta.colors.mutedForeground,
                    size = EtaDimens.iconSmall,
                    // 旋转在图层里读：写成 Modifier 参数会让整段展开区跟着箭头动画逐帧重组。
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                )
            },
            onClick = { onExpandedChange(!expanded) },
        )
        if (expanded) {
            headers.forEach { row ->
                key(row.id) {
                    ProviderHeaderRow(
                        row = row,
                        onNameChange = { value ->
                            onHeadersChange(headers.map {
                                if (it.id == row.id) it.copy(header = it.header.copy(name = value)) else it
                            })
                        },
                        onValueChange = { value ->
                            onHeadersChange(headers.map {
                                if (it.id == row.id) it.copy(header = it.header.copy(value = value)) else it
                            })
                        },
                        onRemove = { onHeadersChange(headers.filterNot { it.id == row.id }) },
                    )
                }
            }
            Box(modifier = Modifier.padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs)) {
                EtaTextButton(
                    text = addHeaderTitle,
                    leadingIcon = Icons.Rounded.Add,
                    onClick = { onHeadersChange(headers + ProviderHeaderDraft()) },
                )
            }
        }
    }
}

@Composable
private fun ProviderHeaderRow(
    row: ProviderHeaderDraft,
    onNameChange: (String) -> Unit,
    onValueChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val nameState = rememberDraftTextFieldState(row.header.name, onNameChange)
    val valueState = rememberDraftTextFieldState(row.header.value, onValueChange)
    var visible by remember(row.id) { mutableStateOf(false) }
    val nameLabel = stringResource(R.string.provider_i18n_header_name)
    val valueLabel = stringResource(R.string.provider_i18n_header_value)
    Row(
        modifier = Modifier.padding(
            start = EtaSpacing.l,
            top = EtaSpacing.m,
            bottom = EtaSpacing.m,
            end = EtaSpacing.s,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        ) {
            EtaField(label = nameLabel) {
                EtaInputField(state = nameState, label = nameLabel)
            }
            EtaField(label = valueLabel) {
                EtaSecureTextField(
                    state = valueState,
                    label = valueLabel,
                    visible = visible,
                    onVisibleChange = { visible = it },
                )
            }
        }
        EtaIconButton(
            icon = Icons.Rounded.Delete,
            contentDescription = stringResource(R.string.ui_delete_3755f5),
            onClick = onRemove,
        )
    }
}
