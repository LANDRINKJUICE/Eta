package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.WebHttpMethod
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 三张二级页共用：来源单选、来源自己的配置表单、站点单选、测试连接与结果卡。 */
@Composable
internal fun CapabilityDetailScreen(
    capability: CapabilityKind,
    onBack: () -> Unit,
    onCreateSite: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(capability) { CapabilityDetailState(context, scope, capability) }
    val form = remember(capability) {
        CapabilityEndpointFormState(context, scope, capability) { state.clearResult() }
    }
    var pendingSource by remember(capability) { mutableStateOf<CapabilitySource?>(null) }
    var testBlocked by remember(capability) { mutableStateOf(false) }
    val hue = capability.hue
    val probeKeyword = stringResource(R.string.capability_test_probe_keyword)
    val activeSource = pendingSource ?: state.selectedSource
    // 乐观选中后要收敛：落盘成功（磁盘已一致）或失败（回滚）时都回到磁盘真值。
    LaunchedEffect(state.selectedSource, state.failure) {
        val pending = pendingSource ?: return@LaunchedEffect
        if (pending == state.selectedSource || state.failure != null) pendingSource = null
    }
    // 表单有未保存修改时测的是磁盘上的旧配置：测试必须拦下来，不能让结果卡替旧配置背书。
    val formNeedsSave = activeSource != null && activeSource.hasEndpointForm() &&
        (form.saving || form.hasUnsavedChanges)
    val failure = state.failure
    val failureText = if (failure != null) failure.text() else null
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state, form) {
        val observer = LifecycleEventObserver { _, event ->
            // 配置与站点登录都发生在别的页面；回来必须重读，否则「未配置」和登录态都是旧的。
            if (event == Lifecycle.Event.ON_RESUME) {
                // 有未保存修改时保留正在配置的来源：清掉会让填了一半的表单当场消失。
                if (!form.hasUnsavedChanges) pendingSource = null
                state.refresh()
                form.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ScaffoldPage(title = stringResource(capability.titleRes), onBack = onBack) {
        if (!state.loaded) {
            item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator(size = 24.dp)
                }
            }
            return@ScaffoldPage
        }
        // 首次加载失败才整页报错；回到前台时的重读失败只补一条提示，别把已显示的内容藏掉。
        if (failureText != null && state.sources.isEmpty()) {
            item(key = "failure") {
                ListEmptyState(
                    title = failureText,
                    icon = Icons.Rounded.ErrorOutline,
                )
            }
            return@ScaffoldPage
        }

        item(key = "source_title") { SmallTitle(stringResource(R.string.capability_section_source)) }
        item(key = "source_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                val endpointSources = state.sources.filter { it != CapabilitySource.Sites }
                val currentEndpoint = activeSource?.takeIf { it != CapabilitySource.Sites }
                    ?: endpointSources.firstOrNull()
                if (currentEndpoint != null) {
                    CapabilityEndpointBlock(
                        hue = hue,
                        title = stringResource(R.string.capability_row_endpoint),
                        summary = currentEndpoint.summary(capability),
                        options = endpointSources.map { it.title(capability) },
                        // 站点接管时接口块不高亮：同时亮两处会让人以为两个都在生效。
                        selectedIndex = if (activeSource == CapabilitySource.Sites) {
                            -1
                        } else {
                            endpointSources.indexOf(currentEndpoint)
                        },
                        onSelect = { index ->
                            val source = endpointSources.getOrNull(index) ?: return@CapabilityEndpointBlock
                            testBlocked = false
                            // 未配置的来源先进入"待配置"：只展开表单，不改生效来源。
                            // 已配置的来源点一下就切换，失败时界面与表单一起留在原位。
                            // 点一下圆点必须立刻动：先乐观选中，落盘在后面；失败再回滚。
                            pendingSource = source
                            val ready = when (source) {
                                CapabilitySource.DeepSeek -> state.deepSeekConfigured
                                CapabilitySource.Custom -> state.customConfigured
                                else -> true
                            }
                            if (ready) state.select(source) else state.clearResult()
                        },
                        showDivider = false,
                        warning = when (currentEndpoint) {
                            CapabilitySource.DeepSeek -> if (!state.deepSeekConfigured) {
                                stringResource(R.string.capability_state_unconfigured)
                            } else null
                            CapabilitySource.Custom -> if (!state.customConfigured) {
                                stringResource(R.string.capability_state_unconfigured)
                            } else null
                            else -> null
                        },
                    )
                    CapabilityDivider()
                }
                val sitesSelected = activeSource == CapabilitySource.Sites
                CapabilityRow(
                    selected = sitesSelected,
                    hue = hue,
                    title = CapabilitySource.Sites.title(capability),
                    summary = CapabilitySource.Sites.summary(capability),
                    showDivider = false,
                    tag = if (sitesSelected) stringResource(R.string.capability_tag_selected) else null,
                    tagColor = hue,
                    onClick = {
                        testBlocked = false
                        pendingSource = CapabilitySource.Sites
                        if (state.selectedSiteId == null) {
                            state.clearResult()
                        } else {
                            state.select(CapabilitySource.Sites)
                        }
                    },
                )
            }
        }

        if (activeSource != null && activeSource.hasEndpointForm()) {
            if (!form.loaded) {
                form.readFailure?.let { message ->
                    item(key = "form_load_failure") {
                        CapabilityNotice(
                            text = message,
                            color = StatusError,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
                        )
                    }
                }
            } else {
                if (activeSource != state.selectedSource && state.selectedSource != null) {
                    item(key = "pending_notice") {
                        CapabilityNotice(
                            text = stringResource(
                                R.string.capability_pending_notice,
                                activeSource?.title(capability).orEmpty(),
                            ),
                            color = StatusWarning,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
                        )
                    }
                }
                item(key = "form_title") {
                    SmallTitle(
                        stringResource(
                            when {
                                activeSource == CapabilitySource.DeepSeek -> R.string.capability_row_deepseek
                                capability == CapabilityKind.Search -> R.string.web_tools_group_custom_search
                                capability == CapabilityKind.Read -> R.string.web_tools_group_custom_fetch
                                else -> R.string.web_tools_group_custom_image
                            },
                        ),
                    )
                }
                item(key = "form_group") {
                    CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                        when (activeSource) {
                            CapabilitySource.DeepSeek -> DeepSeekFields(form)
                            CapabilitySource.Custom -> CustomFields(form, capability)
                            else -> Unit
                        }
                    }
                }
                if (activeSource == CapabilitySource.DeepSeek || activeSource == CapabilitySource.Custom) {
                    item(key = "form_note") {
                        FooterHint(
                            stringResource(
                                when (activeSource) {
                                    CapabilitySource.DeepSeek -> when {
                                        !form.hasProviderDeepSeekKey -> R.string.capability_deepseek_key_required_note
                                        form.credentials.deepSeekApiKey.isBlank() -> R.string.web_tools_deepseek_linked_note
                                        else -> R.string.web_tools_deepseek_note
                                    }
                                    else -> if (capability == CapabilityKind.Search) {
                                        R.string.web_tools_custom_search_note
                                    } else if (capability == CapabilityKind.Read) {
                                        R.string.web_tools_custom_fetch_note
                                    } else {
                                        R.string.web_tools_custom_image_note
                                    }
                                },
                            ),
                        )
                    }
                }
                item(key = "form_save") {
                    CapabilitySaveButton(
                        hue = hue,
                        text = stringResource(if (form.saving) R.string.speech_saving else R.string.speech_save),
                        saving = form.saving,
                        enabled = true,
                        onClick = {
                            testBlocked = false
                            // 保存成功再真正切换来源：自定义接口的地址校验在 select() 里也会做一次。
                            form.save(activeSource) { state.select(activeSource) }
                        },
                        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
                    )
                }
                form.readFailure?.let { message ->
                    item(key = "form_read_failure") {
                        CapabilityNotice(
                            text = message,
                            color = StatusError,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                        )
                    }
                }
                form.conflict?.let { message ->
                    item(key = "form_conflict") {
                        CapabilityNotice(
                            text = message,
                            color = StatusWarning,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                        )
                    }
                }
                form.message?.let { message ->
                    item(key = "form_message") {
                        if (form.messageIsError) {
                            CapabilityNotice(
                                text = message,
                                color = StatusError,
                                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                            )
                        } else {
                            Text(
                                text = message,
                                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp, lineHeight = 18.sp),
                                color = StatusSuccess,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        if (activeSource == CapabilitySource.Sites) {
            item(key = "sites_title") { SmallTitle(stringResource(R.string.capability_section_sites)) }
            if (state.sites.isEmpty() && capability != CapabilityKind.Image) {
                item(key = "sites_empty") { FooterHint(stringResource(R.string.capability_sites_empty)) }
            } else {
                item(key = "sites_group") {
                    CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                        state.sites.forEachIndexed { index, site ->
                            CapabilityRow(
                                selected = site.id == state.selectedSiteId,
                                hue = hue,
                                title = site.name,
                                summary = site.summary(capability),
                                showDivider = index > 0,
                                tag = if (!site.enabled) {
                                    stringResource(R.string.status_disabled)
                                } else {
                                    stringResource(
                                        if (site.loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                                    )
                                },
                                tagColor = when {
                                    !site.enabled -> StatusWarning
                                    site.loggedIn -> StatusSuccess
                                    else -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
                                },
                                onClick = { state.selectSite(site.id) },
                            )
                        }
                        // 新建入口只对搜图有意义：新建的站点只声明图集卡片，文案也是「搜图站点」。
                        if (capability == CapabilityKind.Image) {
                            CapabilityAddRow(
                                hue = hue,
                                text = stringResource(R.string.capability_add_site),
                                showDivider = state.sites.isNotEmpty(),
                                onClick = onCreateSite,
                            )
                        }
                    }
                }
            }
        }

        item(key = "test") {
            CapabilityTestButton(
                hue = hue,
                text = stringResource(R.string.capability_test_connection),
                testing = state.testing,
                onClick = {
                    if (formNeedsSave) {
                        testBlocked = true
                    } else {
                        testBlocked = false
                        activeSource?.let { state.test(probeKeyword, it) }
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 26.dp),
            )
        }
        if (testBlocked && formNeedsSave) {
            item(key = "test_blocked") {
                CapabilityNotice(
                    text = stringResource(R.string.capability_test_save_first),
                    color = StatusWarning,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                )
            }
        }
        val outcome = state.result
        if (outcome != null) {
            item(key = "result") {
                CapabilityResultCard(
                    result = outcome.result,
                    sourceLabel = when {
                        outcome.source == CapabilitySource.Sites && outcome.siteLabel != null ->
                            stringResource(R.string.capability_tile_source_taken, outcome.siteLabel)
                        else -> outcome.source.title(capability)
                    },
                    testedAtEpochMs = outcome.testedAtEpochMs,
                    hint = outcome.failure?.text() ?: outcome.result.hint,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
                )
            }
        }
    }
}

/** 状态层只给错误码与诊断值，文案在这里按当前语言取。 */
@Composable
private fun CapabilityFailure.text(): String = when (error) {
    CapabilityError.LoadFailed -> stringResource(R.string.capability_load_failed, detail.orEmpty())
    CapabilityError.SiteMissing -> stringResource(R.string.capability_error_site_missing)
    CapabilityError.SiteOperationMissing ->
        stringResource(R.string.capability_error_site_operation_missing, siteName.orEmpty())
    CapabilityError.CustomUrlMissing -> stringResource(R.string.capability_error_custom_url_missing)
    CapabilityError.DeepSeekKeyMissing -> stringResource(R.string.ui_misc_web_deepseek_key_required)
    CapabilityError.SiteNotBound -> stringResource(R.string.capability_test_site_not_bound)
    CapabilityError.Unexpected -> stringResource(R.string.capability_error_failed, detail.orEmpty())
}

private fun CapabilitySource.hasEndpointForm(): Boolean =
    this == CapabilitySource.DeepSeek || this == CapabilitySource.Custom

@Composable
private fun CapabilitySource.title(capability: CapabilityKind): String = stringResource(
    when (this) {
        // 同一个来源枚举被三个能力共用：搜图内置是 Bing，搜索内置是 DuckDuckGo。
        CapabilitySource.BuiltinBing ->
            if (capability == CapabilityKind.Image) R.string.capability_row_builtin_image else R.string.capability_row_builtin_bing
        CapabilitySource.BuiltinRead -> R.string.capability_row_builtin
        CapabilitySource.DeepSeek -> R.string.capability_row_deepseek
        CapabilitySource.Custom -> R.string.capability_row_custom
        CapabilitySource.Sites -> R.string.capability_row_sites
    },
)

@Composable
private fun CapabilitySource.summary(capability: CapabilityKind): String = stringResource(
    when (this) {
        CapabilitySource.BuiltinBing ->
            if (capability == CapabilityKind.Image) R.string.capability_sub_image_bing else R.string.capability_sub_search_bing
        CapabilitySource.BuiltinRead -> R.string.capability_sub_builtin_read
        CapabilitySource.DeepSeek -> R.string.capability_sub_deepseek
        CapabilitySource.Custom ->
            when (capability) {
                CapabilityKind.Search -> R.string.capability_sub_custom_search
                CapabilityKind.Read -> R.string.capability_sub_custom_read
                CapabilityKind.Image -> R.string.capability_sub_custom_image
            }
        CapabilitySource.Sites -> when (capability) {
            CapabilityKind.Search -> R.string.capability_sub_search_sites
            CapabilityKind.Read -> R.string.capability_sub_read_sites
            CapabilityKind.Image -> R.string.capability_sub_image_sites
        }
    },
)

@Composable
private fun CapabilitySite.summary(capability: CapabilityKind): String {
    // 接管哪个操作由 CapabilityDetailState.operationFor 决定；这里只按同一规则挑展示文案。
    val operation = when (capability) {
        CapabilityKind.Image -> gallery ?: primary
        else -> primary ?: gallery
    }
    return if (capability == CapabilityKind.Image && gallery != null) {
        stringResource(R.string.capability_site_gallery_sub, gallery.name)
    } else {
        operation?.title.orEmpty()
    }
}

@Composable
private fun DeepSeekFields(form: CapabilityEndpointFormState) {
    val settings = form.settings
    val credentials = form.credentials
    CapabilityFormColumn {
        SettingsTextField(
            label = stringResource(R.string.capability_deepseek_base_url),
            value = settings.deepSeek.baseUrl,
            onChange = { form.edit(settings.copy(deepSeek = settings.deepSeek.copy(baseUrl = it.trim()))) },
        )
        SettingsTextField(
            label = stringResource(
                if (form.hasProviderDeepSeekKey) R.string.web_tools_api_key_optional
                else R.string.capability_api_key_required,
            ),
            value = credentials.deepSeekApiKey,
            secret = true,
            onChange = { form.editCredentials(credentials.copy(deepSeekApiKey = it.trim())) },
        )
    }
}

@Composable
private fun CustomFields(form: CapabilityEndpointFormState, capability: CapabilityKind) {
    val settings = form.settings
    val credentials = form.credentials
    val methods = WebHttpMethod.entries.map { it.name }
    if (capability == CapabilityKind.Search) {
        val config = settings.customSearch
        GlassDropdownPreference(
            title = stringResource(R.string.web_tools_http_method),
            items = methods,
            selectedIndex = config.method.ordinal,
            backdrop = currentGlassOverlayBackdrop(),
            onSelectedIndexChange = { index ->
                WebHttpMethod.entries.getOrNull(index)?.let { method ->
                    form.edit(settings.copy(customSearch = config.copy(method = method)))
                }
            },
        )
        CapabilityFormColumn {
            SettingsTextField(
                label = stringResource(R.string.web_tools_endpoint_url),
                value = config.url,
                onChange = { form.edit(settings.copy(customSearch = config.copy(url = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_api_key_optional),
                value = credentials.customSearchApiKey,
                secret = true,
                onChange = { form.editCredentials(credentials.copy(customSearchApiKey = it.trim())) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_custom_headers),
                value = config.headersText,
                singleLine = false,
                onChange = { form.edit(settings.copy(customSearch = config.copy(headersText = it))) },
            )
            // GET 不发请求体，模板显示出来也不会生效。
            if (config.method == WebHttpMethod.POST) {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_body_template),
                    value = config.bodyTemplate,
                    singleLine = false,
                    onChange = { form.edit(settings.copy(customSearch = config.copy(bodyTemplate = it))) },
                )
            }
            SettingsTextField(
                label = stringResource(R.string.web_tools_results_path),
                value = config.resultsPath,
                onChange = { form.edit(settings.copy(customSearch = config.copy(resultsPath = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_title_field),
                value = config.titleField,
                onChange = { form.edit(settings.copy(customSearch = config.copy(titleField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_url_field),
                value = config.urlField,
                onChange = { form.edit(settings.copy(customSearch = config.copy(urlField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_snippet_field),
                value = config.snippetField,
                onChange = { form.edit(settings.copy(customSearch = config.copy(snippetField = it.trim()))) },
            )
        }
    } else if (capability == CapabilityKind.Read) {
        val config = settings.customFetch
        GlassDropdownPreference(
            title = stringResource(R.string.web_tools_http_method),
            items = methods,
            selectedIndex = config.method.ordinal,
            backdrop = currentGlassOverlayBackdrop(),
            onSelectedIndexChange = { index ->
                WebHttpMethod.entries.getOrNull(index)?.let { method ->
                    form.edit(settings.copy(customFetch = config.copy(method = method)))
                }
            },
        )
        CapabilityFormColumn {
            SettingsTextField(
                label = stringResource(R.string.web_tools_endpoint_url),
                value = config.url,
                onChange = { form.edit(settings.copy(customFetch = config.copy(url = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_api_key_optional),
                value = credentials.customFetchApiKey,
                secret = true,
                onChange = { form.editCredentials(credentials.copy(customFetchApiKey = it.trim())) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_custom_headers),
                value = config.headersText,
                singleLine = false,
                onChange = { form.edit(settings.copy(customFetch = config.copy(headersText = it))) },
            )
            // GET 不发请求体，模板显示出来也不会生效。
            if (config.method == WebHttpMethod.POST) {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_body_template),
                    value = config.bodyTemplate,
                    singleLine = false,
                    onChange = { form.edit(settings.copy(customFetch = config.copy(bodyTemplate = it))) },
                )
            }
            SettingsTextField(
                label = stringResource(R.string.web_tools_content_field),
                value = config.contentField,
                onChange = { form.edit(settings.copy(customFetch = config.copy(contentField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_title_field),
                value = config.titleField,
                onChange = { form.edit(settings.copy(customFetch = config.copy(titleField = it.trim()))) },
            )
        }
    } else {
        val config = settings.customImage
        GlassDropdownPreference(
            title = stringResource(R.string.web_tools_http_method),
            items = methods,
            selectedIndex = config.method.ordinal,
            backdrop = currentGlassOverlayBackdrop(),
            onSelectedIndexChange = { index ->
                WebHttpMethod.entries.getOrNull(index)?.let { method ->
                    form.edit(settings.copy(customImage = config.copy(method = method)))
                }
            },
        )
        CapabilityFormColumn {
            SettingsTextField(
                label = stringResource(R.string.web_tools_endpoint_url),
                value = config.url,
                onChange = { form.edit(settings.copy(customImage = config.copy(url = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_api_key_optional),
                value = credentials.customImageApiKey,
                secret = true,
                onChange = { form.editCredentials(credentials.copy(customImageApiKey = it.trim())) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_custom_headers),
                value = config.headersText,
                singleLine = false,
                onChange = { form.edit(settings.copy(customImage = config.copy(headersText = it))) },
            )
            // GET 不发请求体，模板显示出来也不会生效。
            if (config.method == WebHttpMethod.POST) {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_body_template),
                    value = config.bodyTemplate,
                    singleLine = false,
                    onChange = { form.edit(settings.copy(customImage = config.copy(bodyTemplate = it))) },
                )
            }
            SettingsTextField(
                label = stringResource(R.string.web_tools_results_path),
                value = config.resultsPath,
                onChange = { form.edit(settings.copy(customImage = config.copy(resultsPath = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_image_field),
                value = config.imageField,
                onChange = { form.edit(settings.copy(customImage = config.copy(imageField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_thumb_field),
                value = config.thumbField,
                onChange = { form.edit(settings.copy(customImage = config.copy(thumbField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_page_field),
                value = config.pageField,
                onChange = { form.edit(settings.copy(customImage = config.copy(pageField = it.trim()))) },
            )
            SettingsTextField(
                label = stringResource(R.string.web_tools_title_field),
                value = config.titleField,
                onChange = { form.edit(settings.copy(customImage = config.copy(titleField = it.trim()))) },
            )
        }
    }
}
