package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CustomWebFetchConfig
import io.github.mangi.eta.data.model.CustomWebImageConfig
import io.github.mangi.eta.data.model.CustomWebSearchConfig
import io.github.mangi.eta.data.model.WebHttpMethod
import io.github.mangi.eta.ui.components.DialogActions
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
import top.yukonga.miuix.kmp.glass.GlassDialog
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
        CapabilityEndpointFormState(
            context = context,
            scope = scope,
            capability = capability,
            onEdited = { state.clearResult() },
            onEndpointCommitted = {
                // 生效接口变了：结果卡说的是上一份接口，来源快照里的"已配置"也是旧的。
                state.clearResult()
                state.refresh()
            },
        )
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
    // 表单里还没落盘（或已经落后于表单）时"测试连接"测的是磁盘上的旧配置：必须拦下来，不能替它背书。
    // 自定义接口还要多拦一条：探针按生效那份跑，正在编辑另一份时测出来根本不是表单里这份。
    val formNeedsSave = when (activeSource) {
        CapabilitySource.Custom -> form.saving || form.draftTestBlock != null
        CapabilitySource.DeepSeek -> form.saving || form.hasUnsavedChanges
        else -> false
    }
    // 拦下来的原因不同，提示不能都写成"先保存"：新建还没落盘是"先保存"，编辑的不是生效那份是"先设为生效"。
    val testBlockedTextRes = when {
        activeSource == CapabilitySource.Custom && form.draftTestBlock == EndpointDraftTestBlock.NotActive ->
            R.string.capability_endpoint_test_activate_first
        else -> R.string.capability_test_save_first
    }
    // 表单里这份没生效时要念出真正在跑的是谁；一份接口都没有时跑的是内置。
    val activeEndpointLabel = form.endpoints.firstOrNull { it.id == form.activeEndpointId }?.displayName()
        ?: stringResource(R.string.capability_row_builtin)
    val failure = state.failure
    val failureText = if (failure != null) failure.text() else null
    // 顶栏返回和系统返回手势走同一条路：有未保存草稿时先弹确认，确认后才真的离开。
    // 弹窗开着时返回先关弹窗，否则返回键在这一层什么都不会发生。
    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = form.pendingAction != null || form.deleteConfirmVisible || form.hasUnsavedChanges,
        onBackCompleted = {
            when {
                form.pendingAction != null -> form.cancelPendingAction()
                form.deleteConfirmVisible -> form.cancelDelete()
                else -> form.requestLeave()
            }
        },
    )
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

    ScaffoldPage(
        title = stringResource(capability.titleRes),
        // 顶栏返回也不能静默丢草稿：和返回手势一样先问一句。
        onBack = { if (form.hasUnsavedChanges) form.requestLeave() else onBack() },
        overlay = {
            val overlayBackdrop = currentGlassOverlayBackdrop()
            // 有未保存的草稿时点行 / 新建 / 返回：先在这里确认，草稿不能被静默覆盖。
            GlassDialog(
                show = form.pendingAction != null,
                backdrop = overlayBackdrop,
                title = stringResource(R.string.capability_endpoint_discard_title),
                summary = stringResource(
                    if (form.pendingAction == PendingEndpointAction.Leave) {
                        R.string.capability_endpoint_leave_message
                    } else {
                        R.string.capability_endpoint_discard_message
                    },
                ),
                onDismissRequest = { form.cancelPendingAction() },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.capability_endpoint_discard_confirm),
                    destructive = true,
                    onCancel = { form.cancelPendingAction() },
                    // 返回是唯一需要界面跟着走的动作，其余确认在状态层就执行完了。
                    onConfirm = { if (form.confirmPendingAction()) onBack() },
                )
            }
            GlassDialog(
                show = form.deleteConfirmVisible,
                backdrop = overlayBackdrop,
                title = stringResource(R.string.capability_endpoint_delete_confirm_title),
                // 名字与"删的是不是生效那份"都由状态层按列表同一套规则给，对话框不再自己拼。
                summary = form.deleteConfirmMessage,
                onDismissRequest = { form.cancelDelete() },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.action_delete),
                    destructive = true,
                    onCancel = { form.cancelDelete() },
                    onConfirm = { form.confirmDelete() },
                )
            }
        },
    ) {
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

        // 切来源失败也必须看得见：以前 failure 只在一个来源都没读出来时才渲染，
        // 点了没反应就只剩一个没变的圆点，用户不知道是失败还是没点上。
        if (failureText != null) {
            item(key = "source_failure") {
                CapabilityNotice(
                    text = failureText,
                    color = StatusError,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp),
                )
            }
        }

        if (activeSource != null && activeSource.hasEndpointForm()) {
            // 表单没读出来就不画配置区：读盘失败由表单区外的 readFailure 提示统一显示。
            if (form.loaded) {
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
                    // 标题先答"在改哪一份"：同一个能力下有多份接口时，只写分组名会让人以为改的就是生效那份。
                    SmallTitle(
                        when {
                            activeSource == CapabilitySource.DeepSeek -> stringResource(R.string.capability_row_deepseek)
                            form.isCreatingEndpoint -> stringResource(R.string.capability_endpoint_new)
                            else -> stringResource(
                                R.string.capability_endpoint_form_edit_title,
                                form.draft.displayName(),
                            )
                        },
                    )
                }
                if (activeSource == CapabilitySource.Custom) {
                    item(key = "endpoint_list") {
                        CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                            val endpoints = form.endpoints
                            endpoints.forEachIndexed { index, endpoint ->
                                // 高亮只认磁盘上生效的那份：新建时也不能全灭，否则用户以为没有接口在用。
                                val active = endpoint.id == form.activeEndpointId
                                CapabilityEndpointRow(
                                    hue = hue,
                                    title = endpoint.displayName(),
                                    summary = endpoint.displaySummary(),
                                    showDivider = index > 0,
                                    active = active,
                                    // 点行 = 载入表单，不写盘：只想看一眼备用接口，不该先把它切上去。
                                    onClick = { form.requestEdit(endpoint.id) },
                                    // 行尾胶囊才是写盘那一下。
                                    onActivate = { form.setActive(endpoint.id) },
                                )
                            }
                            // 还没落盘的那份在列表里没有位置：补一行，否则"正在新建"在列表上看不见。
                            if (form.isCreatingEndpoint) {
                                CapabilityEndpointRow(
                                    hue = hue,
                                    title = stringResource(R.string.capability_endpoint_draft_row),
                                    summary = form.draft.displaySummary(),
                                    showDivider = endpoints.isNotEmpty(),
                                    active = false,
                                    onClick = null,
                                )
                            }
                            CapabilityAddRow(
                                hue = hue,
                                text = stringResource(R.string.capability_endpoint_new),
                                showDivider = endpoints.isNotEmpty() || form.isCreatingEndpoint,
                                onClick = { form.requestCreate() },
                            )
                        }
                    }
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
                // 表单里这份没在跑（还没保存 / 编辑的是别的份 / 改动还没落盘）时点名现在生效的是谁：
                // "表单显示 B、列表亮 A"没有解释的话，用户会以为保存或切换出了问题。
                if (activeSource == CapabilitySource.Custom && !form.draftIsActive) {
                    item(key = "form_not_active") {
                        CapabilityNotice(
                            text = stringResource(
                                R.string.capability_endpoint_draft_not_active,
                                if (form.isCreatingEndpoint) {
                                    stringResource(R.string.capability_endpoint_draft_row)
                                } else {
                                    form.draft.displayName()
                                },
                                activeEndpointLabel,
                            ),
                            color = StatusWarning,
                            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 10.dp),
                        )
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
                // 还原只在真有东西可还原时出现：没有未保存修改时按下去什么都不会变。
                if (activeSource == CapabilitySource.Custom && form.hasEndpointDraftChanges) {
                    item(key = "form_revert") {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(top = 10.dp),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            CapabilityInlineAction(
                                text = stringResource(R.string.capability_action_revert),
                                hue = hue,
                                onClick = { form.revertDraft() },
                            )
                        }
                    }
                }
                item(key = "form_save") {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CapabilitySaveButton(
                            hue = hue,
                            text = stringResource(if (form.saving) R.string.speech_saving else R.string.speech_save),
                            saving = form.saving,
                            enabled = true,
                            onClick = {
                                testBlocked = false
                                // 保存成功再真正切换来源：自定义接口的地址校验在 select() 里也会做一次。
                                when (activeSource) {
                                    CapabilitySource.DeepSeek ->
                                        form.saveDeepSeek { state.select(CapabilitySource.DeepSeek) }
                                    CapabilitySource.Custom ->
                                        form.saveEndpoint { state.select(CapabilitySource.Custom) }
                                    else -> Unit
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        // 删除只对已保存的那份有意义：新建中的草稿没有可删的落盘记录。
                        if (activeSource == CapabilitySource.Custom && form.canDelete) {
                            CapabilityDeleteButton(
                                hue = StatusError,
                                text = stringResource(R.string.action_delete),
                                saving = false,
                                enabled = !form.saving,
                                onClick = { form.requestDelete() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        // 表单状态提示放在表单区外面：删掉最后一份接口会顺手把来源退回内置，
        // 提示若跟着表单一起消失，用户就不知道刚才那次删除到底成功了没有。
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
                    text = stringResource(testBlockedTextRes),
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
    val draft = form.draft
    val methods = WebHttpMethod.entries.map { it.name }
    GlassDropdownPreference(
        title = stringResource(R.string.web_tools_http_method),
        items = methods,
        selectedIndex = draft.method.ordinal,
        backdrop = currentGlassOverlayBackdrop(),
        onSelectedIndexChange = { index ->
            WebHttpMethod.entries.getOrNull(index)?.let { method ->
                form.editEndpoint { it.copy(method = method) }
            }
        },
    )
    CapabilityFormColumn {
        SettingsTextField(
            label = stringResource(R.string.capability_endpoint_name),
            value = draft.name,
            onChange = { name -> form.editEndpoint { it.copy(name = name) } },
        )
        SettingsTextField(
            label = stringResource(R.string.web_tools_endpoint_url),
            value = draft.url,
            onChange = { url -> form.editEndpoint { it.copy(url = url) } },
        )
        SettingsTextField(
            label = stringResource(R.string.web_tools_api_key_optional),
            value = form.draftApiKey,
            secret = true,
            onChange = { key -> form.editEndpointApiKey(key) },
        )
        SettingsTextField(
            label = stringResource(R.string.web_tools_custom_headers),
            value = draft.headersText,
            singleLine = false,
            onChange = { headers -> form.editEndpoint { it.copy(headersText = headers) } },
        )
        // GET 不发请求体，模板显示出来也不会生效。
        if (draft.method == WebHttpMethod.POST) {
            SettingsTextField(
                label = stringResource(R.string.web_tools_body_template),
                value = draft.bodyTemplate,
                singleLine = false,
                onChange = { body -> form.editEndpoint { it.copy(bodyTemplate = body) } },
            )
        }
        // 每种能力只画自己真正会解析的那几个字段；其余字段留着上一份接口的值，不在这里改。
        // 留空 = 用该能力的默认值，所以每个字段都把默认值写在下面：值取数据层常量，界面不抄第二份。
        when (capability) {
            CapabilityKind.Search -> {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_results_path),
                    value = draft.resultsPath,
                    placeholder = CustomWebSearchConfig.DEFAULT_RESULTS_PATH,
                    onChange = { path -> form.editEndpoint { it.copy(resultsPath = path) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_title_field),
                    value = draft.titleField,
                    placeholder = CustomWebSearchConfig.DEFAULT_TITLE_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_url_field),
                    value = draft.urlField,
                    placeholder = CustomWebSearchConfig.DEFAULT_URL_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(urlField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_snippet_field),
                    value = draft.snippetField,
                    placeholder = CustomWebSearchConfig.DEFAULT_SNIPPET_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(snippetField = field) } },
                )
            }
            CapabilityKind.Read -> {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_content_field),
                    value = draft.contentField,
                    placeholder = CustomWebFetchConfig.DEFAULT_CONTENT_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(contentField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_title_field),
                    value = draft.titleField,
                    placeholder = CustomWebFetchConfig.DEFAULT_TITLE_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                )
            }
            CapabilityKind.Image -> {
                SettingsTextField(
                    label = stringResource(R.string.web_tools_results_path),
                    value = draft.resultsPath,
                    placeholder = CustomWebImageConfig.DEFAULT_RESULTS_PATH,
                    onChange = { path -> form.editEndpoint { it.copy(resultsPath = path) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_image_field),
                    value = draft.imageField,
                    placeholder = CustomWebImageConfig.DEFAULT_IMAGE_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(imageField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_thumb_field),
                    value = draft.thumbField,
                    placeholder = CustomWebImageConfig.DEFAULT_THUMB_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(thumbField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_page_field),
                    value = draft.pageField,
                    placeholder = CustomWebImageConfig.DEFAULT_PAGE_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(pageField = field) } },
                )
                SettingsTextField(
                    label = stringResource(R.string.web_tools_title_field),
                    value = draft.titleField,
                    placeholder = CustomWebImageConfig.DEFAULT_TITLE_FIELD,
                    onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                )
            }
        }
    }
}
