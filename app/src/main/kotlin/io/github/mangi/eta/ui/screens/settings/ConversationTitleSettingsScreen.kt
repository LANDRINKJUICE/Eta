package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ConversationTitleSettings
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaModelPickerSheet
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.launch

@Composable
internal fun ConversationTitleSettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val titleSettings by RuntimeConfigRepository.conversationTitleSettingsFlow()
        .collectAsStateWithLifecycle(initialValue = ConversationTitleSettings())

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedCustom = remember(providers, titleSettings.modelId) {
        titleSettings.modelId?.takeIf { it.isNotBlank() }?.let { id ->
            providers.enabledModel(id)
        }
    }
    val primaryModelName = pickerState.selectedModel?.displayName
    val followTitle = stringResource(R.string.conversation_title_settings_follow_conversation)
    val followSubtitle = primaryModelName?.let {
        stringResource(R.string.conversation_title_settings_follow_conversation_with_name, it)
    } ?: stringResource(R.string.conversation_title_settings_follow_conversation_hint)
    val modelSummary = when {
        resolvedCustom != null -> "${resolvedCustom.provider.name} / ${resolvedCustom.model.displayName}"
        !primaryModelName.isNullOrBlank() ->
            stringResource(R.string.conversation_title_settings_follow_conversation_with_name, primaryModelName)
        else -> followTitle
    }

    val effectiveCapabilities = remember(providers, resolvedCustom, primaryModelId) {
        val target = resolvedCustom ?: providers.enabledModel(primaryModelId)
        target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        val efforts = effectiveCapabilities?.selectableEfforts.orEmpty()
        listOf<ReasoningEffort?>(null) + efforts
    }
    val autoMinimalLabel = stringResource(R.string.conversation_title_settings_reasoning_auto_minimal)
    val providerDefaultLabel = stringResource(R.string.conversation_title_settings_reasoning_provider_default)
    val effortLabels = remember(effortOptions, autoMinimalLabel, providerDefaultLabel) {
        effortOptions.map { effort ->
            when (effort) {
                null -> autoMinimalLabel
                ReasoningEffort.DEFAULT -> providerDefaultLabel
                else -> effort.displayName
            }
        }
    }
    val selectedEffortIndex = remember(effortOptions, titleSettings.reasoningEffort) {
        val current = titleSettings.resolvedReasoningEffort
        effortOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    var showModelSheet by remember { mutableStateOf(false) }

    val onToggleEnabled: (Boolean) -> Unit = { checked ->
        scope.launch {
            RuntimeConfigRepository.setConversationTitleSettings(
                titleSettings.copy(enabled = checked),
            )
        }
    }
    val onSelectModel: (String?) -> Unit = { modelId ->
        showModelSheet = false
        val nextTarget = modelId?.let { providers.enabledModel(it) } ?: providers.enabledModel(primaryModelId)
        val nextCapabilities = nextTarget?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val currentEffort = titleSettings.resolvedReasoningEffort
        val keepEffort = currentEffort != null &&
            nextCapabilities?.selectableEfforts?.contains(currentEffort) == true
        scope.launch {
            RuntimeConfigRepository.setConversationTitleSettings(
                titleSettings.copy(
                    modelId = modelId,
                    reasoningEffort = if (keepEffort) currentEffort.wireValue else null,
                ),
            )
        }
    }
    val onEffortChange: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        scope.launch {
            RuntimeConfigRepository.setConversationTitleSettings(
                titleSettings.copy(reasoningEffort = chosen?.wireValue),
            )
        }
    }

    val pageTitle = stringResource(R.string.conversation_title_settings_title)
    val groupTitle = stringResource(R.string.conversation_title_settings_group)
    val enabledTitle = stringResource(R.string.conversation_title_settings_enabled)
    val modelTitle = stringResource(R.string.conversation_title_settings_model)
    val effortTitle = stringResource(R.string.conversation_title_settings_reasoning_effort)
    val unsupportedSummary = stringResource(R.string.conversation_title_settings_reasoning_unsupported)
    val noteText = stringResource(R.string.conversation_title_settings_note)

    EtaScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            EtaModelPickerSheet(
                show = showModelSheet,
                title = modelTitle,
                pickerState = pickerState,
                selectedModelId = resolvedCustom?.model?.id,
                followTitle = followTitle,
                followSubtitle = followSubtitle,
                onSelectModel = onSelectModel,
                onDismiss = { showModelSheet = false },
            )
        },
    ) {
        item(key = "title_settings_group") {
            EtaSectionHeader(groupTitle)
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaSwitchItem(
                    title = enabledTitle,
                    checked = titleSettings.enabled,
                    onCheckedChange = onToggleEnabled,
                )
                EtaNavItem(
                    title = modelTitle,
                    summary = modelSummary,
                    startAction = { EtaIcon(icon = Icons.Rounded.Cloud, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                    enabled = titleSettings.enabled,
                    onClick = { showModelSheet = true },
                )
                if (effortOptions.size > 1) {
                    EtaDropdownItem(
                        title = effortTitle,
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        enabled = titleSettings.enabled,
                        onSelectedIndexChange = onEffortChange,
                    )
                } else {
                    EtaInfoItem(
                        title = effortTitle,
                        summary = unsupportedSummary,
                        enabled = false,
                    )
                }
            }
            EtaText(
                text = noteText,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            )
        }
    }
}
