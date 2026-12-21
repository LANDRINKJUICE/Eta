package io.github.mangi.eta.ui.screens.imagegen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.ImageGenModelCapability
import io.github.mangi.eta.data.model.GeminiEndpointMode
import io.github.mangi.eta.data.model.ImageGenAspectRatio
import io.github.mangi.eta.data.model.ImageGenBackend
import io.github.mangi.eta.data.model.ImageGenModelPresets
import io.github.mangi.eta.data.model.ImageGenSettings
import io.github.mangi.eta.data.model.SpeechRegion
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.chat.rememberChatImageBitmap
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun ImageGenSettingsScreen(
    onBack: () -> Unit,
    onOpenGallery: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { ImageGenSettingsStore(context, scope) }
    val previewer = LocalChatImagePreviewer.current

    LaunchedEffect(Unit) {
        store.refreshGalleryStats()
    }
    DisposableEffect(store) {
        onDispose { store.cancelActiveTest() }
    }

    val settings = store.settings
    val backend = settings.backend
    var apiKeyVisible by remember(backend) { mutableStateOf(false) }
    val backendList = ImageGenBackend.entries
    val ratioList = ImageGenAspectRatio.entries
    val presets = ImageGenModelPresets.forBackend(backend)
    val linkedOptions = store.linkedProviders[backend].orEmpty()
    val resolvedLink = store.resolvedLinkedProvider(backend)

    val currentLinkId = store.currentLinkId(backend)
    val currentApiKey = store.currentApiKey(backend)
    val usingLinkedProvider = resolvedLink != null && resolvedLink.hasApiKey && currentApiKey.isBlank()

    val linkChoiceIds = remember(linkedOptions, backend) {
        buildList {
            if (backend != ImageGenBackend.DOUBAO) add("")
            linkedOptions.forEach { add(it.id) }
            add(ImageGenSettings.STANDALONE_LINK_ID)
        }
    }
    val linkChoiceLabels = buildList {
        if (backend != ImageGenBackend.DOUBAO) add(stringResource(R.string.imagegen_link_auto_match))
        linkedOptions.forEach { opt ->
            add(
                if (opt.hasApiKey) {
                    opt.name
                } else {
                    stringResource(R.string.imagegen_link_provider_no_key, opt.name)
                },
            )
        }
        add(stringResource(R.string.imagegen_link_standalone))
    }
    val selectedLinkIndex = linkChoiceIds.indexOf(currentLinkId).let { if (it >= 0) it else 0 }

    val onSelectLink: (Int) -> Unit = { idx ->
        val id = linkChoiceIds.getOrElse(idx) { ImageGenSettings.STANDALONE_LINK_ID }
        // 切换回关联服务商时清掉独立 Key 避免覆盖关联状态；切到独立模式保留已填 Key。
        if (id != ImageGenSettings.STANDALONE_LINK_ID) {
            val c = store.credentials
            store.editCredentials(
                when (backend) {
                    ImageGenBackend.GEMINI -> c.copy(geminiApiKey = "")
                    ImageGenBackend.OPENAI_COMPATIBLE -> c.copy(openAiApiKey = "")
                    ImageGenBackend.XAI -> c.copy(xaiApiKey = "")
                    ImageGenBackend.DOUBAO -> c.copy(doubaoApiKey = "")
                    ImageGenBackend.QWEN -> c.copy(qwenApiKey = "")
                    ImageGenBackend.SILICONFLOW -> c.copy(siliconFlowApiKey = "")
                },
            )
        }
        when (backend) {
            ImageGenBackend.GEMINI -> store.edit(settings.copy(gemini = settings.gemini.copy(linkedProviderId = id)))
            ImageGenBackend.OPENAI_COMPATIBLE -> store.edit(settings.copy(openAi = settings.openAi.copy(linkedProviderId = id)))
            ImageGenBackend.XAI -> store.edit(settings.copy(xai = settings.xai.copy(linkedProviderId = id)))
            ImageGenBackend.DOUBAO -> store.edit(settings.copy(doubao = settings.doubao.copy(linkedProviderId = id)))
            ImageGenBackend.QWEN -> store.edit(settings.copy(qwen = settings.qwen.copy(linkedProviderId = id)))
            ImageGenBackend.SILICONFLOW -> store.edit(settings.copy(siliconFlow = settings.siliconFlow.copy(linkedProviderId = id)))
        }
    }

    val currentModel = when (backend) {
        ImageGenBackend.GEMINI -> settings.gemini.model
        ImageGenBackend.OPENAI_COMPATIBLE -> settings.openAi.model
        ImageGenBackend.XAI -> settings.xai.model
        ImageGenBackend.DOUBAO -> settings.doubao.model
        ImageGenBackend.QWEN -> settings.qwen.model
        ImageGenBackend.SILICONFLOW -> settings.siliconFlow.model
    }
    val effectiveBaseUrlForCapability = when {
        usingLinkedProvider -> resolvedLink.baseUrl
        backend == ImageGenBackend.OPENAI_COMPATIBLE -> settings.openAi.baseUrl
        else -> ""
    }
    val capability = remember(backend, currentModel, effectiveBaseUrlForCapability) {
        ImageGenModelCapability.resolve(backend, currentModel, effectiveBaseUrlForCapability)
    }
    val supportedResolutions = capability.supportedResolutions
    val effectiveResolution = capability.clampResolution(settings.defaultResolution)
    val resolutionOptionLabels = if (capability.resolutionIsQualityTier) {
        supportedResolutions.map { res ->
            when (res) {
                io.github.mangi.eta.data.model.ImageGenResolution.R_1K ->
                    stringResource(R.string.imagegen_quality_standard_auto)
                else ->
                    stringResource(R.string.imagegen_quality_high)
            }
        }
    } else {
        supportedResolutions.map { stringResource(it.displayLabelRes) }
    }

    val onModelChange: (String) -> Unit = { value ->
        val nextCap = ImageGenModelCapability.resolve(backend, value, effectiveBaseUrlForCapability)
        val clampedRes = nextCap.clampResolution(settings.defaultResolution)
        val updated = when (backend) {
            ImageGenBackend.GEMINI -> settings.copy(gemini = settings.gemini.copy(model = value))
            ImageGenBackend.OPENAI_COMPATIBLE -> settings.copy(openAi = settings.openAi.copy(model = value))
            ImageGenBackend.XAI -> settings.copy(xai = settings.xai.copy(model = value))
            ImageGenBackend.DOUBAO -> settings.copy(doubao = settings.doubao.copy(model = value))
            ImageGenBackend.QWEN -> settings.copy(qwen = settings.qwen.copy(model = value))
            ImageGenBackend.SILICONFLOW -> settings.copy(siliconFlow = settings.siliconFlow.copy(model = value))
        }.copy(defaultResolution = clampedRes)
        store.edit(updated)
    }

    val onApiKeyChange: (String) -> Unit = { value ->
        val c = store.credentials
        store.editCredentials(
            when (backend) {
                ImageGenBackend.GEMINI -> c.copy(geminiApiKey = value)
                ImageGenBackend.OPENAI_COMPATIBLE -> c.copy(openAiApiKey = value)
                ImageGenBackend.XAI -> c.copy(xaiApiKey = value)
                ImageGenBackend.DOUBAO -> c.copy(doubaoApiKey = value)
                ImageGenBackend.QWEN -> c.copy(qwenApiKey = value)
                ImageGenBackend.SILICONFLOW -> c.copy(siliconFlowApiKey = value)
            },
        )
    }

    val modelField = key(backend) { rememberDraftTextFieldState(currentModel, onModelChange) }
    val apiKeyField = key(backend) { rememberDraftTextFieldState(currentApiKey, onApiKeyChange) }

    val presetLabels = presets.map { preset ->
        val label = preset.labelRes?.let { stringResource(it) } ?: preset.rawLabel
        "$label (${preset.id})"
    } + stringResource(R.string.imagegen_preset_custom_model)
    val selectedPresetIndex = remember(presets, currentModel) {
        presets.indexOfFirst { it.id == currentModel.trim() }.let { if (it >= 0) it else presets.size }
    }
    val onSelectPreset: (Int) -> Unit = { idx ->
        presets.getOrNull(idx)?.let { onModelChange(it.id) }
    }

    val gallerySummary = if (store.galleryCount > 0) {
        pluralStringResource(
            R.plurals.imagegen_gallery_summary_count,
            store.galleryCount,
            store.galleryCount,
            formatImageStorageSize(store.galleryBytes),
        )
    } else {
        stringResource(R.string.imagegen_gallery_summary_empty)
    }

    val loadingVisible = rememberEtaDelayedLoading(store.loading)

    EtaScaffoldPage(
        title = stringResource(R.string.image_gen_settings_title),
        onBack = onBack,
    ) {
        if (store.loading) {
            if (loadingVisible) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = EtaSpacing.xxxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator()
                    }
                }
            }
            return@EtaScaffoldPage
        }

        item(key = "enable_card") {
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
            ) {
                EtaSwitchItem(
                    title = stringResource(R.string.imagegen_enable_title),
                    checked = settings.enabled,
                    onCheckedChange = { store.edit(settings.copy(enabled = it)) },
                )
            }
        }

        item(key = "backend_section") {
            EtaSectionHeader(text = stringResource(R.string.imagegen_section_service))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaDropdownItem(
                    title = stringResource(R.string.imagegen_provider_channel),
                    items = backendList.map { it.displayName() },
                    selectedIndex = backendList.indexOf(backend).coerceAtLeast(0),
                    onSelectedIndexChange = { idx ->
                        val nextBackend = backendList[idx]
                        val nextModel = when (nextBackend) {
                            ImageGenBackend.GEMINI -> settings.gemini.model
                            ImageGenBackend.OPENAI_COMPATIBLE -> settings.openAi.model
                            ImageGenBackend.XAI -> settings.xai.model
                            ImageGenBackend.DOUBAO -> settings.doubao.model
                            ImageGenBackend.QWEN -> settings.qwen.model
                            ImageGenBackend.SILICONFLOW -> settings.siliconFlow.model
                        }
                        val nextCap = ImageGenModelCapability.resolve(nextBackend, nextModel)
                        store.edit(
                            settings.copy(
                                backend = nextBackend,
                                defaultResolution = nextCap.clampResolution(settings.defaultResolution),
                            ),
                        )
                    },
                )
                EtaDropdownItem(
                    title = stringResource(R.string.imagegen_credential_source),
                    items = linkChoiceLabels,
                    selectedIndex = selectedLinkIndex,
                    onSelectedIndexChange = onSelectLink,
                )
                EtaDropdownItem(
                    title = stringResource(R.string.imagegen_model_presets),
                    items = presetLabels,
                    selectedIndex = selectedPresetIndex,
                    onSelectedIndexChange = onSelectPreset,
                )
            }
            if (usingLinkedProvider) {
                EtaInfoBar(
                    text = stringResource(R.string.imagegen_linked_provider_footer, resolvedLink.name),
                    tone = EtaInfoTone.Success,
                    icon = Icons.Rounded.Check,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                )
            }
            capability.deprecationNotice?.let { notice ->
                EtaInfoBar(
                    text = notice,
                    tone = EtaInfoTone.Warning,
                    icon = Icons.Rounded.ErrorOutline,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                )
            }
        }

        item(key = "connection_section") {
            EtaSectionHeader(text = stringResource(R.string.imagegen_section_connection))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
                ) {
                    val modelLabel = stringResource(
                        if (backend == ImageGenBackend.DOUBAO) {
                            R.string.imagegen_field_model_or_endpoint_id
                        } else {
                            R.string.imagegen_field_model_id
                        },
                    )
                    EtaField(label = modelLabel) {
                        EtaInputField(state = modelField, label = modelLabel)
                    }

                    if (!usingLinkedProvider) {
                        when (backend) {
                            ImageGenBackend.GEMINI -> {
                                val endpointModes = listOf(GeminiEndpointMode.AI_STUDIO, GeminiEndpointMode.VERTEX_AI)
                                val endpointLabels = listOf(
                                    stringResource(R.string.imagegen_gemini_endpoint_ai_studio),
                                    stringResource(R.string.imagegen_gemini_endpoint_vertex),
                                )
                                EtaDropdownItem(
                                    title = stringResource(R.string.imagegen_gemini_platform),
                                    items = endpointLabels,
                                    selectedIndex = endpointModes.indexOf(
                                        GeminiEndpointMode.normalize(settings.gemini.endpointMode),
                                    ).coerceAtLeast(0),
                                    onSelectedIndexChange = { idx ->
                                        store.edit(settings.copy(gemini = settings.gemini.copy(endpointMode = endpointModes[idx])))
                                    },
                                )
                                val geminiBaseUrlLabel = stringResource(R.string.imagegen_field_base_url_optional)
                                EtaField(label = geminiBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.gemini.baseUrl) {
                                            store.edit(settings.copy(gemini = settings.gemini.copy(baseUrl = it)))
                                        },
                                        label = geminiBaseUrlLabel,
                                    )
                                }
                                if (GeminiEndpointMode.normalize(settings.gemini.endpointMode) == GeminiEndpointMode.VERTEX_AI) {
                                    val vertexProjectLabel = stringResource(R.string.imagegen_field_vertex_project)
                                    EtaField(label = vertexProjectLabel) {
                                        EtaInputField(
                                            state = rememberDraftTextFieldState(settings.gemini.vertexProject) {
                                                store.edit(settings.copy(gemini = settings.gemini.copy(vertexProject = it)))
                                            },
                                            label = vertexProjectLabel,
                                        )
                                    }
                                    val vertexLocationLabel = stringResource(R.string.imagegen_field_vertex_location_default)
                                    EtaField(label = vertexLocationLabel) {
                                        EtaInputField(
                                            state = rememberDraftTextFieldState(settings.gemini.vertexLocation) {
                                                store.edit(settings.copy(gemini = settings.gemini.copy(vertexLocation = it)))
                                            },
                                            label = vertexLocationLabel,
                                        )
                                    }
                                }
                            }

                            ImageGenBackend.OPENAI_COMPATIBLE -> {
                                val openAiBaseUrlLabel = stringResource(R.string.imagegen_field_openai_base_url)
                                EtaField(label = openAiBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.openAi.baseUrl) {
                                            store.edit(settings.copy(openAi = settings.openAi.copy(baseUrl = it)))
                                        },
                                        label = openAiBaseUrlLabel,
                                    )
                                }
                            }

                            ImageGenBackend.XAI -> {
                                val xaiBaseUrlLabel = stringResource(R.string.imagegen_field_xai_base_url)
                                EtaField(label = xaiBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.xai.baseUrl) {
                                            store.edit(settings.copy(xai = settings.xai.copy(baseUrl = it)))
                                        },
                                        label = xaiBaseUrlLabel,
                                    )
                                }
                            }

                            ImageGenBackend.DOUBAO -> {
                                val doubaoBaseUrlLabel = stringResource(R.string.imagegen_field_doubao_base_url)
                                EtaField(label = doubaoBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.doubao.baseUrl) {
                                            store.edit(settings.copy(doubao = settings.doubao.copy(baseUrl = it)))
                                        },
                                        label = doubaoBaseUrlLabel,
                                    )
                                }
                            }

                            ImageGenBackend.QWEN -> {
                                val regions = listOf(SpeechRegion.BEIJING, SpeechRegion.SINGAPORE)
                                val regionLabels = listOf(
                                    stringResource(R.string.imagegen_qwen_region_beijing),
                                    stringResource(R.string.imagegen_qwen_region_singapore),
                                )
                                EtaDropdownItem(
                                    title = stringResource(R.string.imagegen_qwen_region),
                                    items = regionLabels,
                                    selectedIndex = regions.indexOf(settings.qwen.region).coerceAtLeast(0),
                                    onSelectedIndexChange = { idx ->
                                        store.edit(settings.copy(qwen = settings.qwen.copy(region = regions[idx])))
                                    },
                                )
                                val qwenBaseUrlLabel = stringResource(R.string.imagegen_field_qwen_base_url)
                                EtaField(label = qwenBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.qwen.baseUrl) {
                                            store.edit(settings.copy(qwen = settings.qwen.copy(baseUrl = it)))
                                        },
                                        label = qwenBaseUrlLabel,
                                    )
                                }
                            }

                            ImageGenBackend.SILICONFLOW -> {
                                val siliconFlowBaseUrlLabel = stringResource(R.string.imagegen_field_siliconflow_base_url)
                                EtaField(label = siliconFlowBaseUrlLabel) {
                                    EtaInputField(
                                        state = rememberDraftTextFieldState(settings.siliconFlow.baseUrl) {
                                            store.edit(settings.copy(siliconFlow = settings.siliconFlow.copy(baseUrl = it)))
                                        },
                                        label = siliconFlowBaseUrlLabel,
                                    )
                                }
                            }
                        }

                        val apiKeyLabel = stringResource(R.string.imagegen_field_api_key)
                        EtaField(label = apiKeyLabel) {
                            EtaSecureTextField(
                                state = apiKeyField,
                                label = apiKeyLabel,
                                visible = apiKeyVisible,
                                onVisibleChange = { apiKeyVisible = it },
                            )
                        }
                    }
                }
            }
        }

        item(key = "defaults_section") {
            EtaSectionHeader(text = stringResource(R.string.imagegen_section_defaults))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaDropdownItem(
                    title = stringResource(R.string.imagegen_default_aspect_ratio),
                    items = ratioList.map { stringResource(it.displayLabelRes) },
                    selectedIndex = ratioList.indexOf(settings.defaultAspectRatio).coerceAtLeast(0),
                    onSelectedIndexChange = { idx ->
                        store.edit(settings.copy(defaultAspectRatio = ratioList[idx]))
                    },
                )
                if (supportedResolutions.size > 1) {
                    EtaDropdownItem(
                        title = stringResource(
                            if (capability.resolutionIsQualityTier) {
                                R.string.imagegen_default_quality_tier
                            } else {
                                R.string.imagegen_default_resolution
                            },
                        ),
                        items = resolutionOptionLabels,
                        selectedIndex = supportedResolutions.indexOf(effectiveResolution).coerceAtLeast(0),
                        onSelectedIndexChange = { idx ->
                            store.edit(settings.copy(defaultResolution = supportedResolutions[idx]))
                        },
                    )
                }
                if (backend == ImageGenBackend.DOUBAO) {
                    EtaSwitchItem(
                        title = stringResource(R.string.imagegen_doubao_watermark_title),
                        summary = stringResource(R.string.imagegen_doubao_watermark_summary),
                        checked = settings.doubao.watermark,
                        onCheckedChange = {
                            store.edit(settings.copy(doubao = settings.doubao.copy(watermark = it)))
                        },
                    )
                }
                if (backend == ImageGenBackend.QWEN) {
                    EtaSwitchItem(
                        title = stringResource(R.string.imagegen_qwen_prompt_extend_title),
                        summary = stringResource(R.string.imagegen_qwen_prompt_extend_summary),
                        checked = settings.qwen.promptExtend,
                        onCheckedChange = {
                            store.edit(settings.copy(qwen = settings.qwen.copy(promptExtend = it)))
                        },
                    )
                    EtaSwitchItem(
                        title = stringResource(R.string.imagegen_qwen_watermark_title),
                        checked = settings.qwen.watermark,
                        onCheckedChange = {
                            store.edit(settings.copy(qwen = settings.qwen.copy(watermark = it)))
                        },
                    )
                }
            }
        }

        item(key = "feedback_and_actions") {
            ImageGenFeedbackBlock(
                store = store,
                onPreviewTestImage = { path -> previewer?.open(listOf(path)) },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            ) {
                EtaButton(
                    text = stringResource(R.string.imagegen_action_test),
                    onClick = store::testGenerate,
                    enabled = !store.testing && !store.saving,
                    variant = EtaButtonVariant.Outline,
                    fillWidth = true,
                    loading = store.testing,
                    loadingText = stringResource(R.string.imagegen_action_testing),
                    modifier = Modifier.weight(1f),
                )
                EtaButton(
                    text = stringResource(R.string.imagegen_action_save_config),
                    onClick = store::save,
                    enabled = !store.saving && !store.testing,
                    variant = EtaButtonVariant.Primary,
                    fillWidth = true,
                    loading = store.saving,
                    loadingText = stringResource(R.string.imagegen_action_saving),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "gallery_section") {
            EtaSectionHeader(text = stringResource(R.string.imagegen_section_local_images))
            EtaCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaNavItem(
                    title = stringResource(R.string.imagegen_open_gallery),
                    summary = gallerySummary,
                    onClick = onOpenGallery,
                )
            }
        }
    }
}

