package io.github.mangi.eta.ui.screens.capabilities

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader

/**
 * 三张能力二级页共用：只做三件事——选来源、测试连接、看结果。
 *
 * 来源的配置表单不在这一页：点行尾箭头进详情页改，列表因此不需要草稿、保存与冲突提示。
 */
@Composable
internal fun CapabilityDetailScreen(
    capability: CapabilityKind,
    onBack: () -> Unit,
    onCreateSite: () -> Unit,
    onEditEndpoint: (String?) -> Unit,
    onEditDeepSeek: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(capability) { CapabilityDetailState(context, scope, capability) }
    val hue = capability.hue()
    val probeKeyword = stringResource(R.string.capability_test_probe_keyword)
    // 点下去立刻高亮，落盘在后：rows 要等磁盘重读才变，不先记一笔的话点完这一行毫无反应。
    var pendingRow by remember(capability) { mutableStateOf<CapabilityRowUi?>(null) }
    LaunchedEffect(state.rows, state.failure) {
        val pending = pendingRow ?: return@LaunchedEffect
        val current = state.rows.firstOrNull { it.kind == pending.kind && it.id == pending.id }
        // 落盘成功（磁盘说它已选中）、失败（磁盘回滚）或这一行已经不在了，都不该继续假装选中。
        if (current == null || current.selected || state.failure != null) pendingRow = null
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state) {
        val observer = LifecycleEventObserver { _, event ->
            // 配置与站点登录都发生在别的页面；回来必须重读，否则「未配置」和登录态都是旧的。
            if (event == Lifecycle.Event.ON_RESUME) state.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val failure = state.failure
    val failureText = if (failure != null) failure.text() else null
    val loadingVisible = rememberEtaDelayedLoading(!state.loaded)

    EtaScaffoldPage(
        title = stringResource(capability.titleRes),
        onBack = onBack,
    ) {
        if (!state.loaded) {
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
        // 首次加载失败才整页报错；回到前台时的重读失败只补一条提示，别把已显示的内容藏掉。
        if (failureText != null && state.rows.isEmpty()) {
            item(key = "failure") {
                EtaEmptyState(title = failureText, icon = Icons.Rounded.ErrorOutline)
            }
            return@EtaScaffoldPage
        }

        item(key = "source_title") { EtaSectionHeader(text = stringResource(R.string.capability_section_source)) }
        item(key = "source_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding)) {
                state.rows.forEachIndexed { index, row ->
                    val selected = pendingRow
                        ?.let { it.kind == row.kind && it.id == row.id }
                        ?: row.selected
                    val tag = rowTag(row)
                    CapabilitySourceRow(
                        hue = hue,
                        title = rowName(row, capability),
                        summary = rowSummary(row, capability),
                        selected = selected,
                        showDivider = index > 0,
                        tag = tag?.first,
                        tagStyle = tag?.second ?: CapabilityTagStyle.Muted,
                        // 有配置项的行一直显示箭头：点行=切换，点箭头=进详情，两个动作分开。
                        chevron = row.hasChevron,
                        onChevronClick = {
                            when (row.kind) {
                                CapabilityRowKind.DeepSeek -> onEditDeepSeek()
                                CapabilityRowKind.Custom -> onEditEndpoint(row.id)
                                else -> Unit
                            }
                        },
                        onClick = {
                            // 点行只切换；缺密钥/缺地址由"未配置"标签提示，运行时再报明确错误。
                            // 要改配置点行尾箭头，不进这里。
                            if (!row.selected) pendingRow = row
                            state.selectRow(row)
                        },
                    )
                }
                CapabilityAddRow(
                    hue = hue,
                    text = stringResource(R.string.capability_endpoint_new),
                    showDivider = state.rows.isNotEmpty(),
                    onClick = { onEditEndpoint(null) },
                )
            }
        }

        // 站点接管单独一组：它能接管哪个操作由站点自己声明，和接口不是同一种来源。
        if (state.sites.isNotEmpty() || capability == CapabilityKind.Image) {
            item(key = "sites_title") { EtaSectionHeader(text = stringResource(R.string.capability_section_sites)) }
            item(key = "sites_group") {
                CapabilityGroup(modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding)) {
                    state.sites.forEachIndexed { index, site ->
                        CapabilitySourceRow(
                            hue = hue,
                            title = site.name,
                            summary = site.summary(capability),
                            selected = site.id == state.selectedSiteId,
                            showDivider = index > 0,
                            tag = when {
                                !site.enabled -> stringResource(R.string.status_disabled)
                                site.loggedIn -> stringResource(R.string.sites_login_state)
                                else -> stringResource(R.string.sites_logout_state)
                            },
                            tagStyle = when {
                                !site.enabled -> CapabilityTagStyle.Warning
                                site.loggedIn -> CapabilityTagStyle.Success
                                else -> CapabilityTagStyle.Muted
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

        // 切来源失败也必须看得见：点了没反应、圆点不动，用户分不清是失败还是没点上。
        if (failureText != null) {
            item(key = "failure_notice") {
                CapabilityNotice(
                    text = failureText,
                    tone = EtaInfoTone.Danger,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                )
            }
        }
        state.warnings.forEachIndexed { index, warning ->
            item(key = "warning_$index") {
                CapabilityNotice(
                    text = warning,
                    tone = EtaInfoTone.Warning,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.m),
                )
            }
        }

        val source = state.selectedSource
        item(key = "test") {
            CapabilityTestButton(
                text = stringResource(
                    if (state.testing) R.string.page_testing_f43705 else R.string.capability_test_connection,
                ),
                testing = state.testing,
                enabled = source != null && !state.testing,
                onClick = { source?.let { state.test(probeKeyword, it) } },
                modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.l),
            )
        }
        state.result?.let { outcome ->
            item(key = "result") {
                CapabilityResultCard(
                    result = outcome.result,
                    sourceLabel = outcome.sourceLabel(capability, state.rows),
                    testedAtEpochMs = outcome.testedAtEpochMs,
                    hint = outcome.failure?.text() ?: outcome.result.hint,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(top = EtaSpacing.l),
                )
            }
        }
    }
}

/** 内置行的名称：同一个来源枚举被三个能力共用，名字必须按能力分开取。 */
@Composable
private fun rowName(row: CapabilityRowUi, capability: CapabilityKind): String = when (row.kind) {
    CapabilityRowKind.Builtin -> stringResource(
        when (capability) {
            CapabilityKind.Search -> R.string.capability_row_builtin_search
            CapabilityKind.Read -> R.string.capability_row_builtin_read
            CapabilityKind.Image -> R.string.capability_row_builtin_images
        },
    )
    CapabilityRowKind.DeepSeek -> stringResource(R.string.capability_row_deepseek)
    else -> row.name
}

@Composable
private fun rowSummary(row: CapabilityRowUi, capability: CapabilityKind): String = when (row.kind) {
    CapabilityRowKind.Builtin -> stringResource(builtinSummaryRes(capability))
    CapabilityRowKind.DeepSeek -> stringResource(R.string.capability_sub_deepseek)
    // 自定义接口的一行事实是 host：整条地址带占位符和查询串，会被省略号吃光。
    else -> row.host
}

@StringRes
private fun builtinSummaryRes(capability: CapabilityKind): Int = when (capability) {
    CapabilityKind.Search -> R.string.capability_sub_search_bing
    CapabilityKind.Read -> R.string.capability_sub_builtin_read
    CapabilityKind.Image -> R.string.capability_sub_image_bing
}

/**
 * 行尾标签：内置恒为「内置」，未配置优先于生效，其余只在生效时给胶囊。
 *
 * 未配置的行被选中时也得说"未配置"：它确实在跑（会失败），但缺的东西还没填。
 */
@Composable
private fun rowTag(row: CapabilityRowUi): Pair<String, CapabilityTagStyle>? = when {
    row.kind == CapabilityRowKind.Builtin ->
        stringResource(R.string.capability_state_builtin) to CapabilityTagStyle.Muted
    !row.configured ->
        stringResource(R.string.capability_state_unconfigured) to CapabilityTagStyle.Warning
    row.selected ->
        stringResource(R.string.capability_endpoint_active_tag) to CapabilityTagStyle.Chip
    else -> null
}

/**
 * 结果卡的「来源」：说清这次测的到底是哪一份。
 *
 * 自定义接口有多份时只写「自定义接口」等于没说，优先念出磁盘上生效那份的名字。
 */
@Composable
private fun CapabilityTestOutcome.sourceLabel(
    capability: CapabilityKind,
    rows: List<CapabilityRowUi>,
): String = when (source) {
    CapabilitySource.Sites -> siteLabel
        ?.let { stringResource(R.string.capability_tile_source_taken, it) }
        ?: stringResource(R.string.capability_row_sites)
    CapabilitySource.Custom -> rows
        .firstOrNull { it.kind == CapabilityRowKind.Custom && it.selected }
        ?.name
        ?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.capability_row_custom)
    CapabilitySource.DeepSeek -> stringResource(R.string.capability_row_deepseek)
    CapabilitySource.BuiltinBing, CapabilitySource.BuiltinRead -> stringResource(
        when (capability) {
            CapabilityKind.Search -> R.string.capability_row_builtin_search
            CapabilityKind.Read -> R.string.capability_row_builtin_read
            CapabilityKind.Image -> R.string.capability_row_builtin_images
        },
    )
}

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
