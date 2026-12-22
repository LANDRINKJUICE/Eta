package io.github.mangi.eta.ui.screens.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaContentScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.markdown.LazyStaticMarkdown
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.model.AgentMemoryAction
import io.github.mangi.eta.ui.model.AgentMemoryUiState
import java.text.NumberFormat

private enum class MemoryViewMode { Preview, Edit }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentMemoryScreen(
    state: AgentMemoryUiState,
    onAction: (AgentMemoryAction) -> Unit,
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var retainedNotice by remember { mutableStateOf(state.notice) }
    LaunchedEffect(state.notice) { retainedNotice = state.notice }
    var mode by rememberSaveable {
        mutableStateOf(
            if (!state.isLoading && state.savedContent.isBlank()) MemoryViewMode.Edit else MemoryViewMode.Preview,
        )
    }
    var initialModeResolved by rememberSaveable { mutableStateOf(!state.isLoading) }
    LaunchedEffect(state.isLoading) {
        if (!state.isLoading && !initialModeResolved) {
            initialModeResolved = true
            mode = if (state.savedContent.isBlank()) MemoryViewMode.Edit else MemoryViewMode.Preview
        }
    }
    val currentMode = mode
    val imeVisible = WindowInsets.isImeVisible
    val canClear = !state.isLoading && !state.isSaving && state.draft.isNotEmpty()

    EtaContentScaffoldPage(
        title = stringResource(R.string.ui_memory_b55ff5),
        onBack = { onAction(AgentMemoryAction.NavigateBack) },
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Delete,
                contentDescription = stringResource(R.string.ui_clear_all_memory_a43bd3),
                enabled = canClear,
                onClick = { showClearDialog = true },
            )
        },
        overlay = {
            EtaConfirmDialog(
                show = showClearDialog,
                title = stringResource(R.string.ui_clear_all_memory_a43bd3),
                description = stringResource(R.string.ui_the_entire_contents_of_memory_md_will_be_deleted_and_83a8ac),
                confirmText = stringResource(R.string.memory_clear),
                confirmEnabled = !state.isSaving,
                confirmLoading = state.isSaving,
                destructive = true,
                onConfirm = {
                    showClearDialog = false
                    onAction(AgentMemoryAction.Clear)
                },
                onDismiss = { showClearDialog = false },
            )

            val activeNotice = state.notice ?: retainedNotice
            EtaNoticeDialog(
                show = state.notice != null,
                title = stringResource(R.string.ui_memory_b55ff5),
                description = activeNotice,
                confirmText = stringResource(R.string.ui_knew_cb63c6),
                confirmVariant = EtaButtonVariant.Secondary,
                onConfirm = { onAction(AgentMemoryAction.DismissNotice) },
                onDismiss = { onAction(AgentMemoryAction.DismissNotice) },
            )
        },
    ) {
        AnimatedVisibility(
            visible = !imeVisible,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            MemorySettingsGroup(state = state, onAction = onAction)
        }
        MemoryDocumentCard(
            state = state,
            mode = currentMode,
            onModeChange = { mode = it },
            onDraftChange = { onAction(AgentMemoryAction.DraftChanged(it)) },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = EtaDimens.pageHorizontalPadding),
        )
        MemorySaveBar(
            state = state,
            onDiscard = { onAction(AgentMemoryAction.DraftChanged(state.savedContent)) },
            onSave = { onAction(AgentMemoryAction.Save) },
        )
        Spacer(Modifier.height(EtaSpacing.m))
    }
}

@Composable
private fun MemorySettingsGroup(
    state: AgentMemoryUiState,
    onAction: (AgentMemoryAction) -> Unit,
) {
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
    ) {
        EtaSwitchItem(
            title = stringResource(R.string.ui_enable_memory_4b69b7),
            summary = stringResource(R.string.ui_after_closing_no_memory_will_be_injected_and_the_mod_db3d23),
            checked = state.enabled,
            enabled = !state.isLoading,
            onCheckedChange = { onAction(AgentMemoryAction.ToggleEnabled(it)) },
        )
        EtaInfoItem(
            title = stringResource(R.string.ui_core_memory_injection_budget_48b5d5),
            summary = stringResource(R.string.memory_budget_summary, formatNumber(state.coreBudgetChars)),
        )
    }
}

