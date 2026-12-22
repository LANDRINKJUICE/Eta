@file:android.annotation.SuppressLint("LocalContextGetResourceValueCall")

package io.github.mangi.eta.ui.screens.providers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.auth.ProviderAuthException
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.provider.GeminiModelCapabilities
import io.github.mangi.eta.data.repository.ModelRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.repository.catalog.RemoteModelFetcher
import io.github.mangi.eta.ui.components.DecimalDigits
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaCheckbox
import io.github.mangi.eta.ui.design.components.EtaChip
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogFooter
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.model.ModelSearchQuery
import io.github.mangi.eta.ui.model.formatCompactTokenCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val editableReasoningEfforts = listOf(
    ReasoningEffort.OFF,
    ReasoningEffort.MINIMAL,
    ReasoningEffort.LOW,
    ReasoningEffort.MEDIUM,
    ReasoningEffort.HIGH,
    ReasoningEffort.XHIGH,
    ReasoningEffort.MAX,
)

/**
 * 常见上下文窗口档位。取十进制整数：标称 262,144、1,048,576 的模型按 256K、1M 填写只会略早压缩，
 * 不会越过真实上限。
 */
internal val contextWindowPresets = listOf(128_000, 200_000, 256_000, 512_000, 1_000_000)

internal fun contextWindowInputError(
    value: String,
    errorMessage: String = "Context window must be a positive integer",
): String? {
    val normalized = value.trim()
    return if (normalized.toIntOrNull()?.let { it > 0 } == true) {
        null
    } else {
        errorMessage
    }
}

internal fun filterProviderModels(models: List<Model>, query: String): List<Model> {
    val search = ModelSearchQuery(query)
    return models
        .sortedBy { it.sortOrder }
        .filter { model -> search.matches(model.displayName, model.modelId) }
}

