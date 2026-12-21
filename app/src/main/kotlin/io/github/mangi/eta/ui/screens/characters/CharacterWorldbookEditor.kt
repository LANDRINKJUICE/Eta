package io.github.mangi.eta.ui.screens.characters

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.roleplay.CharacterBookEntryDraft
import io.github.mangi.eta.agent.roleplay.CharacterWorldbook
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaSwitchIndicator
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.state.CharacterLibraryStore
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale

@Composable
private fun CharacterWorldbookEntryEditor(
    entry: CharacterBookEntryDraft,
    enabled: Boolean,
    unsupported: List<String>,
    onChange: (CharacterBookEntryDraft) -> Unit,
    onDelete: () -> Unit,
) {
    if (unsupported.isNotEmpty()) {
        val semicolonSep = stringResource(R.string.character_list_separator_semicolon)
        EtaText(
            text = stringResource(R.string.character_worldbook_entry_unsupported_notice, unsupported.joinToString(semicolonSep)),
            style = Eta.typography.body1,
            modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
            color = Eta.colors.mutedForeground,
        )
    }
    val contentLabel = stringResource(R.string.character_worldbook_field_content)
    CharacterFieldGroupLabel(contentLabel)
    CharacterTextField(stringResource(R.string.character_worldbook_entry_title_label), entry.name, { onChange(entry.copy(name = it)) }, enabled, singleLine = true)
    CharacterTextField(contentLabel, entry.content, { onChange(entry.copy(content = it)) }, enabled, minLines = 4)
    CharacterFieldGroupLabel(stringResource(R.string.character_worldbook_group_trigger))
    CharacterTextField(stringResource(R.string.character_worldbook_primary_keys_label), entry.keys.joinToString("\n"), { onChange(entry.copy(keys = it.lines())) }, enabled)
    CharacterTextField(stringResource(R.string.character_worldbook_secondary_keys_label), entry.secondaryKeys.joinToString("\n"), { onChange(entry.copy(secondaryKeys = it.lines())) }, enabled)
    EtaSwitchItem(
        title = stringResource(R.string.character_worldbook_selective_title),
        checked = entry.selective,
        enabled = enabled,
        onCheckedChange = { onChange(entry.copy(selective = it)) },
    )
    CharacterFieldGroupLabel(stringResource(R.string.character_worldbook_group_insertion))
    EtaSwitchItem(
        title = stringResource(R.string.character_worldbook_constant_title),
        checked = entry.constant,
        enabled = enabled,
        onCheckedChange = { onChange(entry.copy(constant = it)) },
    )
    EtaSwitchItem(
        title = stringResource(R.string.character_worldbook_before_char_title),
        summary = stringResource(R.string.character_worldbook_before_char_summary),
        checked = entry.position == "before_char",
        enabled = enabled,
        onCheckedChange = { onChange(entry.copy(position = if (it) "before_char" else "after_char")) },
    )
    CharacterTextField(stringResource(R.string.character_worldbook_insertion_order_label), entry.insertionOrder.toString(), { value ->
        value.toIntOrNull()?.takeIf { it >= 0 }?.let { onChange(entry.copy(insertionOrder = it)) }
    }, enabled, singleLine = true)
    EtaButton(
        text = stringResource(R.string.character_worldbook_remove_entry),
        enabled = enabled,
        variant = EtaButtonVariant.Destructive,
        fillWidth = true,
        onClick = onDelete,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
    )
}

private fun optionalNonNegativeInt(value: String, onValue: (Int?) -> Unit) {
    if (value.isBlank()) onValue(null)
    else value.toIntOrNull()?.takeIf { it >= 0 }?.let(onValue)
}

