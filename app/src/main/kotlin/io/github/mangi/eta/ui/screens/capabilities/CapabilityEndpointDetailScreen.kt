package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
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
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 自定义接口详情：一屏只编辑一份接口。
 *
 * 列表页不再内嵌表单，所以这里承担全部字段与动作——保存、测试连接、删除（仅已保存的接口）。
 */
@Composable
internal fun CapabilityEndpointDetailScreen(
    capability: CapabilityKind,
    endpointId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hue = capability.hue
    val probeKeyword = stringResource(R.string.capability_test_probe_keyword)
    // 测试走列表页同一台状态机：探针打的是磁盘上生效的那份，另写一套只会两处判定不一致。
    val probe = remember(capability, endpointId) { CapabilityDetailState(context, scope, capability) }
    var testBlockedRes by remember(capability, endpointId) { mutableStateOf<Int?>(null) }
    var methodPickerVisible by remember(capability, endpointId) { mutableStateOf(false) }
    var discardConfirmVisible by remember(capability, endpointId) { mutableStateOf(false) }
    val form = remember(capability, endpointId) {
        CapabilityEndpointFormState(
            context = context,
            scope = scope,
            capability = capability,
            initialEndpointId = endpointId,
            onEdited = {
                // 字段一动，上一次测试连接的结论就过期了：它说的是旧地址/旧密钥。
                probe.clearResult()
                testBlockedRes = null
            },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, form) {
        val observer = LifecycleEventObserver { _, event ->
            // 接口也可能被模型工具在别处改过；回来必须重读，否则保存会覆盖掉那边的新值。
            if (event == Lifecycle.Event.ON_RESUME) form.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 顶栏返回和系统返回手势走同一条路：有未保存草稿时先弹确认，确认后才真的离开。
    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = form.deleteConfirmVisible ||
            methodPickerVisible ||
            discardConfirmVisible ||
            form.hasUnsavedChanges,
        onBackCompleted = {
            when {
                form.deleteConfirmVisible -> form.cancelDelete()
                methodPickerVisible -> methodPickerVisible = false
                discardConfirmVisible -> discardConfirmVisible = false
                else -> discardConfirmVisible = true
            }
        },
    )
    // 读盘完成前先按"接口"占位：编辑已有接口时闪现「新建接口」会让人以为点错了。
    val title = when {
        form.draft.id.isNotEmpty() -> form.draft.displayName()
        form.loaded || endpointId == null -> stringResource(R.string.capability_endpoint_new)
        else -> stringResource(R.string.capability_endpoint_detail_title)
    }
    val draft = form.draft

    ScaffoldPage(
        title = title,
        onBack = {
            // 写盘飞行中按返回什么都不做：此时既不该弹"未保存"，也不该直接丢掉正在写的结果。
            when {
                form.saving -> Unit
                form.hasUnsavedChanges -> discardConfirmVisible = true
                else -> onBack()
            }
        },
        overlay = {
            val backdrop = currentGlassOverlayBackdrop()
            GlassDialog(
                show = discardConfirmVisible,
                backdrop = backdrop,
                title = stringResource(R.string.capability_endpoint_discard_title),
                summary = stringResource(R.string.capability_endpoint_leave_message),
                onDismissRequest = { discardConfirmVisible = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.capability_endpoint_discard_confirm),
                    destructive = true,
                    onCancel = { discardConfirmVisible = false },
                    onConfirm = {
                        discardConfirmVisible = false
                        onBack()
                    },
                )
            }
            GlassDialog(
                show = form.deleteConfirmVisible,
                backdrop = backdrop,
                title = stringResource(R.string.capability_endpoint_delete_confirm_title),
                // 名字与"删的是不是生效那份"都由状态层按列表同一套规则给，对话框不再自己拼。
                summary = form.deleteConfirmMessage,
                onDismissRequest = { form.cancelDelete() },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.action_delete),
                    destructive = true,
                    onCancel = { form.cancelDelete() },
                    onConfirm = { form.confirmDelete(onDeleted = onBack) },
                )
            }
            GlassDialog(
                show = methodPickerVisible,
                backdrop = backdrop,
                title = stringResource(R.string.web_tools_http_method),
                onDismissRequest = { methodPickerVisible = false },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    WebHttpMethod.entries.forEach { method ->
                        GlassDialogButton(
                            onClick = {
                                methodPickerVisible = false
                                form.editEndpoint { it.copy(method = method) }
                            },
                            role = if (method == draft.method) {
                                GlassDialogButtonRole.Primary
                            } else {
                                GlassDialogButtonRole.Normal
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = method.name,
                                style = MiuixTheme.textStyles.button,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            // 删除只成功了一半：接口已经不在盘上，密钥还留着。这是结论不是选择，
            // 所以只有一个按钮，按掉就回列表——这一页要编辑的那份已经不存在了。
            GlassDialog(
                show = form.deletePartialNotice != null,
                backdrop = backdrop,
                title = stringResource(R.string.capability_endpoint_delete_confirm_title),
                summary = form.deletePartialNotice.orEmpty(),
                onDismissRequest = {
                    form.dismissDeletePartialNotice()
                    onBack()
                },
            ) {
                GlassDialogButton(
                    onClick = {
                        form.dismissDeletePartialNotice()
                        onBack()
                    },
                    role = GlassDialogButtonRole.Primary,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.action_done),
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) {
        if (!form.loaded && form.readFailure == null) {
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
        if (!form.loaded) {
            // 设置都读不出来时不给表单：拿默认值填出来的界面一保存就把磁盘上的真配置盖掉了。
            item(key = "load_failure") {
                ListEmptyState(
                    title = form.readFailure.orEmpty(),
                    icon = Icons.Rounded.ErrorOutline,
                )
            }
            return@ScaffoldPage
        }

        item(key = "connection_title") {
            SmallTitle(stringResource(R.string.capability_section_connection))
        }
        item(key = "connection_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = 12.dp)) {
                CapabilityFormColumn {
                    CapabilityField(
                        label = stringResource(R.string.capability_endpoint_name),
                        value = draft.name,
                        onChange = { name -> form.editEndpoint { it.copy(name = name) } },
                    )
                    CapabilityField(
                        label = stringResource(R.string.capability_field_address),
                        value = draft.url,
                        mono = true,
                        onChange = { url -> form.editEndpoint { it.copy(url = url) } },
                    )
                    CapabilitySecretField(
                        // 接口名在标题上；密钥是选填，占位符写明"选填"就够，不再加说明句。
                        label = stringResource(R.string.capability_field_key),
                        placeholder = stringResource(R.string.capability_field_optional),
                        value = form.draftApiKey,
                        onChange = { key -> form.editEndpointApiKey(key) },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CapabilityChoiceField(
                            label = stringResource(R.string.web_tools_http_method),
                            value = draft.method.name,
                            onClick = { methodPickerVisible = true },
                            modifier = Modifier.weight(1f),
                        )
                        CapabilityField(
                            label = stringResource(R.string.capability_field_headers),
                            value = draft.headersText,
                            placeholder = stringResource(R.string.capability_field_optional),
                            mono = true,
                            singleLine = false,
                            onChange = { headers -> form.editEndpoint { it.copy(headersText = headers) } },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // GET 不发请求体，模板显示出来也不会生效。
                    if (draft.method == WebHttpMethod.POST) {
                        CapabilityField(
                            label = stringResource(R.string.capability_field_body),
                            value = draft.bodyTemplate,
                            // 留空 = 用该能力的默认模板；默认值只在数据层常量里存一份。
                            placeholder = when (capability) {
                                CapabilityKind.Search -> CustomWebSearchConfig.DEFAULT_BODY_TEMPLATE
                                CapabilityKind.Read -> CustomWebFetchConfig.DEFAULT_BODY_TEMPLATE
                                CapabilityKind.Image -> CustomWebImageConfig.DEFAULT_BODY_TEMPLATE
                            },
                            mono = true,
                            singleLine = false,
                            onChange = { body -> form.editEndpoint { it.copy(bodyTemplate = body) } },
                        )
                    }
                }
            }
        }

        item(key = "mapping_title") {
            SmallTitle(stringResource(R.string.capability_section_mapping))
        }
        item(key = "mapping_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = 12.dp)) {
                CapabilityFormColumn {
                    CapabilityMappingFields(capability = capability, form = form)
                }
            }
        }

        form.readFailure?.let { message ->
            item(key = "read_failure") {
                CapabilityNotice(
                    text = message,
                    color = StatusError,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp),
                )
            }
        }
        form.conflict?.let { message ->
            item(key = "conflict") {
                CapabilityNotice(
                    text = message,
                    color = StatusWarning,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp),
                )
            }
        }
        testBlockedRes?.let { res ->
            item(key = "test_blocked") {
                CapabilityNotice(
                    text = stringResource(res),
                    color = StatusWarning,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp),
                )
            }
        }
        form.message?.let { message ->
            item(key = "message") {
                if (form.messageIsError) {
                    CapabilityNotice(
                        text = message,
                        color = StatusError,
                        modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp),
                    )
                } else {
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp, lineHeight = 18.sp),
                        color = StatusSuccess,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp),
                    )
                }
            }
        }

        item(key = "actions") {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp).padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CapabilitySaveButton(
                    hue = hue,
                    text = stringResource(if (form.saving) R.string.speech_saving else R.string.speech_save),
                    saving = form.saving,
                    enabled = true,
                    onClick = {
                        form.saveEndpoint {
                            // 保存成功只是草稿进盘：这里不清结果卡，否则刚存完想看效果得再点一次测试。
                            testBlockedRes = null
                        }
                    },
                )
                CapabilityTestButton(
                    text = stringResource(R.string.capability_test_connection),
                    testing = probe.testing,
                    enabled = !form.saving && !probe.testing,
                    onClick = {
                        val block = form.draftTestBlock
                        if (block == null) {
                            testBlockedRes = null
                            probe.test(probeKeyword, CapabilitySource.Custom)
                        } else {
                            probe.clearResult()
                            testBlockedRes = when (block) {
                                EndpointDraftTestBlock.NotActive ->
                                    R.string.capability_endpoint_test_activate_first
                                else -> R.string.capability_test_save_first
                            }
                        }
                    },
                )
                // 删除只对已保存的那份有意义：新建中的草稿没有可删的落盘记录。
                if (form.canDelete) {
                    CapabilityDeleteButton(
                        text = stringResource(R.string.action_delete),
                        saving = false,
                        enabled = !form.saving,
                        onClick = { form.requestDelete() },
                    )
                }
            }
        }
        probe.result?.let { outcome ->
            item(key = "result") {
                CapabilityResultCard(
                    result = outcome.result,
                    sourceLabel = form.draft.displayName(),
                    testedAtEpochMs = outcome.testedAtEpochMs,
                    hint = outcome.failure?.text() ?: outcome.result.hint,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = 14.dp),
                )
            }
        }
    }
}

