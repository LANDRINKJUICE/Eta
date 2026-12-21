@file:android.annotation.SuppressLint("LocalContextGetResourceValueCall")

package io.github.mangi.eta.ui.screens.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.model.AnthropicProviderSetting
import io.github.mangi.eta.data.model.CustomProviderSetting
import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.GeminiProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.withId
import io.github.mangi.eta.data.model.withModels
import io.github.mangi.eta.data.provider.BuiltinProviders
import io.github.mangi.eta.data.provider.OfficialModelCatalog
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.repository.catalog.RemoteModelFetcher
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaContentScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.navigation.NewProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ModelProviderDetailScreen(
    providerId: String? = null,
    newType: NewProviderType? = null,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    var createdId by remember { mutableStateOf<String?>(null) }
    val effectiveId = providerId ?: createdId
    val provider = remember(providers, effectiveId) {
        effectiveId?.let { id -> providers.firstOrNull { it.id == id } }
    }
    val draft = remember(newType) {
        when (newType) {
            NewProviderType.OpenAiCompatible -> CustomProviderSetting(
                id = "",
                name = "",
                baseUrl = "",
                endpointMode = OpenAiEndpointMode.CHAT_COMPLETIONS,
            )
            NewProviderType.Anthropic -> AnthropicProviderSetting(
                id = "",
                name = "",
                baseUrl = "https://api.anthropic.com",
            )
            NewProviderType.Gemini -> GeminiProviderSetting(
                id = "",
                name = "",
                endpointMode = GeminiEndpointMode.AI_STUDIO,
                baseUrl = GeminiProviderSetting.DEFAULT_BASE_URL,
            )
            null -> null
        }
    }

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    if (provider == null && draft == null) {
        EtaScaffoldPage(
            title = stringResource(R.string.route_provider_details),
            onBack = onBack,
        ) {
            item(key = "missing_provider") {
                EtaEmptyState(
                    icon = Icons.Rounded.CloudOff,
                    title = stringResource(R.string.ui_provider_does_not_exist_83cee6),
                    action = {
                        EtaTextButton(text = stringResource(R.string.ui_return_11d024), onClick = onBack)
                    },
                )
            }
        }
        return
    }

    val initial = provider ?: draft!!
    val isNew = provider == null
    val providerDisplayName = BuiltinProviders.defaultNameRes(initial.id, initial.name)?.let { stringResource(it) } ?: initial.name
    var currentTab by remember { mutableIntStateOf(0) }
    var configDraft by rememberSaveable(
        initial.id,
        stateSaver = ProviderConfigDraftSaver,
    ) {
        mutableStateOf(
            ProviderConfigDraft.from(initial).let { base ->
                if (isNew) base else base.copy(name = providerDisplayName)
            },
        )
    }
    val title = if (isNew) stringResource(R.string.page_create_new_provider_36cab9) else providerDisplayName
    val tabs = listOf(
        stringResource(R.string.page_configuration_d7d7ce),
        stringResource(R.string.page_model_98fd0c),
    )

    val configListState = rememberLazyListState()
    val modelsListState = rememberLazyListState()

    EtaContentScaffoldPage(
        title = title,
        onBack = onBack,
    ) {
        if (!isNew) {
            // 与卡片同一条 16dp 页网格：tabs 贴满屏会和下面的配置卡割裂（同工具能力页）。
            EtaTabs(
                tabs = tabs,
                selectedIndex = currentTab,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.s),
                onSelect = { index -> currentTab = index },
            )
        }
        // 不用 HorizontalPager：切换时会同时组合两页（模型页很重）造成明显卡顿；直接 when 只组当前页，
        // 外层 Box 给 weight(1f) 提供有限高度（同 EtaContentScaffoldPage 的无限约束问题）。
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (currentTab) {
                0 -> ProviderConfigTab(
                    provider = initial,
                    draft = configDraft,
                    onDraftChange = { configDraft = it },
                    scope = scope,
                    isNew = isNew,
                    contentSidePadding = EtaDimens.zero,
                    contentTopPadding = EtaDimens.zero,
                    listState = configListState,
                    onCreated = { id -> createdId = id },
                    onDeleted = onBack,
                )
                else -> ProviderModelsTab(
                    provider = initial,
                    scope = scope,
                    contentSidePadding = EtaDimens.zero,
                    contentTopPadding = EtaDimens.zero,
                    listState = modelsListState,
                )
            }
        }
    }
}