@Composable
private fun MemoryDocumentCard(
    state: AgentMemoryUiState,
    mode: MemoryViewMode,
    onModeChange: (MemoryViewMode) -> Unit,
    onDraftChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val overLimit = state.draftBytes > state.maxBytes
    EtaCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIcon(
                icon = Icons.AutoMirrored.Rounded.Notes,
                tint = Eta.colors.brandForeground,
                size = EtaDimens.iconSmall,
            )
            Spacer(Modifier.width(EtaSpacing.s))
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = "MEMORY.md",
                    style = Eta.typography.body1Strong,
                )
                EtaText(
                    text = "${formatBytes(state.draftBytes)} / ${formatBytes(state.maxBytes)}",
                    style = Eta.typography.caption1,
                    color = if (overLimit) Eta.colors.destructive else Eta.colors.mutedForeground,
                )
            }
            MemoryModeSwitch(mode = mode, enabled = !state.isLoading, onModeChange = onModeChange)
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                state.isLoading -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
                else -> Crossfade(targetState = mode, label = "memory_mode") { current ->
                    when (current) {
                        MemoryViewMode.Preview -> MemoryPreview(
                            content = state.draft,
                            onStartEditing = { onModeChange(MemoryViewMode.Edit) },
                        )
                        MemoryViewMode.Edit -> MemoryEditor(
                            value = state.draft,
                            enabled = !state.isSaving,
                            onValueChange = onDraftChange,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryPreview(content: String, onStartEditing: () -> Unit) {
    if (content.isBlank()) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val pressScale = rememberEtaPressScale(pressed)
        val pressedColor = rememberEtaPressedColor(
            pressed = pressed,
            resting = Color.Transparent,
            pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onStartEditing,
                )
                .background(pressedColor),
        ) {
            Box(modifier = Modifier.graphicsLayer { scaleX = pressScale; scaleY = pressScale }) {
                EtaEmptyState(
                    icon = Icons.AutoMirrored.Rounded.Notes,
                    title = stringResource(R.string.memory_empty_title),
                    description = stringResource(R.string.ui_core_memory_user_name_long_term_preferences_aa6ff9),
                )
            }
        }
        return
    }
    LazyStaticMarkdown(
        content = content,
        tone = MarkdownTone.Answer,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = EtaSpacing.l,
            vertical = EtaSpacing.m,
        ),
        overscrollEffect = null,
    )
}

@Composable
private fun MemoryEditor(
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    EtaTextArea(
        state = rememberDraftTextFieldState(value, onValueChange),
        label = stringResource(R.string.ui_core_memory_user_name_long_term_preferences_aa6ff9),
        enabled = enabled,
        focusRequester = focusRequester,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun MemoryModeSwitch(
    mode: MemoryViewMode,
    enabled: Boolean,
    onModeChange: (MemoryViewMode) -> Unit,
) {
    val previewLabel = stringResource(R.string.memory_mode_preview)
    val editLabel = stringResource(R.string.memory_mode_edit)
    val tabs = remember(previewLabel, editLabel) { listOf(previewLabel, editLabel) }
    EtaTabs(
        tabs = tabs,
        selectedIndex = mode.ordinal,
        enabled = enabled,
        onSelect = { index ->
            onModeChange(MemoryViewMode.entries[index])
        },
        modifier = Modifier.width(EtaDimens.segmentedControlWidth),
    )
}

@Composable
private fun MemorySaveBar(
    state: AgentMemoryUiState,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    val overLimit = state.draftBytes > state.maxBytes
    AnimatedVisibility(
        visible = !state.isLoading && (state.hasUnsavedChanges || state.isSaving),
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                .padding(top = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m),
        ) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(EtaSpacing.sm)
                        .background(
                            if (overLimit) Eta.colors.destructive else Eta.colors.brandCompound,
                            EtaShapes.full,
                        ),
                )
                Spacer(Modifier.width(EtaSpacing.s))
                EtaText(
                    text = stringResource(
                        if (overLimit) R.string.memory_over_limit else R.string.memory_unsaved_changes,
                    ),
                    style = Eta.typography.caption1,
                    color = if (overLimit) Eta.colors.destructive else Eta.colors.mutedForeground,
                    maxLines = 2,
                )
            }
            EtaTextButton(
                text = stringResource(R.string.memory_discard),
                enabled = !state.isSaving,
                onClick = onDiscard,
            )
            EtaButton(
                text = stringResource(R.string.memory_save),
                enabled = state.canSave,
                loading = state.isSaving,
                loadingText = stringResource(R.string.memory_saving),
                onClick = onSave,
            )
        }
    }
}

private fun formatBytes(bytes: Int): String = when {
    bytes < 1_024 -> "$bytes B"
    bytes < 1_024 * 1_024 -> "%.1f KiB".format(bytes / 1_024.0)
    bytes % (1_024 * 1_024) == 0 -> "${bytes / (1_024 * 1_024)} MiB"
    else -> "%.2f MiB".format(bytes / (1_024.0 * 1_024.0))
}

private fun formatNumber(value: Int): String = NumberFormat.getIntegerInstance().format(value)