/** 只有这个能力真正会解析的字段才出现在页面上；留空即用默认值，默认值取数据层常量当占位符。 */
@Composable
private fun CapabilityMappingFields(
    capability: CapabilityKind,
    form: CapabilityEndpointFormState,
) {
    when (capability) {
        CapabilityKind.Search -> {
            CapabilityFieldRow(
                first = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_results_path),
                        value = form.draft.resultsPath,
                        placeholder = CustomWebSearchConfig.DEFAULT_RESULTS_PATH,
                        mono = true,
                        onChange = { path -> form.editEndpoint { it.copy(resultsPath = path) } },
                    )
                },
                second = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_title),
                        value = form.draft.titleField,
                        placeholder = CustomWebSearchConfig.DEFAULT_TITLE_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                    )
                },
            )
            CapabilityFieldRow(
                first = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_link),
                        value = form.draft.urlField,
                        placeholder = CustomWebSearchConfig.DEFAULT_URL_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(urlField = field) } },
                    )
                },
                second = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_snippet),
                        value = form.draft.snippetField,
                        placeholder = CustomWebSearchConfig.DEFAULT_SNIPPET_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(snippetField = field) } },
                    )
                },
            )
        }

        CapabilityKind.Read -> CapabilityFieldRow(
            first = {
                CapabilityField(
                    label = stringResource(R.string.capability_field_content),
                    value = form.draft.contentField,
                    // 留空在运行时是"直接取响应原文"，把 content 当占位符会让人以为留空就等于它。
                    placeholder = stringResource(R.string.capability_field_content_raw),
                    mono = true,
                    onChange = { field -> form.editEndpoint { it.copy(contentField = field) } },
                )
            },
            second = {
                CapabilityField(
                    label = stringResource(R.string.capability_field_title),
                    value = form.draft.titleField,
                    placeholder = CustomWebFetchConfig.DEFAULT_TITLE_FIELD,
                    mono = true,
                    onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                )
            },
        )

        CapabilityKind.Image -> {
            CapabilityFieldRow(
                first = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_results_path),
                        value = form.draft.resultsPath,
                        placeholder = CustomWebImageConfig.DEFAULT_RESULTS_PATH,
                        mono = true,
                        onChange = { path -> form.editEndpoint { it.copy(resultsPath = path) } },
                    )
                },
                second = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_image),
                        value = form.draft.imageField,
                        placeholder = CustomWebImageConfig.DEFAULT_IMAGE_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(imageField = field) } },
                    )
                },
            )
            CapabilityFieldRow(
                first = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_thumb),
                        value = form.draft.thumbField,
                        placeholder = CustomWebImageConfig.DEFAULT_THUMB_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(thumbField = field) } },
                    )
                },
                second = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_page),
                        value = form.draft.pageField,
                        placeholder = CustomWebImageConfig.DEFAULT_PAGE_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(pageField = field) } },
                    )
                },
            )
            CapabilityFieldRow(
                first = {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_title),
                        value = form.draft.titleField,
                        placeholder = CustomWebImageConfig.DEFAULT_TITLE_FIELD,
                        mono = true,
                        onChange = { field -> form.editEndpoint { it.copy(titleField = field) } },
                    )
                },
            )
        }
    }
}
