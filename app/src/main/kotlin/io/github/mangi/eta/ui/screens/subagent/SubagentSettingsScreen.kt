package io.github.mangi.eta.ui.screens.subagent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.JoinLeft
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.subagent.SubagentProfile
import io.github.mangi.eta.agent.subagent.SubagentProfileCatalog
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.SubagentSettings
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBottomSheet
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaModelPickerSheet
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class CustomSubagentDraft(
    val originalName: String? = null,
    name: String = "",
    description: String = "",
    whenToUse: String = "",
    toolsText: String = "",
    val disallowedTools: List<String> = emptyList(),
    val overrideBuiltin: Boolean = false,
    prompt: String = "",
) {
    val name = TextFieldState(name)
    val description = TextFieldState(description)
    val whenToUse = TextFieldState(whenToUse)
    val toolsText = TextFieldState(toolsText)
    val prompt = TextFieldState(prompt)
}

@Composable
internal fun SubagentSettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val agentPrefs = remember { Prefs.localAgentPreferences() }
    val defaultEnabled = Prefs.Keys.BOOLEAN_DEFAULTS.getValue(Prefs.Keys.AGENT_SUBAGENT_ENABLED)
    var subagentEnabled by remember(agentPrefs) {
        mutableStateOf(agentPrefs?.getBoolean(Prefs.Keys.AGENT_SUBAGENT_ENABLED, defaultEnabled) ?: defaultEnabled)
    }

    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val subagentSettings by RuntimeConfigRepository.subagentSettingsFlow().collectAsStateWithLifecycle(initialValue = SubagentSettings())

    var customProfiles by remember { mutableStateOf<List<SubagentProfile>>(emptyList()) }
    fun reloadCustomProfiles() {
        scope.launch {
            customProfiles = withContext(Dispatchers.IO) {
                SubagentProfileCatalog.listCustom()
            }
        }
    }
    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
        reloadCustomProfiles()
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedSecondary = remember(providers, subagentSettings.modelId) {
        subagentSettings.modelId?.takeIf { it.isNotBlank() }?.let { id ->
            providers.enabledModel(id)
        }
    }
    val primaryModelName = pickerState.selectedModel?.displayName
    val secondarySummary = when {
        resolvedSecondary != null -> {
            val providerDisplayName = BuiltinProviders.defaultNameRes(
                resolvedSecondary.provider.id,
                resolvedSecondary.provider.name,
            )?.let { stringResource(it) } ?: resolvedSecondary.provider.name
            "$providerDisplayName / ${resolvedSecondary.model.displayName}"
        }
        !primaryModelName.isNullOrBlank() -> stringResource(R.string.subagent_settings_follow_primary_named, primaryModelName)
        else -> stringResource(R.string.subagent_settings_follow_primary)
    }

    val effectiveCapabilities = remember(providers, resolvedSecondary, primaryProviderId, primaryModelId) {
        val target = resolvedSecondary ?: providers.enabledModel(primaryModelId)
        target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        val efforts = effectiveCapabilities?.selectableEfforts.orEmpty()
        listOf<ReasoningEffort?>(null) + efforts
    }
    val followDefaultEffortLabel = stringResource(R.string.subagent_settings_reasoning_follow_default)
    val autoEffortLabel = stringResource(R.string.subagent_i18n_reasoning_auto)
    val effortLabels = remember(effortOptions, followDefaultEffortLabel, autoEffortLabel) {
        effortOptions.map { effort ->
            when (effort) {
                null -> followDefaultEffortLabel
                ReasoningEffort.DEFAULT -> autoEffortLabel
                else -> effort.displayName
            }
        }
    }
    val selectedEffortIndex = remember(effortOptions, subagentSettings.reasoningEffort) {
        val current = subagentSettings.resolvedReasoningEffort
        effortOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    var showModelSheet by remember { mutableStateOf(false) }
    var inspectedProfile by remember { mutableStateOf<SubagentProfile?>(null) }
    var retainedProfile by remember { mutableStateOf<SubagentProfile?>(null) }
    var editorDraft by remember { mutableStateOf<CustomSubagentDraft?>(null) }
    var retainedDraft by remember { mutableStateOf<CustomSubagentDraft?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var deleteTargetProfile by remember { mutableStateOf<SubagentProfile?>(null) }
    var retainedDeleteTarget by remember { mutableStateOf<SubagentProfile?>(null) }
    LaunchedEffect(inspectedProfile) { retainedProfile = inspectedProfile }
    // 关闭后保留最后一份草稿给退出动画画，草稿清空交给 EtaDialog 退出完成后的 onDismissFinished。
    LaunchedEffect(editorDraft) { if (editorDraft != null) retainedDraft = editorDraft }
    LaunchedEffect(deleteTargetProfile) { retainedDeleteTarget = deleteTargetProfile }

    val onToggleSubagent: (Boolean) -> Unit = { checked ->
        val targetPrefs = agentPrefs
        if (targetPrefs != null && targetPrefs.edit().putBoolean(Prefs.Keys.AGENT_SUBAGENT_ENABLED, checked).commit()) {
            subagentEnabled = checked
            Prefs.reconcileAgentPreferences(EtaApp.serviceInstance)
            scope.launch {
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
            }
        }
    }
    val onSelectModel: (String?) -> Unit = { modelId ->
        showModelSheet = false
        val target = (modelId?.takeIf { it.isNotBlank() }?.let { providers.enabledModel(it) })
            ?: providers.enabledModel(primaryModelId)
        val newCapabilities = target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val currentEffort = subagentSettings.resolvedReasoningEffort
        val compatibleEffort = if (
            currentEffort != null &&
            newCapabilities?.selectableEfforts?.contains(currentEffort) == true
        ) {
            currentEffort.wireValue
        } else {
            null
        }
        scope.launch {
            RuntimeConfigRepository.setSubagentSettings(
                subagentSettings.copy(
                    modelId = modelId,
                    reasoningEffort = compatibleEffort,
                ),
            )
        }
    }
    val onEffortChange: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        scope.launch {
            RuntimeConfigRepository.setSubagentSettings(
                subagentSettings.copy(reasoningEffort = chosen?.wireValue),
            )
        }
    }
    val onStartEditProfile: (SubagentProfile) -> Unit = { profile ->
        val toolsText = profile.explicitTools
            ?.takeUnless { it == setOf("*") }
            ?.joinToString(", ")
            .orEmpty()
        inspectedProfile = null
        editorError = null
        editorDraft = CustomSubagentDraft(
            originalName = profile.name,
            name = profile.name,
            description = profile.summary,
            whenToUse = profile.whenToUse.takeUnless { it == profile.summary }.orEmpty(),
            toolsText = toolsText,
            disallowedTools = profile.disallowedTools.toList(),
            overrideBuiltin = profile.override,
            prompt = profile.roleInstruction,
        )
    }
    val onRequestDeleteProfile: (SubagentProfile) -> Unit = { profile ->
        inspectedProfile = null
        deleteTargetProfile = profile
    }
    val onConfirmDeleteProfile: (SubagentProfile) -> Unit = { profile ->
        deleteTargetProfile = null
        scope.launch {
            withContext(Dispatchers.IO) {
                SubagentProfileCatalog.deleteCustomProfile(profile.name)
            }
            reloadCustomProfiles()
        }
    }
    val onSaveDraft: (CustomSubagentDraft) -> Unit = { activeDraft ->
        val name = activeDraft.name.text.toString()
        val description = activeDraft.description.text.toString()
        val whenToUse = activeDraft.whenToUse.text.toString()
        val prompt = activeDraft.prompt.text.toString()
        val tools = activeDraft.toolsText.text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val normalizedNewName = name.trim().lowercase()
                    val oldName = activeDraft.originalName
                    if (
                        normalizedNewName != oldName &&
                        SubagentProfileCatalog.existsCustomProfile(normalizedNewName)
                    ) {
                        throw IllegalArgumentException(
                            resources.getString(R.string.subagent_settings_name_exists, normalizedNewName),
                        )
                    }
                    val saved = SubagentProfileCatalog.saveCustomProfile(
                        name = name,
                        description = description,
                        whenToUse = whenToUse,
                        tools = tools,
                        disallowedTools = activeDraft.disallowedTools,
                        overrideBuiltin = activeDraft.overrideBuiltin,
                        prompt = prompt,
                    )
                    if (oldName != null && oldName != saved.name) {
                        SubagentProfileCatalog.deleteCustomProfile(oldName)
                    }
                    saved
                }
            }
            result.fold(
                onSuccess = {
                    editorDraft = null
                    editorError = null
                    reloadCustomProfiles()
                },
                onFailure = { error ->
                    editorError = error.message ?: resources.getString(R.string.subagent_settings_save_failed)
                },
            )
        }
    }

    val followPrimaryTitle = stringResource(R.string.subagent_settings_follow_primary)
    val followPrimarySubtitle = primaryModelName?.let {
        stringResource(R.string.subagent_settings_follow_primary_current, it)
    } ?: stringResource(R.string.subagent_settings_follow_primary_hint)

    EtaScaffoldPage(
        title = stringResource(R.string.ui_misc_route_subagents),
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.subagent_settings_create),
                onClick = {
                    editorError = null
                    editorDraft = CustomSubagentDraft()
                },
            )
        },
        overlay = {
            EtaModelPickerSheet(
                show = showModelSheet,
                title = stringResource(R.string.subagent_settings_model),
                pickerState = pickerState,
                selectedModelId = resolvedSecondary?.model?.id,
                followTitle = followPrimaryTitle,
                followSubtitle = followPrimarySubtitle,
                onSelectModel = onSelectModel,
                onDismiss = { showModelSheet = false },
            )

            val currentProfile = inspectedProfile ?: retainedProfile
            EtaBottomSheet(
                show = inspectedProfile != null,
                title = currentProfile?.name.orEmpty(),
                onDismissRequest = { inspectedProfile = null },
            ) {
                if (currentProfile != null) {
                    SubagentProfileDetailContent(
                        profile = currentProfile,
                        onEdit = if (!currentProfile.builtin) {
                            { onStartEditProfile(currentProfile) }
                        } else {
                            null
                        },
                        onDelete = if (!currentProfile.builtin) {
                            { onRequestDeleteProfile(currentProfile) }
                        } else {
                            null
                        },
                    )
                }
            }

            val activeDraft = editorDraft ?: retainedDraft
            if (activeDraft != null) {
                EtaDialog(
                    onDismissRequest = { editorDraft = null },
                    show = editorDraft != null,
                    onDismissFinished = { if (editorDraft == null) retainedDraft = null },
                ) {
                    EtaText(
                        text = stringResource(
                            if (activeDraft.originalName != null) {
                                R.string.subagent_settings_edit
                            } else {
                                R.string.subagent_settings_create
                            },
                        ),
                        style = Eta.typography.subtitle1,
                        modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = EtaDimens.selectMaxHeight)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = EtaSpacing.l),
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
                    ) {
                        val nameLabel = stringResource(R.string.subagent_settings_field_name)
                        val descriptionLabel = stringResource(R.string.subagent_settings_field_description)
                        val whenToUseLabel = stringResource(R.string.subagent_settings_field_when_to_use)
                        val toolsLabel = stringResource(R.string.subagent_settings_field_tools)
                        val promptLabel = stringResource(R.string.subagent_settings_field_prompt)
                        EtaField(label = nameLabel) {
                            EtaInputField(state = activeDraft.name, label = nameLabel)
                        }
                        EtaField(label = descriptionLabel) {
                            EtaInputField(state = activeDraft.description, label = descriptionLabel)
                        }
                        EtaField(label = whenToUseLabel) {
                            EtaInputField(state = activeDraft.whenToUse, label = whenToUseLabel)
                        }
                        EtaField(label = toolsLabel) {
                            EtaInputField(state = activeDraft.toolsText, label = toolsLabel)
                        }
                        EtaField(label = promptLabel) {
                            EtaTextArea(state = activeDraft.prompt, label = "")
                        }
                        editorError?.let { err ->
                            EtaText(
                                text = err,
                                style = Eta.typography.caption1,
                                color = Eta.colors.destructive,
                            )
                        }
                    }
                    DialogFooter(
                        confirmText = stringResource(R.string.action_save),
                        onCancel = { editorDraft = null },
                        onConfirm = { editorDraft?.let(onSaveDraft) },
                    )
                }
            }

            val pendingDelete = deleteTargetProfile ?: retainedDeleteTarget
            EtaConfirmDialog(
                show = deleteTargetProfile != null,
                title = stringResource(R.string.subagent_settings_delete_title),
                description = pendingDelete?.let {
                    stringResource(R.string.subagent_settings_delete_confirm, it.name)
                },
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                onConfirm = { deleteTargetProfile?.let(onConfirmDeleteProfile) },
                onDismiss = { deleteTargetProfile = null },
            )
        },
    ) {
        item(key = "config_group") {
            EtaSectionHeader(text = stringResource(R.string.subagent_settings_group_general))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaSpacing.m)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaSwitchItem(
                    title = stringResource(R.string.subagent_settings_enable),
                    checked = subagentEnabled,
                    enabled = agentPrefs != null,
                    onCheckedChange = onToggleSubagent,
                )
                EtaNavItem(
                    title = stringResource(R.string.subagent_settings_model),
                    summary = secondarySummary,
                    enabled = subagentEnabled,
                    onClick = { showModelSheet = true },
                )
                if (effortOptions.size > 1) {
                    EtaDropdownItem(
                        title = stringResource(R.string.subagent_settings_reasoning),
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        enabled = subagentEnabled,
                        onSelectedIndexChange = onEffortChange,
                    )
                }
            }
        }

        item(key = "builtin_group") {
            EtaSectionHeader(text = stringResource(R.string.subagent_settings_group_builtin))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaSpacing.m)
                    .padding(bottom = EtaSpacing.m),
            ) {
                SubagentProfile.BUILTIN_PROFILES.forEach { profile ->
                    EtaNavItem(
                        title = profile.name,
                        summary = profile.summaryRes?.let { stringResource(it) } ?: profile.summary,
                        onClick = { inspectedProfile = profile },
                    )
                }
            }
        }

        item(key = "custom_group") {
            EtaSectionHeader(text = stringResource(R.string.subagent_settings_group_custom))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaSpacing.m)
                    .padding(bottom = EtaSpacing.m),
            ) {
                if (customProfiles.isEmpty()) {
                    EtaEmptyState(
                        title = stringResource(R.string.subagent_settings_empty_title),
                        description = stringResource(R.string.subagent_settings_empty_summary),
                        icon = Icons.Rounded.JoinLeft,
                        action = {
                            EtaTextButton(
                                text = stringResource(R.string.subagent_settings_create),
                                onClick = {
                                    editorError = null
                                    editorDraft = CustomSubagentDraft()
                                },
                            )
                        },
                    )
                } else {
                    customProfiles.forEach { profile ->
                        EtaNavItem(
                            title = profile.name,
                            summary = profile.summaryRes?.let { stringResource(it) } ?: profile.summary,
                            onClick = { inspectedProfile = profile },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DialogFooter(
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        EtaButton(
            text = stringResource(R.string.action_cancel),
            onClick = onCancel,
            variant = EtaButtonVariant.Secondary,
            modifier = Modifier.weight(1f),
        )
        EtaButton(
            text = confirmText,
            onClick = onConfirm,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubagentProfileDetailContent(
    profile: SubagentProfile,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = EtaDimens.selectMaxHeight)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = EtaSpacing.l)
            .padding(bottom = EtaSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
    ) {
        EtaText(
            text = profile.summaryRes?.let { stringResource(it) } ?: profile.summary,
            style = Eta.typography.body1Strong,
        )
        EtaText(
            text = if (profile.builtin) profile.whenToUse else profile.roleInstruction,
            style = Eta.typography.body1,
            color = Eta.colors.mutedForeground,
        )
        Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.s)) {
            EtaText(
                text = stringResource(R.string.subagent_settings_tools_label),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            ) {
                profile.toolHighlights.forEach { toolName ->
                    EtaBadge(text = toolName)
                }
            }
        }
        if (onEdit != null || onDelete != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = EtaSpacing.s),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m),
            ) {
                if (onDelete != null) {
                    EtaTextButton(
                        text = stringResource(R.string.action_delete),
                        onClick = onDelete,
                        destructive = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (onEdit != null) {
                    EtaTextButton(
                        text = stringResource(R.string.action_edit),
                        onClick = onEdit,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