@Composable
internal fun ProviderModelsTab(
    provider: ProviderSetting,
    scope: CoroutineScope,
    contentSidePadding: Dp = EtaDimens.zero,
    contentTopPadding: Dp = EtaDimens.zero,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val fetchScope = rememberCoroutineScope()
    val selectedModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    var isFetching by remember { mutableStateOf(false) }
    var isMutatingModel by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editingModel by remember { mutableStateOf<Model?>(null) }
    var retainedEditingModel by remember { mutableStateOf<Model?>(null) }
    if (editingModel != null) retainedEditingModel = editingModel
    var isCreatingModel by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var modelPendingDelete by remember { mutableStateOf<Model?>(null) }
    var retainedModelPendingDelete by remember { mutableStateOf<Model?>(null) }
    if (modelPendingDelete != null) retainedModelPendingDelete = modelPendingDelete
    LaunchedEffect(modelPendingDelete) {
        if (modelPendingDelete == null) retainedModelPendingDelete = null
    }
    var selectionMode by remember(provider.id) { mutableStateOf(false) }
    // 退出多选时不清空已选集合：编辑栏和删除按钮还在退场动画里，清空会让数量闪成 0。
    // 下次进入多选会整体替换为当次长按的模型，旧集合不会带进新一轮选择。
    var selectedModelIds by remember(provider.id) { mutableStateOf(setOf<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var modelSearchQuery by remember(provider.id) { mutableStateOf("") }
    val modelSearchState = rememberDraftTextFieldState(modelSearchQuery) { modelSearchQuery = it }
    var pendingImport by remember(provider.id) { mutableStateOf<RemoteModelImport?>(null) }
    val normalizedModelSearchQuery = modelSearchQuery.trim()
    val filteredModels = remember(provider.models, modelSearchQuery) {
        filterProviderModels(provider.models, modelSearchQuery)
    }

    val selectionBackState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = selectionBackState,
        isBackEnabled = selectionMode,
        onBackCompleted = {
            selectionMode = false
        },
    )

    val onPullRemoteModels: () -> Unit = {
        fetchScope.launch {
            isFetching = true
            message = null
            try {
                val catalog = RemoteModelFetcher.fetchCatalog(provider).getOrElse { throwable ->
                    message = context.getString(
                        R.string.provider_error,
                        throwable.message ?: throwable.javaClass.simpleName,
                    )
                    return@launch
                }
                if (ProviderAuthModes.isOAuth(provider.authMode)) {
                    val sync = ModelRepository.syncRemoteCatalog(catalog)
                    RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                    message = context.resources.getQuantityString(
                        R.plurals.provider_i18n_synced_remote_models,
                        sync.fetchedCount,
                        sync.fetchedCount,
                    )
                    return@launch
                }
                val candidates = ModelRepository.newRemoteModels(provider.id, catalog.models)
                if (candidates.isNotEmpty()) {
                    pendingImport = RemoteModelImport(catalog, candidates)
                    return@launch
                }
                val sync = ModelRepository.syncRemoteCatalog(catalog, emptySet())
                if (sync.applied) {
                    RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                }
                message = if (sync.applied) {
                    context.getString(R.string.provider_models_up_to_date)
                } else {
                    context.getString(R.string.page_the_remote_end_did_not_return_a_usable_conversation__781487)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                message = context.getString(
                    R.string.provider_error,
                    throwable.message ?: context.getString(R.string.provider_sync_failed),
                )
            } finally {
                isFetching = false
            }
        }
    }
    val onOpenAddCustomModel: () -> Unit = {
        editorError = null
        isCreatingModel = true
        editingModel = Model(
            id = "",
            modelId = "",
            displayName = context.getString(R.string.page_custom_model_25be0f),
        )
    }

    val modelListTitle = if (normalizedModelSearchQuery.isBlank()) {
        stringResource(R.string.provider_model_list_count, provider.models.size)
    } else {
        stringResource(
            R.string.provider_model_list_matches,
            filteredModels.size,
            provider.models.size,
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = contentSidePadding,
                top = contentTopPadding,
                end = contentSidePadding,
                bottom = EtaSpacing.s,
            ),
            overscrollEffect = null,
        ) {
            item(key = "actions", contentType = "section") {
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = expandVertically(selectionEnterMotion(), expandFrom = Alignment.Top) +
                        fadeIn(selectionFade(delayMillis = EtaMotion.staggerMs * 2)),
                    exit = shrinkVertically(selectionExitMotion(), shrinkTowards = Alignment.Top) +
                        fadeOut(selectionFade()),
                ) {
                    Column {
                        EtaSectionHeader(text = stringResource(R.string.ui_model_management_183414))
                        EtaCard(
                            modifier = Modifier
                                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                                .padding(bottom = EtaSpacing.m),
                        ) {
                            Column(
                                modifier = Modifier.padding(EtaDimens.cardContentPadding),
                                verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                            ) {
                                // 与数据备份页、提供商详情页同一套：两个动作并排等宽，
                                // 主操作黑底、次操作描边，不再是两块整行灰砖。
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                                ) {
                                    EtaButton(
                                        text = stringResource(
                                            if (isFetching) {
                                                R.string.page_retrieving_a880c9
                                            } else {
                                                R.string.page_automatically_pull_from_remote_f883d0
                                            },
                                        ),
                                        onClick = onPullRemoteModels,
                                        enabled = !isFetching,
                                        variant = EtaButtonVariant.Primary,
                                        fillWidth = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    EtaButton(
                                        text = stringResource(R.string.ui_add_custom_model_a5ddc0),
                                        onClick = onOpenAddCustomModel,
                                        enabled = !isFetching,
                                        variant = EtaButtonVariant.Outline,
                                        fillWidth = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        // 结果提示放在动作卡片外：InfoBar 自带语义底+边框，套进卡片会线套线。
                        val failPrefix = stringResource(R.string.page_fail_3e3c80)
                        message?.takeIf { it.isNotBlank() }?.let { text ->
                            EtaInfoBar(
                                text = text,
                                tone = if (text.startsWith(failPrefix)) {
                                    EtaInfoTone.Danger
                                } else {
                                    EtaInfoTone.Success
                                },
                                modifier = Modifier
                                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                                    .padding(bottom = EtaSpacing.m),
                            )
                        }
                    }
                }
            }

            item(key = "model_search", contentType = "search") {
                val searchLabel = stringResource(R.string.ui_search_model_df5586)
                EtaField(
                    label = searchLabel,
                    modifier = Modifier.padding(
                        horizontal = EtaDimens.pageHorizontalPadding,
                        vertical = EtaSpacing.s,
                    ),
                ) {
                    EtaInputField(state = modelSearchState, label = searchLabel)
                }
            }

            if (provider.models.isEmpty() || filteredModels.isEmpty()) {
                item(key = "models_empty", contentType = "empty") {
                    EtaEmptyState(
                        icon = if (provider.models.isEmpty()) Icons.Rounded.CloudOff else Icons.Rounded.SearchOff,
                        title = stringResource(
                            if (provider.models.isEmpty()) {
                                R.string.page_there_is_no_model_yet_please_pull_it_from_the_remote_ced865
                            } else {
                                R.string.page_no_matching_model_found_ae7e96
                            },
                        ),
                    )
                }
            } else {
                item(key = "models_title", contentType = "section_title") {
                    if (selectionMode) {
                        val visibleIds = filteredModels.mapTo(mutableSetOf()) { it.id }
                        val allVisibleSelected = visibleIds.isNotEmpty() && selectedModelIds.containsAll(visibleIds)
                        val selectedTitle = pluralStringResource(
                            R.plurals.provider_models_selected,
                            selectedModelIds.size,
                            selectedModelIds.size,
                        )
                        val actionLabel = stringResource(
                            if (allVisibleSelected) R.string.page_select_none_ba20eb else R.string.page_select_all_3e44b2,
                        )
                        val onToggleSelectAll: () -> Unit = {
                            selectedModelIds = if (allVisibleSelected) {
                                selectedModelIds - visibleIds
                            } else {
                                selectedModelIds + visibleIds
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            EtaText(
                                text = selectedTitle,
                                style = Eta.typography.caption1Strong,
                                color = Eta.colors.mutedForeground,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = EtaSpacing.s),
                            )
                            EtaTextButton(
                                text = actionLabel,
                                enabled = !isFetching && visibleIds.isNotEmpty(),
                                onClick = onToggleSelectAll,
                            )
                        }
                    } else {
                        EtaSectionHeader(text = modelListTitle)
                    }
                }
                items(
                    items = filteredModels,
                    key = { it.id },
                    contentType = { "model" },
                ) { model ->
                    EtaCard(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = tween(EtaMotion.fast, easing = EtaMotion.easeOut),
                                placementSpec = EtaMotion.layout(),
                                fadeOutSpec = tween(EtaMotion.closeMs, easing = EtaMotion.easeIn),
                            )
                            .padding(horizontal = EtaDimens.pageHorizontalPadding)
                            .padding(bottom = EtaSpacing.m),
                    ) {
                                ModelListItem(
                                    model = model,
                                    enabled = !isFetching,
                                    isSelected = model.id == selectedModelId,
                                    selectionMode = selectionMode,
                                    checked = model.id in selectedModelIds,
                                    onToggleChecked = {
                                        selectedModelIds = if (model.id in selectedModelIds) {
                                            selectedModelIds - model.id
                                        } else {
                                            selectedModelIds + model.id
                                        }
                                    },
                                    onEnterSelection = {
                                        selectionMode = true
                                        selectedModelIds = setOf(model.id)
                                    },
                                    onEdit = {
                                        editorError = null
                                        isCreatingModel = false
                                        editingModel = model
                                    },
                                    onSetCurrent = {
                                        scope.launch {
                                            try {
                                                RuntimeConfigRepository.setSelectedModelId(model.id)
                                                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (failure: ProviderAuthException) {
                                                message = context.getString(
                                                    R.string.provider_error,
                                                    failure.message ?: context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                                )
                                            } catch (_: Exception) {
                                                message = context.getString(
                                                    R.string.provider_error,
                                                    context.getString(R.string.state_ui_model_switching_failed_please_try_again_later_4af439),
                                                )
                                            }
                                        }
                                    },
                                )
                    }
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") {
                Spacer(
                    modifier = Modifier
                        .height(
                            if (selectionMode) {
                                EtaDimens.itemMinHeightTwoLine + EtaSpacing.xxl
                            } else {
                                EtaSpacing.xxl
                            },
                        )
                        .navigationBarsPadding(),
                )
            }
        }

        AnimatedVisibility(
            visible = selectionMode,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(selectionEnterMotion()) { it } + fadeIn(selectionFade()),
            exit = slideOutVertically(selectionExitMotion()) { it } + fadeOut(selectionFade()),
        ) {
            ModelDeleteBar(
                selectedCount = selectedModelIds.size,
                enabled = !isFetching,
                onCancel = { selectionMode = false },
                onDelete = { showBatchDeleteDialog = true },
            )
        }
    }

    val activeEditingModel = editingModel ?: retainedEditingModel
    if (activeEditingModel != null) {
        ModelEditDialog(
            show = editingModel != null,
            nativeGemini = provider is GeminiProviderSetting,
            vertexGemini = (provider as? GeminiProviderSetting)?.isVertexAi == true,
            model = activeEditingModel,
            isNew = isCreatingModel,
            isSaving = isMutatingModel,
            error = editorError,
            onDismiss = {
                if (!isMutatingModel) editingModel = null
            },
            onDismissFinished = {
                if (editingModel == null) retainedEditingModel = null
            },
            onSubmit = { updated ->
                if (isMutatingModel) return@ModelEditDialog
                scope.launch {
                    isMutatingModel = true
                    editorError = null
                    try {
                        val saved = ModelRepository.saveModel(provider.id, updated)
                        RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                        editingModel = null
                        message = context.getString(R.string.provider_model_saved, saved.displayName)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (throwable: Throwable) {
                        editorError = throwable.message ?: context.getString(R.string.page_save_failed_40525a)
                    } finally {
                        isMutatingModel = false
                    }
                }
            },
            onDelete = if (isCreatingModel) null else {
                {
                    modelPendingDelete = activeEditingModel
                    editingModel = null
                }
            },
        )
    }

    val activeDeleteModel = modelPendingDelete ?: retainedModelPendingDelete
    val deleteConfirmText = stringResource(if (isMutatingModel) R.string.page_deleting_6f941d else R.string.page_delete_3755f5)
    val onConfirmDeleteModel: (Model) -> Unit = { model ->
        scope.launch {
            isMutatingModel = true
            try {
                ModelRepository.deleteModel(provider.id, model.id)
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                message = context.getString(R.string.provider_model_deleted, model.displayName)
                modelPendingDelete = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                message = context.getString(
                    R.string.provider_error,
                    throwable.message ?: context.getString(R.string.provider_delete_failed),
                )
                modelPendingDelete = null
            } finally {
                isMutatingModel = false
            }
        }
    }

    val batchConfirmText = stringResource(if (isMutatingModel) R.string.page_deleting_6f941d else R.string.page_delete_3755f5)
    val batchSummary = pluralStringResource(
        R.plurals.provider_selected_delete_summary,
        selectedModelIds.size,
        selectedModelIds.size,
    )
    val onConfirmBatchDelete: () -> Unit = {
        scope.launch {
            val deletedCount = selectedModelIds.size
            isMutatingModel = true
            try {
                ModelRepository.deleteModels(provider.id, selectedModelIds)
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                message = context.resources.getQuantityString(
                    R.plurals.provider_models_deleted,
                    deletedCount,
                    deletedCount,
                )
                showBatchDeleteDialog = false
                selectionMode = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                message = context.getString(
                    R.string.provider_error,
                    throwable.message ?: context.getString(R.string.provider_delete_failed),
                )
                showBatchDeleteDialog = false
            } finally {
                isMutatingModel = false
            }
        }
    }

    EtaConfirmDialog(
        show = modelPendingDelete != null,
        title = stringResource(R.string.ui_delete_model_cf24da),
        description = stringResource(R.string.provider_model_delete_summary, activeDeleteModel?.displayName.orEmpty()),
        confirmText = deleteConfirmText,
        confirmEnabled = !isMutatingModel && activeDeleteModel != null,
        confirmLoading = isMutatingModel,
        destructive = true,
        onConfirm = { activeDeleteModel?.let(onConfirmDeleteModel) },
        onDismiss = { if (!isMutatingModel) modelPendingDelete = null },
    )
    EtaConfirmDialog(
        show = showBatchDeleteDialog,
        title = stringResource(R.string.ui_delete_model_cf24da),
        description = batchSummary,
        confirmText = batchConfirmText,
        confirmEnabled = !isMutatingModel,
        confirmLoading = isMutatingModel,
        destructive = true,
        onConfirm = onConfirmBatchDelete,
        onDismiss = { if (!isMutatingModel) showBatchDeleteDialog = false },
    )

    RemoteModelImportSheet(
        pending = pendingImport,
        onDismissRequest = { pendingImport = null },
        onConfirm = { pending, adopted ->
            pendingImport = null
            scope.launch {
                isMutatingModel = true
                try {
                    val sync = ModelRepository.syncRemoteCatalog(pending.catalog, adopted)
                    if (sync.applied) {
                        RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                    }
                    message = when {
                        !sync.applied -> context.getString(R.string.page_the_remote_end_did_not_return_a_usable_conversation__781487)
                        adopted.isEmpty() -> context.getString(R.string.provider_models_up_to_date)
                        else -> context.resources.getQuantityString(
                            R.plurals.provider_models_added,
                            sync.addedCount,
                            sync.addedCount,
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    message = context.getString(
                        R.string.provider_error,
                        throwable.message ?: context.getString(R.string.provider_sync_failed),
                    )
                } finally {
                    isMutatingModel = false
                }
            }
        },
    )
}

/** 进出多选只做位移与透明度，节奏统一走 EtaMotion：进入 easeOut，退出更快的 easeIn。 */
private fun <T> selectionEnterMotion() =
    tween<T>(EtaMotion.pageMs, easing = EtaMotion.easeOut)

private fun <T> selectionExitMotion() =
    tween<T>(EtaMotion.closeMs, easing = EtaMotion.easeIn)

private fun selectionFade(delayMillis: Int = 0) =
    tween<Float>(EtaMotion.fast, delayMillis = delayMillis, easing = EtaMotion.easeOut)

@Composable
private fun ModelDeleteBar(
    selectedCount: Int,
    enabled: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = enabled && selectedCount > 0
    EtaCard(
        modifier = Modifier
            .navigationBarsPadding()
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.m),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaTextButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            EtaTextButton(
                text = if (selectedCount > 0) {
                    pluralStringResource(R.plurals.provider_delete_models_action, selectedCount, selectedCount)
                } else {
                    stringResource(R.string.page_delete_3755f5)
                },
                enabled = active,
                destructive = true,
                onClick = onDelete,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModelListItem(
    model: Model,
    enabled: Boolean,
    isSelected: Boolean,
    selectionMode: Boolean,
    checked: Boolean,
    onToggleChecked: () -> Unit,
    onEnterSelection: () -> Unit,
    onEdit: () -> Unit,
    onSetCurrent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = if (selectionMode) onToggleChecked else onSetCurrent,
                onLongClick = {
                    if (selectionMode) onToggleChecked() else onEnterSelection()
                },
            )
            .background(if (pressed && enabled) Eta.colors.accent else Color.Transparent)
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            EtaText(
                text = model.displayName,
                style = Eta.typography.body1Strong,
                color = if (isSelected && !selectionMode) Eta.colors.brandForeground else Eta.colors.foreground,
                maxLines = 1,
            )
            EtaText(
                text = model.modelId,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                maxLines = 1,
                modifier = Modifier.padding(top = EtaSpacing.xxs),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
                modifier = Modifier.padding(top = EtaSpacing.xs),
            ) {
                capabilityTags(model).forEach { tag ->
                    EtaBadge(text = tag)
                }
                if (isSelected) {
                    EtaBadge(
                        text = stringResource(R.string.ui_current_25e74d),
                        variant = EtaBadgeVariant.Default,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(EtaSpacing.s))
        if (selectionMode) {
            EtaCheckbox(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onToggleChecked() },
            )
        } else {
            EtaIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = stringResource(R.string.ui_edit_model_parameters_ba4864),
                enabled = enabled,
                onClick = onEdit,
            )
        }
    }
}

@Composable
private fun ModelEditDialog(
    show: Boolean,
    nativeGemini: Boolean,
    vertexGemini: Boolean,
    model: Model,
    isNew: Boolean,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onSubmit: (Model) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val initialCapabilities = when {
        vertexGemini -> GeminiModelCapabilities.resolveVertexReasoning(model)
        nativeGemini -> GeminiModelCapabilities.resolveReasoning(model)
        else -> model.effectiveReasoningCapabilities
    }
    val displayNameState = remember(model.id, isNew) { TextFieldState(model.displayName) }
    val modelIdState = remember(model.id, isNew) { TextFieldState(model.modelId) }
    val availableEfforts = when {
        vertexGemini -> GeminiModelCapabilities.requestReasoningCapabilities(modelIdState.text.toString()).supportedEfforts
        nativeGemini -> GeminiModelCapabilities.configurableEfforts
        else -> editableReasoningEfforts
    }
    val contextWindowOverrideTextState = remember(model.id, isNew) {
        // 早先拉取、未写入窗口的模型也带着远端标注，打开编辑时直接预填。
        TextFieldState((model.contextWindowOverride ?: model.contextWindow)?.toString().orEmpty())
    }
    var reasoningOverrideActive by remember(model.id, isNew) {
        mutableStateOf(
            model.reasoningOverride != null || model.reasoningCapabilitiesOverride != null
        )
    }
    var reasoningEnabled by remember(model.id, isNew) {
        mutableStateOf(
            if (nativeGemini) model.reasoningOverride ?: initialCapabilities?.supportedEfforts.orEmpty().isNotEmpty()
            else model.supportsReasoning
        )
    }
    var selectedReasoningEfforts by remember(model.id, isNew) {
        mutableStateOf(
            initialCapabilities
                ?.selectableEfforts
                ?.toSet()
                .orEmpty() + ReasoningEffort.DEFAULT
        )
    }
    val contextError = contextWindowInputError(contextWindowOverrideTextState.text.toString())

    fun resetAutomaticReasoning() {
        reasoningOverrideActive = false
        val automaticCapabilities = if (nativeGemini) GeminiModelCapabilities.resolveReasoning(
            model.copy(modelId = modelIdState.text.toString(), reasoningOverride = null, reasoningCapabilitiesOverride = null),
        ) else model.reasoningCapabilities
        reasoningEnabled = if (nativeGemini) automaticCapabilities?.supportedEfforts.orEmpty().isNotEmpty()
            else model.reasoning == true
        selectedReasoningEfforts = automaticCapabilities
            ?.selectableEfforts
            ?.toSet()
            .orEmpty() + ReasoningEffort.DEFAULT
    }

    fun updated(): Model = model.copy(
        displayName = displayNameState.text.toString().trim(),
        modelId = modelIdState.text.toString().trim(),
        contextWindowOverride = contextWindowOverrideTextState.text.toString().trim()
            .takeIf(String::isNotEmpty)
            ?.toInt(),
        reasoningOverride = reasoningEnabled.takeIf { reasoningOverrideActive },
        reasoningCapabilitiesOverride = if (reasoningOverrideActive && reasoningEnabled) {
            val canDisable = !nativeGemini && ReasoningEffort.OFF in selectedReasoningEfforts
            (model.effectiveReasoningCapabilities ?: ModelReasoningCapabilities()).copy(
                supportedEfforts = availableEfforts.filter { effort ->
                    effort != ReasoningEffort.OFF && effort in selectedReasoningEfforts
                },
                defaultEffort = model.effectiveReasoningCapabilities
                    ?.defaultEffort
                    ?.takeIf { it in selectedReasoningEfforts },
                defaultEnabled = true,
                mandatory = !canDisable,
                canDisable = canDisable,
            )
        } else {
            null
        },
    )

    val dialogTitle = stringResource(if (isNew) R.string.page_add_model_532a64 else R.string.page_edit_model_29e31e)
    val confirmText = stringResource(if (isSaving) R.string.page_saving_d70d42 else R.string.page_save_fadf24)
    val modelIdError = if (vertexGemini && modelIdState.text.isNotBlank() && !GeminiModelCapabilities.isGemini4(modelIdState.text.toString())) {
        stringResource(R.string.provider_i18n_vertex_gemini4_only)
    } else null
    val confirmEnabled = !isSaving &&
        displayNameState.text.isNotBlank() &&
        modelIdState.text.isNotBlank() &&
        modelIdError == null &&
        contextError == null
    val contextValue = contextWindowOverrideTextState.text.toString().toIntOrNull()
    val thinkingTitle = stringResource(
        if (nativeGemini) R.string.provider_i18n_gemini_thinking_levels else R.string.ui_support_thinking_5b9e4c,
    )
    val thinkingSummary = if (nativeGemini) {
        stringResource(R.string.provider_i18n_gemini_thinking_summary)
    } else if (reasoningOverrideActive) {
        stringResource(R.string.page_covered_model_automatic_capabilities_3fa7d4)
    } else {
        stringResource(if (model.reasoning == true) R.string.provider_auto_reasoning_detected
            else R.string.provider_auto_reasoning_unknown)
    }
    val effortHelp = stringResource(
        when {
            vertexGemini -> R.string.provider_i18n_vertex_effort_help
            nativeGemini -> R.string.provider_i18n_gemini_effort_help
            else -> R.string.ui_only_check_the_ranges_actually_supported_by_the_mode_2c343d
        },
    )
    val displayNameLabel = stringResource(R.string.ui_display_name_ed16be)
    val modelIdLabel = "Model ID"
    val contextWindowLabel = stringResource(R.string.ui_context_length_tokens_227860)
    val contextHint = when {
        contextWindowOverrideTextState.text.isBlank() ->
            stringResource(R.string.provider_context_window_hint)
        contextError != null ->
            stringResource(R.string.provider_context_window_invalid)
        contextValue != null && contextValue !in contextWindowPresets ->
            stringResource(R.string.provider_context_window_value, formatCompactTokenCount(contextValue))
        else -> stringResource(R.string.provider_context_window_usage)
    }
    // 只关闭（置 editingModel=null），retained 的清理交给 EtaDialog 退出动画结束后的回调，
    // 否则这里同步清空 retained 会让调用方下一帧把整个对话框卸载，退出动画播不出来。
    val dismiss: () -> Unit = {
        if (!isSaving) onDismiss()
    }

    EtaDialog(
        onDismissRequest = dismiss,
        show = show,
        onDismissFinished = onDismissFinished,
    ) {
        EtaDialogTitle(text = dialogTitle)
        EtaDialogContent {
            EtaField(label = displayNameLabel) {
                EtaInputField(
                    state = displayNameState,
                    label = displayNameLabel,
                    enabled = !isSaving,
                    imeAction = ImeAction.Next,
                )
            }
            EtaField(label = modelIdLabel, error = modelIdError) {
                EtaInputField(
                    state = modelIdState,
                    label = modelIdLabel,
                    enabled = !isSaving,
                    isError = modelIdError != null,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                )
            }
            EtaField(
                label = contextWindowLabel,
                description = contextHint,
                error = contextError,
            ) {
                EtaInputField(
                    state = contextWindowOverrideTextState,
                    label = contextWindowLabel,
                    enabled = !isSaving,
                    isError = contextError != null,
                    inputTransformation = DecimalDigits,
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            ) {
                contextWindowPresets.forEach { preset ->
                    EtaChip(
                        text = formatCompactTokenCount(preset),
                        selected = contextValue == preset,
                        enabled = !isSaving,
                        onClick = { contextWindowOverrideTextState.setTextAndPlaceCursorAtEnd(preset.toString()) },
                    )
                }
            }
            // 正文已按 16dp 缩进，而 EtaSwitchItem 自带 16dp 内边距 + 64dp 行高，
            // 放进对话框会比上面的字段再深一级、把这一段撑成独立卡片；这里改成与字段同网格的内联开关行。
            val thinkingInteraction = remember { MutableInteractionSource() }
            val thinkingPressed by thinkingInteraction.collectIsPressedAsState()
            val thinkingFocused by thinkingInteraction.collectIsFocusedAsState()
            val thinkingBackground = rememberEtaPressedColor(
                pressed = thinkingPressed,
                resting = Color.Transparent,
                pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
                enabled = !isSaving,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = EtaDimens.touchTarget)
                    .toggleable(
                        value = reasoningEnabled,
                        interactionSource = thinkingInteraction,
                        indication = null,
                        enabled = !isSaving,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            reasoningOverrideActive = true
                            reasoningEnabled = enabled
                        },
                    )
                    .background(thinkingBackground, EtaShapes.medium)
                    .then(Modifier.etaFocusRing(thinkingFocused, EtaShapes.medium))
                    .padding(vertical = EtaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    EtaText(
                        text = thinkingTitle,
                        style = Eta.typography.body1Strong,
                        color = if (isSaving) Eta.colors.disabled else Eta.colors.foreground,
                        maxLines = 2,
                    )
                    EtaText(
                        text = thinkingSummary,
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        maxLines = 2,
                        modifier = Modifier.padding(top = EtaSpacing.xxs),
                    )
                }
                Spacer(modifier = Modifier.width(EtaSpacing.m))
                EtaSwitchIndicator(checked = reasoningEnabled, enabled = !isSaving)
            }
            if (reasoningEnabled) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                ) {
                    availableEfforts.forEach { effort ->
                        val checked = effort in selectedReasoningEfforts
                        EtaChip(
                            text = effort.displayName,
                            selected = checked,
                            enabled = !isSaving,
                            onClick = {
                                reasoningOverrideActive = true
                                selectedReasoningEfforts = if (checked) {
                                    selectedReasoningEfforts - effort
                                } else {
                                    selectedReasoningEfforts + effort
                                }
                            },
                        )
                    }
                }
            }
            EtaText(
                text = effortHelp,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
            )
            error?.let { message ->
                EtaInfoBar(
                    text = message,
                    tone = EtaInfoTone.Danger,
                )
            }
            if (reasoningOverrideActive || onDelete != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 恢复自动改成和删除模型同高的描边钮，两个并排时各占一半：
                    // 裸文字按钮挨着红块时，「改回自动」会被读成删除的附属说明而不是并列动作。
                    // 只剩一个动作时不给 weight/fillWidth，保持自然宽度靠左，不把单个按钮拉成整行色块。
                    val paired = reasoningOverrideActive && onDelete != null
                    if (reasoningOverrideActive) {
                        EtaButton(
                            text = stringResource(R.string.ui_restore_automatic_8d4e1e),
                            enabled = !isSaving,
                            variant = EtaButtonVariant.Outline,
                            fillWidth = paired,
                            modifier = if (paired) Modifier.weight(1f) else Modifier,
                            onClick = ::resetAutomaticReasoning,
                        )
                    }
                    onDelete?.let { delete ->
                        EtaButton(
                            text = stringResource(R.string.ui_delete_model_cf24da),
                            enabled = !isSaving,
                            variant = EtaButtonVariant.Destructive,
                            fillWidth = paired,
                            modifier = if (paired) Modifier.weight(1f) else Modifier,
                            onClick = delete,
                        )
                    }
                }
            }
        }
        EtaDialogFooter(
            confirmText = confirmText,
            onCancel = dismiss,
            onConfirm = { onSubmit(updated()) },
            cancelEnabled = !isSaving,
            confirmEnabled = confirmEnabled,
            confirmLoading = isSaving,
            destructive = false,
        )
    }
}

@Composable
private fun capabilityTags(model: Model): List<String> = buildList {
    add(
        model.effectiveContextWindow?.let { contextWindow ->
            stringResource(
                R.string.provider_context_tag,
                formatCompactTokenCount(contextWindow),
            )
        } ?: stringResource(R.string.page_context_unknown_b6ae7b)
    )
    if (model.supportsReasoning) add(stringResource(R.string.page_support_thinking_5b9e4c))
}