@Composable
internal fun CharacterWorldbookSection(
    store: CharacterLibraryStore,
    expanded: Boolean,
    expandedEntry: Int?,
    onToggleExpanded: () -> Unit,
    onExpandEntry: (Int?) -> Unit,
) {
    val card = store.draft ?: return
    val book = remember(card) { card.worldbookDraft() }
    val enabled = !store.busy
    var pendingDeleteIndex by remember(card) { mutableStateOf<Int?>(null) }
    var retainedDeleteIndex by remember(card) { mutableStateOf<Int?>(null) }
    val activeDeleteIndex = pendingDeleteIndex ?: retainedDeleteIndex
    pendingDeleteIndex?.let { retainedDeleteIndex = it }
    CharacterSectionHeader(stringResource(R.string.character_worldbook_section))
    val countText = pluralStringResource(R.plurals.character_worldbook_entry_count, book.entries.size, book.entries.size)
    val toggleText = stringResource(if (expanded) R.string.character_worldbook_collapse else R.string.character_worldbook_expand_edit)
    ExpandableSectionCard(
        title = stringResource(R.string.character_worldbook_embedded),
        summary = stringResource(R.string.character_worldbook_summary_format, countText, toggleText),
        expanded = expanded,
        onToggle = onToggleExpanded,
    )
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeIn(tween(etaMotionMs(EtaMotion.normal))),
        exit = shrinkVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeOut(tween(etaMotionMs(EtaMotion.normal))),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            CharacterTextField(stringResource(R.string.character_worldbook_name_label), book.name, { value -> store.updateWorldbook { it.copy(name = value) } }, enabled, singleLine = true)
            CharacterTextField(stringResource(R.string.character_worldbook_scan_depth_label), book.scanDepth?.toString().orEmpty(), { value ->
                optionalNonNegativeInt(value) { number -> store.updateWorldbook { it.copy(scanDepth = number) } }
            }, enabled, singleLine = true)
            CharacterTextField(stringResource(R.string.character_worldbook_token_budget_label), book.tokenBudget?.toString().orEmpty(), { value ->
                optionalNonNegativeInt(value) { number -> store.updateWorldbook { it.copy(tokenBudget = number) } }
            }, enabled, singleLine = true)
            EtaCard(modifier = Modifier.padding(horizontal = CharacterCardPadding).padding(bottom = EtaSpacing.m)) {
                EtaSwitchItem(
                    title = stringResource(R.string.character_worldbook_recursive_title),
                    summary = stringResource(R.string.character_worldbook_recursive_summary),
                    checked = book.recursiveScanning == true,
                    enabled = enabled,
                    onCheckedChange = { value -> store.updateWorldbook { it.copy(recursiveScanning = value) } },
                )
            }
            CharacterSectionHeader(stringResource(R.string.character_worldbook_entries_section))
            val unsupported = remember(card) {
                CharacterWorldbook.unsupportedEntries(card).associate { it.index to it.reasons }
            }
            book.entries.forEachIndexed { index, entry ->
                key(index) {
                    val semicolonSep = stringResource(R.string.character_list_separator_semicolon)
                    val commaSep = stringResource(R.string.character_list_separator_comma)
                    val entryTitle = entry.name.take(120).ifBlank { stringResource(R.string.character_worldbook_entry_default_title, index + 1) }
                    val entrySummary = when {
                        !entry.enabled -> stringResource(R.string.character_worldbook_entry_disabled)
                        !unsupported[index].isNullOrEmpty() -> stringResource(
                            R.string.character_worldbook_entry_skipped,
                            unsupported[index].orEmpty().joinToString(semicolonSep),
                        )
                        entry.constant -> stringResource(R.string.character_worldbook_entry_always_in_context)
                        else -> entry.keys.take(4).joinToString(commaSep).take(160)
                            .ifBlank { stringResource(R.string.character_worldbook_entry_no_keys) }
                    }
                    val onToggleEntry: (Boolean) -> Unit = { value ->
                        store.updateWorldbook { current ->
                            current.copy(entries = current.entries.toMutableList().apply { this[index] = entry.copy(enabled = value) })
                        }
                    }
                    EtaCard(modifier = Modifier.padding(horizontal = CharacterCardPadding).padding(bottom = EtaSpacing.m)) {
                        EtaNavItem(
                            title = entryTitle,
                            summary = entrySummary,
                            onClick = { onExpandEntry(if (expandedEntry == index) null else index) },
                            endActions = {
                                val switchInteraction = remember { MutableInteractionSource() }
                                val switchPressed by switchInteraction.collectIsPressedAsState()
                                val switchScale = rememberEtaPressScale(switchPressed, enabled)
                                Box(
                                    modifier = Modifier
                                        .toggleable(
                                            value = entry.enabled,
                                            interactionSource = switchInteraction,
                                            indication = null,
                                            enabled = enabled,
                                            role = Role.Switch,
                                            onValueChange = onToggleEntry,
                                        )
                                        .heightIn(min = EtaDimens.touchTarget),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = switchScale
                                            scaleY = switchScale
                                        },
                                    ) {
                                        EtaSwitchIndicator(checked = entry.enabled, enabled = enabled)
                                    }
                                }
                            },
                        )
                        AnimatedVisibility(
                            visible = expandedEntry == index,
                            enter = expandVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeIn(tween(etaMotionMs(EtaMotion.normal))),
                            exit = shrinkVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeOut(tween(etaMotionMs(EtaMotion.normal))),
                        ) {
                            CharacterWorldbookEntryEditor(
                                entry = entry,
                                enabled = enabled,
                                unsupported = unsupported[index].orEmpty(),
                                onChange = { updated ->
                                    store.updateWorldbook { current ->
                                        current.copy(entries = current.entries.toMutableList().apply { this[index] = updated })
                                    }
                                },
                                onDelete = { pendingDeleteIndex = index },
                            )
                        }
                    }
                }
            }
            EtaButton(
                text = stringResource(R.string.character_worldbook_add_entry),
                onClick = {
                    val newIndex = book.entries.size
                    store.updateWorldbook { it.copy(entries = it.entries + CharacterBookEntryDraft()) }
                    onExpandEntry(newIndex)
                },
                enabled = enabled,
                variant = EtaButtonVariant.Outline,
                fillWidth = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CharacterCardPadding)
                    .padding(bottom = EtaSpacing.m),
            )
        }
    }
    EtaConfirmDialog(
        show = pendingDeleteIndex != null,
        title = stringResource(R.string.character_worldbook_remove_entry),
        description = activeDeleteIndex?.let { idx ->
            book.entries.getOrNull(idx)?.name?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.character_worldbook_entry_default_title, idx + 1)
        },
        confirmText = stringResource(R.string.action_delete),
        destructive = true,
        onConfirm = {
            val index = activeDeleteIndex
            pendingDeleteIndex = null
            if (index != null) {
                onExpandEntry(null)
                store.updateWorldbook { current ->
                    current.copy(entries = current.entries.filterIndexed { i, _ -> i != index })
                }
            }
        },
        onDismiss = { pendingDeleteIndex = null },
        onDismissFinished = { if (pendingDeleteIndex == null) retainedDeleteIndex = null },
    )
}
