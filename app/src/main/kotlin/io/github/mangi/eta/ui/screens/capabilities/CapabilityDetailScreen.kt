package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 三张二级页共用：来源单选、搜图站点列表、测试连接与结果卡。 */
@Composable
internal fun CapabilityDetailScreen(
    capability: CapabilityKind,
    onBack: () -> Unit,
    onOpenWebToolsSettings: () -> Unit,
    onOpenSites: () -> Unit,
    onCreateSite: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(capability) { CapabilityDetailState(context, scope, capability) }
    val hue = capability.hue
    val probeKeyword = stringResource(R.string.capability_test_probe_keyword)
    val sample = sampleResultFor(capability)
    val configureDescription = stringResource(R.string.capability_configure)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, state) {
        val observer = LifecycleEventObserver { _, event ->
            // 配置页回到这里要立刻看到「未配置」消失，站点登录态同理。
            if (event == Lifecycle.Event.ON_RESUME) state.refresh()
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
        val failure = state.failure
        // 首次加载失败才整页报错；回到前台时的重读失败只补一条提示，别把已显示的内容藏掉。
        if (failure != null && state.sources.isEmpty()) {
            item(key = "failure") {
                ListEmptyState(
                    title = stringResource(R.string.capability_load_failed, failure),
                    icon = Icons.Rounded.ErrorOutline,
                )
            }
            return@ScaffoldPage
        }

        item(key = "source_title") { SmallTitle(stringResource(R.string.capability_section_source)) }
        item(key = "source_group") {
            CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                state.sources.forEachIndexed { index, source ->
                    val unavailable = source == CapabilitySource.DeepSeek && !state.deepSeekConfigured
                    val selected = source == state.selectedSource
                    val configAction = source.configAction(capability, onOpenWebToolsSettings, onOpenSites)
                    CapabilityRow(
                        selected = selected,
                        hue = hue,
                        title = source.title(),
                        summary = source.summary(capability),
                        showDivider = index > 0,
                        tag = when {
                            unavailable -> stringResource(R.string.capability_state_unconfigured)
                            selected -> stringResource(R.string.capability_tag_selected)
                            else -> null
                        },
                        tagColor = if (unavailable) StatusWarning else hue,
                        trailing = { configAction?.let { CapabilityChevron(configureDescription, it) } },
                        onClick = { state.select(source) },
                    )
                }
            }
        }

        if (capability == CapabilityKind.Image) {
            item(key = "sites_title") { SmallTitle(stringResource(R.string.capability_section_sites)) }
            item(key = "sites_group") {
                CapabilityGroup(modifier = Modifier.padding(horizontal = 16.dp)) {
                    state.sites.forEachIndexed { index, site ->
                        CapabilityRow(
                            selected = site.id == state.selectedSiteId,
                            hue = hue,
                            title = site.name,
                            summary = stringResource(
                                R.string.capability_site_gallery_sub,
                                site.gallery?.name.orEmpty(),
                            ),
                            showDivider = index > 0,
                            tag = stringResource(
                                if (site.loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                            ),
                            tagColor = if (site.loggedIn) {
                                StatusSuccess
                            } else {
                                MiuixTheme.colorScheme.disabledOnSecondaryVariant
                            },
                            onClick = { state.selectSite(site.id) },
                        )
                    }
                    CapabilityAddRow(
                        hue = hue,
                        text = stringResource(R.string.capability_add_site),
                        showDivider = state.sites.isNotEmpty(),
                        onClick = onCreateSite,
                    )
                }
            }
        }

        item(key = "test") {
            CapabilityTestButton(
                hue = hue,
                text = stringResource(R.string.capability_test_connection),
                testing = state.testing,
                onClick = { state.test(probeKeyword, sample) },
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 26.dp),
            )
        }
        val result = state.result
        if (result != null) {
            item(key = "result") {
                CapabilityResultCard(
                    result = result,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
                )
            }
        }
        if (failure != null) item(key = "refresh_failure") { FooterHint(failure) }
    }
}

@Composable
private fun CapabilitySource.title(): String = stringResource(
    when (this) {
        CapabilitySource.BuiltinBing -> R.string.capability_row_builtin_bing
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
            if (capability == CapabilityKind.Read) R.string.capability_sub_custom_read else R.string.capability_sub_custom_search
        CapabilitySource.Sites ->
            if (capability == CapabilityKind.Image) R.string.capability_sub_image_sites else R.string.capability_sub_search_sites
    },
)

/** 箭头意味着"这一项还有配置"：DeepSeek / 自定义接口去网页工具设置，搜索的站点去站点页。 */
private fun CapabilitySource.configAction(
    capability: CapabilityKind,
    onOpenWebToolsSettings: () -> Unit,
    onOpenSites: () -> Unit,
): (() -> Unit)? = when (this) {
    CapabilitySource.DeepSeek, CapabilitySource.Custom -> onOpenWebToolsSettings
    CapabilitySource.Sites -> onOpenSites.takeIf { capability == CapabilityKind.Search }
    CapabilitySource.BuiltinBing, CapabilitySource.BuiltinRead -> null
}

/**
 * 内置来源还没有界面可调用的连通性探针，先用定稿原型里的样例卡占位；
 * 引擎接上探针后只需替换这里，真实试跑仍走下面的 SiteTester 路径。
 */
@Composable
private fun sampleResultFor(capability: CapabilityKind): CapabilityTestResult = when (capability) {
    CapabilityKind.Search -> CapabilityTestResult(
        ok = false,
        sample = true,
        metrics = listOf(
            CapabilityMetric(R.string.capability_kv_code, stringResource(R.string.capability_sample_search_code)),
            CapabilityMetric(R.string.capability_kv_http, "401"),
        ),
        preview = null,
        hint = stringResource(R.string.capability_sample_search_hint),
    )
    CapabilityKind.Read -> CapabilityTestResult(
        ok = true,
        sample = true,
        metrics = listOf(
            CapabilityMetric(R.string.capability_kv_http, "200"),
            CapabilityMetric(R.string.capability_kv_body, stringResource(R.string.capability_sample_body_value)),
            CapabilityMetric(R.string.capability_kv_elapsed, "780ms"),
        ),
        preview = stringResource(R.string.capability_sample_read_preview),
        hint = null,
    )
    CapabilityKind.Image -> CapabilityTestResult(
        ok = true,
        sample = true,
        metrics = listOf(
            CapabilityMetric(R.string.capability_kv_http, "200"),
            CapabilityMetric(R.string.capability_kv_parsed, stringResource(R.string.capability_sample_parsed_value)),
            CapabilityMetric(R.string.capability_kv_elapsed, "1.8s"),
        ),
        preview = stringResource(R.string.capability_sample_image_preview),
        hint = null,
    )
}
