package io.github.mangi.eta.ui.screens.characters

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaTextField
import io.github.mangi.eta.ui.state.CharacterLibraryStore
import io.github.mangi.eta.ui.design.components.etaMotionMs

@Composable
internal fun CharacterEditorScreen(
    id: String?,
    store: CharacterLibraryStore,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    var worldbookExpanded by rememberSaveable { mutableStateOf(false) }
    var worldbookEntry by rememberSaveable { mutableStateOf<Int?>(null) }
    val card = store.draft
    val pageTitle = stringResource(if (id == null) R.string.character_action_create else R.string.character_action_edit)
    val canSave = !store.busy && store.draftName.isNotBlank()

    EtaScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        modifier = Modifier.imePadding(),
    ) {
        if (card == null) {
            item {
                CharacterPageMessage(
                    stringResource(if (store.isLoadingEditor) R.string.character_editor_loading else R.string.character_editor_load_failed),
                )
            }
        } else {
            item(key = "name") { CharacterTextField(stringResource(R.string.character_field_name), store.draftName, store::updateName, !store.busy, singleLine = true) }
            item(key = "description-title") { CharacterSectionHeader(stringResource(R.string.character_section_description)) }
            item(key = "description") { CharacterTextField(stringResource(R.string.character_field_description_label), card.description, { value -> store.updateDraft { it.withEdits(description = value) } }, !store.busy, minLines = 5) }
            item(key = "greeting-title") { CharacterSectionHeader(stringResource(R.string.character_section_greetings)) }
            item(key = "greeting") { CharacterTextField(stringResource(R.string.character_greeting_default), card.firstMessage, { value -> store.updateDraft { it.withEdits(firstMessage = value) } }, !store.busy) }
            itemsIndexed(card.alternateGreetings, key = { index, _ -> "alternate-$index" }) { index, value ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = EtaDimens.pageHorizontalPadding, end = EtaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CharacterTextField(
                        label = stringResource(R.string.character_greeting_numbered, index + 2),
                        value = value,
                        onChange = { updated ->
                            store.updateDraft { it.withEdits(alternateGreetings = it.alternateGreetings.toMutableList().apply { this[index] = updated }) }
                        },
                        enabled = !store.busy,
                        minLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                    EtaIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.character_greeting_remove),
                        enabled = !store.busy,
                        onClick = {
                            store.updateDraft { it.withEdits(alternateGreetings = it.alternateGreetings.filterIndexed { i, _ -> i != index }) }
                        },
                    )
                }
            }
            item(key = "add-greeting") {
                val addGreetingText = stringResource(R.string.character_greeting_add_alternate)
                val onAddGreeting: () -> Unit = {
                    store.updateDraft { it.withEdits(alternateGreetings = it.alternateGreetings + "") }
                }
                // 整行描边按钮：之前是居中无框文字按钮，和上面的备用开场白输入框看着是两套控件。
                EtaButton(
                    text = addGreetingText,
                    onClick = onAddGreeting,
                    enabled = !store.busy,
                    variant = EtaButtonVariant.Outline,
                    fillWidth = true,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                )
            }
            item(key = "advanced") {
                val advancedTitle = stringResource(R.string.character_editor_advanced_title)
                val advancedSummary = stringResource(R.string.character_editor_advanced_summary)
                ExpandableSectionCard(
                    title = advancedTitle,
                    summary = advancedSummary,
                    expanded = advanced,
                    onToggle = { advanced = !advanced },
                )
            }
            item(key = "advanced-content") {
                AnimatedVisibility(
                    visible = advanced,
                    enter = expandVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeIn(tween(etaMotionMs(EtaMotion.normal))),
                    exit = shrinkVertically(tween(etaMotionMs(EtaMotion.normal))) + fadeOut(tween(etaMotionMs(EtaMotion.normal))),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        CharacterTextField(stringResource(R.string.character_field_personality), card.personality, { value -> store.updateDraft { it.withEdits(personality = value) } }, !store.busy)
                        CharacterTextField(stringResource(R.string.character_field_scenario), card.scenario, { value -> store.updateDraft { it.withEdits(scenario = value) } }, !store.busy)
                        CharacterTextField(stringResource(R.string.character_field_example_messages), card.exampleMessages, { value -> store.updateDraft { it.withEdits(exampleMessages = value) } }, !store.busy, minLines = 4)
                        CharacterSectionHeader(stringResource(R.string.character_section_prompts))
                        CharacterTextField(stringResource(R.string.character_field_system_prompt), card.systemPrompt, { value -> store.updateDraft { it.withEdits(systemPrompt = value) } }, !store.busy)
                        CharacterTextField(stringResource(R.string.character_field_post_history_instructions), card.postHistoryInstructions, { value -> store.updateDraft { it.withEdits(postHistoryInstructions = value) } }, !store.busy)
                        CharacterSectionHeader(stringResource(R.string.character_section_credits))
                        CharacterTextField(stringResource(R.string.character_field_creator_notes), card.creatorNotes, { value -> store.updateDraft { it.withEdits(creatorNotes = value) } }, !store.busy)
                        CharacterTextField(stringResource(R.string.character_field_tags), card.tags.joinToString("\n"), { value -> store.updateDraft { it.withEdits(tags = value.lines()) } }, !store.busy)
                        CharacterTextField(stringResource(R.string.character_field_creator), card.creator, { value -> store.updateDraft { it.withEdits(creator = value) } }, !store.busy, singleLine = true)
                        CharacterTextField(stringResource(R.string.character_field_version), card.version, { value -> store.updateDraft { it.withEdits(version = value) } }, !store.busy, singleLine = true)
                        CharacterWorldbookSection(
                            store = store,
                            expanded = worldbookExpanded,
                            expandedEntry = worldbookEntry,
                            onToggleExpanded = { worldbookExpanded = !worldbookExpanded },
                            onExpandEntry = { worldbookEntry = it },
                        )
                        CharacterPageMessage(stringResource(R.string.character_editor_compatibility_note))
                    }
                }
            }
            item(key = "save") {
                EtaButton(
                    text = stringResource(R.string.character_action_save),
                    onClick = { store.saveEditor(onSaved) },
                    enabled = canSave,
                    loading = store.busy,
                    loadingText = stringResource(R.string.character_editor_processing),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                )
            }
        }
    }
}