@Composable
private fun ImageGenFeedbackBlock(
    store: ImageGenSettingsStore,
    onPreviewTestImage: (String) -> Unit,
) {
    val error = store.errorMessage
    val status = store.statusMessage
    val previewRecord = store.testPreviewRecord
    if (error == null && status == null && previewRecord == null) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.s),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        if (!error.isNullOrBlank()) {
            EtaInfoBar(
                text = error,
                tone = EtaInfoTone.Danger,
                icon = Icons.Rounded.ErrorOutline,
            )
        }
        if (!status.isNullOrBlank()) {
            EtaInfoBar(
                text = status,
                tone = EtaInfoTone.Success,
                icon = Icons.Rounded.Check,
            )
        }
        if (previewRecord != null) {
            val bitmap = rememberChatImageBitmap(previewRecord.filePath, maxDimensionPx = 800)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.large)
                    .background(Eta.colors.card)
                    .clickable { onPreviewTestImage(previewRecord.filePath) }
                    .padding(EtaDimens.cardContentPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m),
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaSpacing.xxxl + EtaSpacing.xxxl)
                        .clip(EtaShapes.medium)
                        .background(Eta.colors.muted),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = stringResource(R.string.imagegen_test_preview_desc),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        EtaIcon(
                            icon = Icons.Rounded.AutoAwesome,
                            tint = Eta.colors.primary,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs)) {
                    EtaText(
                        text = stringResource(R.string.imagegen_test_preview_title),
                        style = Eta.typography.body1Strong,
                    )
                    EtaText(
                        text = "${previewRecord.model} · ${previewRecord.width}×${previewRecord.height}",
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                    )
                }
            }
        }
    }
}
