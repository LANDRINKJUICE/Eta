package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.repository.catalog.RemoteModelCatalog
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBottomSheet
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCheckbox
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.model.ModelSearchQuery

/** 一次拉取的待选结果；确认时保留连接和账号绑定，避免将过期目录写到另一连接。 */
internal data class RemoteModelImport(
    val catalog: RemoteModelCatalog,
    val candidates: List<Model>,
)

@Composable
internal fun RemoteModelImportSheet(
    pending: RemoteModelImport?,
    onDismissRequest: () -> Unit,
    onConfirm: (RemoteModelImport, Set<String>) -> Unit,
) {
    var shown by remember { mutableStateOf(pending) }
    if (pending != null) shown = pending
    var selected by remember(pending) { mutableStateOf(emptySet<String>()) }
    val confirmText = if (selected.isNotEmpty()) {
        stringResource(R.string.remote_model_import_confirm, selected.size)
    } else {
        stringResource(R.string.remote_model_import_pick_hint)
    }
    EtaBottomSheet(
        show = pending != null,
        title = stringResource(R.string.remote_model_import_title),
        onDismissRequest = onDismissRequest,
        onDismissFinished = { if (pending == null) shown = null },
    ) {
        shown?.let { current ->
            key(current) {
                RemoteModelImportContent(
                    pending = current,
                    selected = selected,
                    onSelectionChange = { selected = it },
                    confirmText = confirmText,
                    onConfirm = { selected -> onConfirm(current, selected) },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.RemoteModelImportContent(
    pending: RemoteModelImport,
    selected: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    confirmText: String,
    onConfirm: (Set<String>) -> Unit,
) {
    val candidates = pending.candidates
    var query by remember { mutableStateOf("") }
    val queryState = rememberDraftTextFieldState(query) { query = it }
    val visible = remember(candidates, query) {
        val search = ModelSearchQuery(query)
        candidates.filter { search.matches(it.displayName, it.modelId) }
    }
    val allVisibleSelected = visible.isNotEmpty() && visible.all { it.modelId in selected }
    val searchLabel = stringResource(R.string.ui_search_model_df5586)
    val density = LocalDensity.current
    val sheetHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.72f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = sheetHeight)
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = EtaSpacing.xxl, end = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaText(
                text = stringResource(R.string.remote_model_import_summary, candidates.size),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.weight(1f),
            )
            val toggleAll: () -> Unit = {
                val ids = visible.mapTo(mutableSetOf()) { it.modelId }
                onSelectionChange(if (allVisibleSelected) selected - ids else selected + ids)
            }
            val toggleText = stringResource(
                if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2,
            )
            EtaTextButton(
                text = toggleText,
                onClick = toggleAll,
                enabled = visible.isNotEmpty(),
            )
        }
        EtaField(
            label = searchLabel,
            modifier = Modifier.padding(
                horizontal = EtaSpacing.l,
                vertical = EtaSpacing.xs,
            ),
        ) {
            EtaInputField(state = queryState, label = searchLabel)
        }
        LazyColumn(
            contentPadding = PaddingValues(vertical = EtaSpacing.xs),
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth(),
        ) {
            if (visible.isEmpty()) {
                item(key = "empty") {
                    EtaText(
                        text = stringResource(R.string.page_no_matching_model_found_ae7e96),
                        style = Eta.typography.body1.copy(textAlign = TextAlign.Center),
                        color = Eta.colors.mutedForeground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaSpacing.xl, vertical = EtaSpacing.xxxl),
                    )
                }
            }
            items(visible, key = { it.modelId }) { model ->
                val checked = model.modelId in selected
                EtaInfoItem(
                    title = model.displayName.ifBlank { model.modelId },
                    summary = model.modelId.takeIf { !it.equals(model.displayName, ignoreCase = true) },
                    endActions = {
                        EtaCheckbox(
                            checked = checked,
                            onCheckedChange = {
                                onSelectionChange(if (checked) selected - model.modelId else selected + model.modelId)
                            },
                        )
                    },
                    onClick = {
                        onSelectionChange(if (checked) selected - model.modelId else selected + model.modelId)
                    },
                )
            }
        }
        EtaButton(
            text = confirmText,
            onClick = { onConfirm(selected) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l)
                .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
        )
    }
}