@Composable
private fun ProviderConfigTab(
    provider: ProviderSetting,
    draft: ProviderConfigDraft,
    onDraftChange: (ProviderConfigDraft) -> Unit,
    scope: CoroutineScope,
    isNew: Boolean,
    contentSidePadding: Dp = EtaDimens.zero,
    contentTopPadding: Dp = EtaDimens.zero,
    listState: LazyListState = rememberLazyListState(),
    onCreated: (String) -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    var headersExpanded by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var creationCommitted by remember { mutableStateOf(false) }
    var loginInProgress by rememberSaveable(provider.id) { mutableStateOf(false) }
    var pendingInterruption by remember(provider.id) { mutableStateOf(loginInProgress) }
    val loginStore = remember(provider.id, scope) { ProviderLoginStore(provider.id, scope) }
    val loginState by loginStore.state.collectAsStateWithLifecycle()
    var browserError by remember(loginState.prompt) { mutableStateOf<String?>(null) }
    val openBrowser: () -> Unit = {
        loginState.prompt?.let { browserError = openProviderAccountLink(context, it.authorizationUrl) }
    }
    DisposableEffect(loginStore) {
        onDispose { loginStore.close() }
    }
    LaunchedEffect(loginStore, draft.authMode, provider.authMode) {
        loginStore.load(draft.authMode, interrupted = pendingInterruption)
        pendingInterruption = false
    }
    LaunchedEffect(loginState.phase) {
        loginInProgress = loginState.phase == ProviderLoginPhase.Saving || loginState.phase == ProviderLoginPhase.Authorizing
    }
    LaunchedEffect(loginState.prompt) {
        val prompt = loginState.prompt
        if (prompt != null && prompt.userCode == null) openBrowser()
    }
    val onTestConnection: () -> Unit = {
        val validationError = validateProviderDraft(context, draft)
        if (validationError != null) {
            testStatus = context.getString(R.string.provider_error, validationError)
        } else {
            scope.launch {
                isWorking = true
                isTesting = true
                testStatus = context.getString(R.string.page_testing_f43705)
                try {
                    testStatus = testConnection(
                        context,
                        draft.toProvider(provider),
                    )
                } finally {
                    isWorking = false
                    isTesting = false
                }
            }
        }
    }
    val onSaveOrCreate: () -> Unit = {
        val validationError = validateProviderDraft(context, draft)
        if (validationError != null) {
            status = context.getString(R.string.provider_error, validationError)
        } else {
            scope.launch {
                isWorking = true
                val built = draft.toProvider(provider)
                try {
                    if (isNew) {
                        val seeded = if (built is GeminiProviderSetting && built.isVertexAi && built.models.isEmpty()) {
                            val presets = OfficialModelCatalog.modelsForProvider(built).map { model ->
                                model.copy(id = ProviderRepository.newId(), isBuiltIn = false)
                            }
                            built.withModels(presets)
                        } else {
                            built
                        }
                        val added = ProviderRepository.addProvider(
                            seeded.withId(ProviderRepository.newId()),
                        )
                        if (added.isEnabled) {
                            RuntimeConfigRepository.setSelectedProviderId(added.id)
                        }
                        RuntimeConfigRepository.syncToRemotePreferences(
                            EtaApp.serviceInstance,
                        )
                        status = context.getString(R.string.capability_provider_created)
                        creationCommitted = true
                        onCreated(added.id)
                    } else {
                        ProviderRepository.updateProvider(built)
                        if (built.isEnabled) {
                            RuntimeConfigRepository.setSelectedProviderId(built.id)
                        }
                        RuntimeConfigRepository.syncToRemotePreferences(
                            EtaApp.serviceInstance,
                        )
                        status = when {
                            !built.isEnabled -> context.getString(R.string.page_saved_provider_not_enabled_7afa54)
                            else -> context.getString(R.string.capability_provider_saved)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (throwable: Throwable) {
                    status = context.getString(
                        R.string.provider_error,
                        throwable.message ?: context.getString(R.string.provider_save_failed),
                    )
                } finally {
                    isWorking = false
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(
            start = contentSidePadding,
            top = contentTopPadding,
            end = contentSidePadding,
        ),
    ) {
        item(key = "connection") {
            ProviderSection(title = stringResource(R.string.ui_connection_configuration_7d057b)) {
                ProviderConnectionFields(
                    provider = provider,
                    draft = draft,
                    onDraftChange = onDraftChange,
                    loginState = loginState,
                    enabled = !isWorking && !loginState.isBusy,
                    browserError = browserError,
                    onOpenBrowser = openBrowser,
                    onManageUsage = { browserError = openProviderAccountLink(context, "https://chatgpt.com/codex/settings/usage") },
                    onLogin = {
                        val validationError = validateProviderDraft(context, draft)
                        if (validationError != null) {
                            status = context.getString(R.string.provider_error, validationError)
                        } else {
                            loginStore.login(draft.toProvider(provider))
                        }
                    },
                    onDisconnect = loginStore::disconnect,
                    onCancel = loginStore::cancel,
                )
            }
        }

        providerHeadersEditor(
            headers = draft.headers,
            expanded = headersExpanded,
            onExpandedChange = { headersExpanded = it },
            onHeadersChange = { onDraftChange(draft.copy(headers = it)) },
        )

        item(key = "preferences_and_prompt") {
            ProviderSection(title = stringResource(R.string.ui_preferences_and_strategies_2abd3c)) {
                EtaSwitchItem(
                    title = stringResource(R.string.ui_enable_this_provider_683a76),
                    checked = draft.isEnabled,
                    onCheckedChange = { onDraftChange(draft.copy(isEnabled = it)) },
                )
            }
            EtaSectionHeader(text = stringResource(R.string.ui_system_prompt_word_193981))
            // 这一块之前是唯一没有 16dp 页边距的 EtaCard：左右贴屏幕边，和上下卡片对不齐。
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                val promptLabel = stringResource(R.string.ui_leave_blank_to_use_the_default_mobile_agent_prompt_w_21e7c8)
                EtaField(
                    label = promptLabel,
                    modifier = Modifier.padding(
                        horizontal = EtaSpacing.l,
                        vertical = EtaSpacing.s,
                    ),
                ) {
                    EtaTextArea(
                        state = rememberDraftTextFieldState(draft.systemPrompt) { onDraftChange(draft.copy(systemPrompt = it)) },
                        label = "",
                        enabled = !isWorking && !loginState.isBusy,
                    )
                }
            }
        }

        item(key = "actions") {
            val saveText = stringResource(
                when {
                    isWorking && !isTesting -> R.string.page_saving_d70d42
                    creationCommitted -> R.string.page_created_62cfc5
                    isNew -> R.string.page_create_fcbd09
                    else -> R.string.page_save_configuration_817af1
                },
            )
            val testText = stringResource(
                if (isTesting) R.string.page_testing_f43705 else R.string.ui_test_connection_10b7d8,
            )
            val removeText = stringResource(
                if (provider.isBuiltIn) {
                    R.string.page_reset_built_in_configuration_35b6ec
                } else {
                    R.string.page_remove_provider_9f848f
                },
            )
            val failPrefix = stringResource(R.string.page_fail_3e3c80)
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(top = EtaSpacing.s),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(EtaDimens.cardContentPadding),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                ) {
                    // 两个主操作并排：测试=描边次要，保存=黑底主按钮，同一行等宽。
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                    ) {
                        // 异步动作必须看得见“在做什么”：用按钮 loading 态而不是只变灰。
                        EtaButton(
                            text = testText,
                            onClick = onTestConnection,
                            enabled = !isWorking && !loginState.isBusy,
                            loading = isTesting,
                            variant = EtaButtonVariant.Outline,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
                        EtaButton(
                            text = saveText,
                            enabled = !isWorking && !loginState.isBusy && !creationCommitted,
                            loading = isWorking && !isTesting,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                            onClick = onSaveOrCreate,
                        )
                    }
                    if (!isNew) {
                        // 重置/移除是危险动作，用带容器的 Destructive 按钮而不是裸文字：
                        // 文字按钮在表单底部容易被看成说明文字，也撑不起“这是一个操作”的重量。
                        EtaButton(
                            text = removeText,
                            enabled = !isWorking && !loginState.isBusy,
                            variant = EtaButtonVariant.Destructive,
                            fillWidth = true,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (provider.isBuiltIn) showResetDialog = true else showDeleteDialog = true
                            },
                        )
                    }
                }
            }
            // 结果提示放在动作卡片外：InfoBar 自带语义底+边框，套进卡片会线套线。
            val statusModifier = Modifier
                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                .padding(top = EtaSpacing.s)
            testStatus?.takeIf { it.isNotBlank() }?.let { message ->
                EtaInfoBar(
                    text = message,
                    tone = if (message.startsWith(failPrefix)) EtaInfoTone.Danger else EtaInfoTone.Success,
                    modifier = statusModifier,
                )
            }
            status?.let { message ->
                EtaInfoBar(
                    text = message,
                    tone = if (message.startsWith(failPrefix)) EtaInfoTone.Danger else EtaInfoTone.Success,
                    modifier = statusModifier,
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(
                modifier = Modifier
                    .navigationBarsPadding()
                    .height(EtaSpacing.xxl),
            )
        }
    }

    val providerDisplayName = BuiltinProviders.defaultNameRes(provider.id, provider.name)?.let { stringResource(it) } ?: provider.name
    val deleteConfirmText = stringResource(if (isWorking) R.string.page_deleting_6f941d else R.string.page_delete_3755f5)
    val onConfirmDelete: () -> Unit = {
        scope.launch {
            isWorking = true
            try {
                ProviderRepository.deleteProvider(provider.id)
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                showDeleteDialog = false
                onDeleted()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                status = context.getString(
                    R.string.provider_error,
                    throwable.message ?: context.getString(R.string.provider_delete_failed),
                )
                showDeleteDialog = false
            } finally {
                isWorking = false
            }
        }
    }
    val resetConfirmText = stringResource(if (isWorking) R.string.page_resetting_616090 else R.string.page_reset_3d8134)
    val onConfirmReset: () -> Unit = {
        scope.launch {
            isWorking = true
            try {
                ProviderRepository.resetBuiltIn(provider.id)
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
                status = context.getString(R.string.page_reset_a0cc65)
                showResetDialog = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                status = context.getString(
                    R.string.provider_error,
                    throwable.message ?: context.getString(R.string.provider_reset_failed),
                )
                showResetDialog = false
            } finally {
                isWorking = false
            }
        }
    }

    EtaConfirmDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.ui_remove_provider_9f848f),
        description = stringResource(R.string.provider_delete_summary, providerDisplayName),
        confirmText = deleteConfirmText,
        confirmEnabled = !isWorking,
        confirmLoading = isWorking,
        destructive = true,
        onConfirm = onConfirmDelete,
        onDismiss = { if (!isWorking) showDeleteDialog = false },
    )
    EtaConfirmDialog(
        show = showResetDialog,
        title = stringResource(R.string.ui_reset_built_in_configuration_35b6ec),
        description = stringResource(R.string.provider_reset_summary, providerDisplayName),
        confirmText = resetConfirmText,
        confirmEnabled = !isWorking,
        confirmLoading = isWorking,
        destructive = true,
        onConfirm = onConfirmReset,
        onDismiss = { if (!isWorking) showResetDialog = false },
    )
}

private suspend fun testConnection(
    context: android.content.Context,
    provider: ProviderSetting,
): String {
    if (provider is GeminiProviderSetting && provider.isVertexAi) {
        val selectedModelId = RuntimeConfigRepository.cachedSelectedModelId()
            ?.takeIf { selected -> provider.models.any { it.id == selected && it.isEnabled } }
            ?: provider.id.takeIf(String::isNotBlank)?.let { SettingsDataStore.selectedModelIdForProvider(it) }
        return RemoteModelFetcher.testVertexConnection(provider, preferredModelId = selectedModelId)
            .map { modelId -> context.getString(R.string.provider_i18n_vertex_test_ok, modelId) }
            .getOrElse { throwable ->
                context.getString(
                    R.string.provider_error,
                    throwable.message ?: throwable.javaClass.simpleName,
                )
            }
    }
    return RemoteModelFetcher.fetch(provider)
        .map { context.resources.getQuantityString(R.plurals.provider_models_fetched, it.size, it.size) }
        .getOrElse { throwable ->
            context.getString(
                R.string.provider_error,
                throwable.message ?: throwable.javaClass.simpleName,
            )
        }
}
