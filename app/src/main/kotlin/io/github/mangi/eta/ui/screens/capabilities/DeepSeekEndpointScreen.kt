package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.DeepSeekWebConfig
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaText

/**
 * DeepSeek 设置：只有地址与密钥。
 *
 * 它与一份自定义接口的区别在于后端是内置实现，密钥可以留空复用模型提供商里的那把，
 * 所以校验与写盘都走 [CapabilityEndpointFormState.saveDeepSeek]，界面不重复判定。
 */
@Composable
internal fun DeepSeekEndpointScreen(
    capability: CapabilityKind,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hue = capability.hue()
    val probeKeyword = stringResource(R.string.capability_test_probe_keyword)
    val probe = remember(capability) { CapabilityDetailState(context, scope, capability) }
    var testBlockedRes by remember(capability) { mutableStateOf<Int?>(null) }
    var discardConfirmVisible by remember(capability) { mutableStateOf(false) }
    val form = remember(capability) {
        CapabilityEndpointFormState(
            context = context,
            scope = scope,
            capability = capability,
            onEdited = {
                probe.clearResult()
                testBlockedRes = null
            },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, form) {
        val observer = LifecycleEventObserver { _, event ->
            // 密钥也可能在模型提供商页面里被改过；回来必须重读，否则保存会写回旧地址。
            if (event == Lifecycle.Event.ON_RESUME) form.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = form.hasUnsavedChanges || discardConfirmVisible,
        // 弹窗开着时返回先关弹窗，否则这一层按下去什么都不发生。
        onBackCompleted = { discardConfirmVisible = !discardConfirmVisible },
    )
    val loadingVisible = rememberEtaDelayedLoading(!form.loaded)

    EtaScaffoldPage(
        title = stringResource(R.string.capability_row_deepseek),
        onBack = {
            // 写盘飞行中按返回什么都不做：此时既不该弹"未保存"，也不该直接丢掉正在写的结果。
            when {
                form.saving -> Unit
                form.hasUnsavedChanges -> discardConfirmVisible = true
                else -> onBack()
            }
        },
        overlay = {
            EtaConfirmDialog(
                show = discardConfirmVisible,
                title = stringResource(R.string.capability_endpoint_discard_title),
                description = stringResource(R.string.capability_endpoint_leave_message),
                confirmText = stringResource(R.string.capability_endpoint_discard_confirm),
                destructive = true,
                onConfirm = {
                    discardConfirmVisible = false
                    onBack()
                },
                onDismiss = { discardConfirmVisible = false },
            )
        },
    ) {
        if (!form.loaded && form.readFailure == null) {
            if (loadingVisible) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = EtaSpacing.xxxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator()
                    }
                }
            }
            return@EtaScaffoldPage
        }
        if (!form.loaded) {
            // 设置读不出来时不给表单：拿默认值填出来的界面一保存就把磁盘上的真配置盖掉了。
            item(key = "load_failure") {
                EtaEmptyState(
                    title = form.readFailure.orEmpty(),
                    icon = Icons.Rounded.ErrorOutline,
                )
            }
            return@EtaScaffoldPage
        }

        item(key = "connection_title") {
            EtaSectionHeader(text = stringResource(R.string.capability_section_connection))
        }
        item(key = "connection_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding)) {
                CapabilityFormColumn {
                    CapabilityField(
                        label = stringResource(R.string.capability_field_address),
                        value = form.settings.deepSeek.baseUrl,
                        placeholder = DeepSeekWebConfig.DEFAULT_BASE_URL,
                        mono = true,
                        onChange = { url ->
                            form.edit(
                                form.settings.copy(
                                    deepSeek = form.settings.deepSeek.copy(baseUrl = url.trim()),
                                ),
                            )
                        },
                    )
                    CapabilitySecretField(
                        // 标签只写 API Key；占位符直接给真实格式（DeepSeek 的 key 以 sk- 开头），
                        // 一眼就知道该粘什么，不用再加一句说明。
                        label = stringResource(R.string.capability_field_key),
                        placeholder = stringResource(R.string.capability_placeholder_deepseek_key),
                        value = form.credentials.deepSeekApiKey,
                        onChange = { key ->
                            form.editCredentials(form.credentials.copy(deepSeekApiKey = key.trim()))
                        },
                    )
                    // 清空密钥后运行时会回落到模型提供商那把：不说清楚，用户会以为"清不掉"。
                    if (form.credentials.deepSeekApiKey.isBlank()) {
                        EtaText(
                            stringResource(
                                if (form.providerDeepSeekAvailable) {
                                    R.string.capability_deepseek_uses_provider_key
                                } else {
                                    R.string.capability_deepseek_key_missing_note
                                },
                            ),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                            modifier = Modifier.padding(vertical = EtaSpacing.s),
                        )
                    }
                }
            }
        }

        form.readFailure?.let { message ->
            item(key = "read_failure") {
                CapabilityNotice(
                    text = message,
                    tone = EtaInfoTone.Danger,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                )
            }
        }
        form.conflict?.let { message ->
            item(key = "conflict") {
                CapabilityNotice(
                    text = message,
                    tone = EtaInfoTone.Warning,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                )
            }
        }
        testBlockedRes?.let { res ->
            item(key = "test_blocked") {
                CapabilityNotice(
                    text = stringResource(res),
                    tone = EtaInfoTone.Warning,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                )
            }
        }
        form.message?.let { message ->
            item(key = "message") {
                if (form.messageIsError) {
                    CapabilityNotice(
                        text = message,
                        tone = EtaInfoTone.Danger,
                        modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                    )
                } else {
                    EtaInfoBar(
                        text = message,
                        tone = EtaInfoTone.Success,
                        modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.s),
                    )
                }
            }
        }

        item(key = "actions") {
            Row(
                modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.l),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
            ) {
                CapabilitySaveButton(
                    hue = hue,
                    text = stringResource(R.string.speech_save),
                    loadingText = stringResource(R.string.speech_saving),
                    saving = form.saving,
                    enabled = true,
                    onClick = { form.saveDeepSeek { testBlockedRes = null } },
                    modifier = Modifier.weight(1f),
                )
                CapabilityTestButton(
                    text = stringResource(R.string.capability_test_connection),
                    loadingText = stringResource(R.string.page_testing_f43705),
                    testing = probe.testing,
                    enabled = !form.saving && !probe.testing,
                    onClick = {
                        if (form.hasUnsavedChanges) {
                            probe.clearResult()
                            testBlockedRes = R.string.capability_test_save_first
                        } else {
                            testBlockedRes = null
                            probe.test(probeKeyword, CapabilitySource.DeepSeek)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        probe.result?.let { outcome ->
            item(key = "result") {
                CapabilityResultCard(
                    result = outcome.result,
                    sourceLabel = stringResource(R.string.capability_row_deepseek),
                    testedAtEpochMs = outcome.testedAtEpochMs,
                    hint = outcome.failure?.text() ?: outcome.result.hint,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.l),
                )
            }
        }
    }
}
