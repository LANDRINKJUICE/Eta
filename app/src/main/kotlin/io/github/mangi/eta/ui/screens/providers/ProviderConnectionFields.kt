package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderAuthModes
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaSwitchItem

@Composable
internal fun ProviderConnectionFields(
    provider: ProviderSetting,
    draft: ProviderConfigDraft,
    onDraftChange: (ProviderConfigDraft) -> Unit,
    loginState: ProviderLoginState,
    enabled: Boolean,
    browserError: String?,
    onOpenBrowser: () -> Unit,
    onManageUsage: () -> Unit,
    onLogin: () -> Unit,
    onDisconnect: () -> Unit,
    onCancel: () -> Unit,
) {
    val nameState = rememberDraftTextFieldState(draft.name) { onDraftChange(draft.copy(name = it)) }
    val baseUrlState = rememberDraftTextFieldState(draft.baseUrl) { onDraftChange(draft.copy(baseUrl = it)) }
    val apiKeyState = rememberDraftTextFieldState(draft.apiKey) { onDraftChange(draft.copy(apiKey = it)) }
    val vertexProjectState = rememberDraftTextFieldState(draft.vertexProject) { onDraftChange(draft.copy(vertexProject = it)) }
    val vertexLocationState = rememberDraftTextFieldState(draft.vertexLocation) { onDraftChange(draft.copy(vertexLocation = it)) }
    val anthropicVersionState = rememberDraftTextFieldState(draft.anthropicVersion) { onDraftChange(draft.copy(anthropicVersion = it)) }
    var apiKeyVisible by remember(provider.id) { mutableStateOf(false) }
    val oauth = ProviderAuthModes.isOAuth(draft.authMode)
    val accountMode = providerAccountAuthMode(provider)
    val isGeminiVertex = provider is GeminiProviderSetting &&
        GeminiEndpointMode.normalize(draft.endpointMode) == GeminiEndpointMode.VERTEX_AI
    val showWebSearchSwitch =
        (provider is GeminiProviderSetting && !isGeminiVertex) ||
            (draft.endpointMode == OpenAiEndpointMode.RESPONSES && provider !is AnthropicProviderSetting)
    val geminiPlatformTitle = stringResource(R.string.provider_i18n_gemini_platform)
    val geminiPlatformSummary = stringResource(
        if (isGeminiVertex) R.string.provider_i18n_gemini_vertex_summary else R.string.provider_i18n_gemini_ai_studio_summary,
    )
    val authMethodTitle = stringResource(R.string.provider_i18n_auth_method)
    val accountLoginLabel = stringResource(R.string.provider_i18n_auth_account_login)
    val endpointModeSummary = stringResource(
        if (draft.endpointMode == OpenAiEndpointMode.RESPONSES) {
            R.string.page_using_typed_items_with_semantic_streaming_events_f9c906
        } else {
            R.string.page_use_standard_chat_completions_ee4b1a
        },
    )
    val nameLabel = stringResource(R.string.ui_name_1be7ae)
    val baseUrlLabel = "Base URL"
    val apiKeyLabel = "API Key"
    val vertexProjectLabel = "Project ID / Number"
    val vertexLocationLabel = "Location"
    val anthropicVersionLabel = "anthropic-version"

    EtaField(
        label = nameLabel,
        modifier = Modifier.padding(
            horizontal = EtaSpacing.l,
            vertical = EtaSpacing.s,
        ),
    ) {
        EtaInputField(state = nameState, label = nameLabel, enabled = enabled)
    }
    if (provider is GeminiProviderSetting) {
        EtaDropdownItem(
            title = geminiPlatformTitle,
            items = listOf("Google AI Studio", "Google Cloud Vertex AI"),
            selectedIndex = if (isGeminiVertex) 1 else 0,
            enabled = enabled,
            summary = geminiPlatformSummary,
            onSelectedIndexChange = { index ->
                onDraftChange(
                    draft.withGeminiEndpointMode(
                        if (index == 1) GeminiEndpointMode.VERTEX_AI else GeminiEndpointMode.AI_STUDIO,
                    ),
                )
            },
        )
    }
    if (accountMode != null) {
        EtaDropdownItem(
            title = authMethodTitle,
            items = listOf("API Key", accountLoginLabel),
            selectedIndex = if (oauth) 1 else 0,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                onDraftChange(draft.withAuthMode(if (index == 0) ProviderAuthModes.API_KEY else accountMode, provider))
            },
        )
    }
    if (oauth) {
        ProviderAccountControls(
            state = loginState,
            authMode = draft.authMode,
            enabled = enabled,
            browserError = browserError,
            onOpenBrowser = onOpenBrowser,
            onManageUsage = onManageUsage,
            onLogin = onLogin,
            onDisconnect = onDisconnect,
            onCancel = onCancel,
        )
    } else {
        Column(
            modifier = Modifier.padding(
                start = EtaSpacing.l,
                end = EtaSpacing.l,
                bottom = EtaSpacing.m,
            ),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
        ) {
            EtaField(label = baseUrlLabel) {
                EtaInputField(state = baseUrlState, label = baseUrlLabel, enabled = enabled)
            }
            EtaField(label = apiKeyLabel) {
                EtaSecureTextField(
                    state = apiKeyState,
                    label = apiKeyLabel,
                    enabled = enabled,
                    visible = apiKeyVisible,
                    onVisibleChange = { apiKeyVisible = it },
                )
            }
            if (isGeminiVertex) {
                EtaField(label = vertexProjectLabel) {
                    EtaInputField(state = vertexProjectState, label = vertexProjectLabel, enabled = enabled)
                }
                EtaField(label = vertexLocationLabel) {
                    EtaInputField(state = vertexLocationState, label = vertexLocationLabel, enabled = enabled)
                }
            }
            if (provider is AnthropicProviderSetting) {
                EtaField(label = anthropicVersionLabel) {
                    EtaInputField(state = anthropicVersionState, label = anthropicVersionLabel, enabled = enabled)
                }
            }
        }
        if (provider !is AnthropicProviderSetting && provider !is GeminiProviderSetting) {
            EtaDropdownItem(
                title = stringResource(R.string.ui_endpoint_mode_3c8546),
                items = listOf("Chat Completions API", "Responses API"),
                selectedIndex = if (draft.endpointMode == OpenAiEndpointMode.RESPONSES) 1 else 0,
                enabled = enabled,
                summary = endpointModeSummary,
                onSelectedIndexChange = { index ->
                    onDraftChange(draft.copy(endpointMode = if (index == 1) OpenAiEndpointMode.RESPONSES else OpenAiEndpointMode.CHAT_COMPLETIONS))
                },
            )
        }
    }
    if (showWebSearchSwitch) {
        EtaSwitchItem(
            title = if (provider is GeminiProviderSetting) "Google Search" else stringResource(R.string.ui_server_side_web_search_ddb8e0),
            summary = if (provider is GeminiProviderSetting) null
            else stringResource(R.string.ui_allows_the_model_to_call_web_searches_provided_by_th_2f752f),
            checked = draft.hostedWebSearchEnabled,
            enabled = enabled,
            onCheckedChange = { onDraftChange(draft.copy(hostedWebSearchEnabled = it)) },
        )
    }
}