@Composable
internal fun CharacterTextField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    singleLine: Boolean = false,
    minLines: Int = 2,
    modifier: Modifier = Modifier,
) {
    val fieldState = rememberDraftTextFieldState(value, onChange)
    val minHeight = when {
        singleLine -> EtaDimens.touchTarget
        minLines >= 10 -> EtaDimens.textAreaMaxHeight
        minLines >= 5 -> EtaDimens.textAreaMinHeight + EtaSpacing.l
        else -> EtaDimens.textAreaMinHeight
    }
    EtaField(
        label = label,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
    ) {
    if (singleLine) {
        EtaTextField(
            state = fieldState,
            label = label,
            enabled = enabled,
            minHeight = minHeight,
        )
    } else {
        EtaTextArea(
            state = fieldState,
            label = "",
            enabled = enabled,
            minHeight = minHeight,
        )
    }
}
}

@Composable
internal fun CharacterSectionHeader(text: String) {
    EtaSectionHeader(text)
}

@Composable
internal fun CharacterFieldGroupLabel(text: String) {
    EtaText(
        text = text,
        style = Eta.typography.caption1Strong,
        color = Eta.colors.mutedForeground,
        modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.xs),
    )
}

@Composable
internal fun ExpandableSectionCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    EtaCard(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m)) {
        EtaInfoItem(
            title = title,
            summary = summary,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            },
            endActions = {
                EtaIcon(
                    icon = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    tint = Eta.colors.mutedForeground,
                    size = EtaDimens.iconSmall,
                )
            },
        )
    }
}
