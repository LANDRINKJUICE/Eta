package io.github.mangi.eta.ui.screens.capabilities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaText

/** 一级宫格：四格分别进三张二级页和现有站点页。 */
@Composable
internal fun CapabilitiesScreen(
    onBack: () -> Unit,
    onOpenCapability: (CapabilityKind) -> Unit,
    onOpenSites: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { CapabilitiesState(context, scope) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            // 站点登录发生在别的页面，回到这里必须重读登录态，否则宫格上还是旧数字。
            if (event == Lifecycle.Event.ON_RESUME) state.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    EtaScaffoldPage(title = stringResource(R.string.capability_title), onBack = onBack) {
        if (!state.loaded) {
            item(key = "loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = EtaSpacing.xxxl),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
            }
            return@EtaScaffoldPage
        }
        val snapshot = state.snapshot
        if (snapshot == null) {
            item(key = "failure") {
                EtaEmptyState(
                    title = stringResource(R.string.capability_load_failed, state.failure.orEmpty()),
                    icon = Icons.Rounded.ErrorOutline,
                )
            }
            return@EtaScaffoldPage
        }

        item(key = "capability_intro") {
            EtaInfoBar(
                text = stringResource(R.string.tool_capability_list_desc),
                tone = EtaInfoTone.Info,
                modifier = Modifier.padding(horizontal = EtaSpacing.l),
            )
        }
        item(key = "grid") {
            val available = stringResource(R.string.capability_state_available)
            val unconfigured = stringResource(R.string.capability_state_unconfigured)
            val searchUnconfigured =
                (snapshot.searchBackend == WebToolBackend.DEEPSEEK && !snapshot.deepSeekConfigured) ||
                    (snapshot.searchBackend == WebToolBackend.CUSTOM && !snapshot.customSearchConfigured)
            val readUnconfigured =
                (snapshot.fetchBackend == WebToolBackend.DEEPSEEK && !snapshot.deepSeekConfigured) ||
                    (snapshot.fetchBackend == WebToolBackend.CUSTOM && !snapshot.customFetchConfigured)
            val expired = snapshot.expiredCount > 0

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaSpacing.l)
                    .padding(top = EtaSpacing.m),
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m)) {
                    CapabilityTile(
                        hue = CapabilityKind.Search.hue(),
                        icon = CapabilityKind.Search.icon,
                        name = stringResource(CapabilityKind.Search.titleRes),
                        source = searchSource(snapshot),
                        state = if (searchUnconfigured) unconfigured else available,
                        stateWarn = searchUnconfigured,
                        onClick = { onOpenCapability(CapabilityKind.Search) },
                        modifier = Modifier.weight(1f),
                    )
                    CapabilityTile(
                        hue = CapabilityKind.Read.hue(),
                        icon = CapabilityKind.Read.icon,
                        name = stringResource(CapabilityKind.Read.titleRes),
                        source = readSource(snapshot),
                        state = if (readUnconfigured) unconfigured else available,
                        stateWarn = readUnconfigured,
                        onClick = { onOpenCapability(CapabilityKind.Read) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m)) {
                    CapabilityTile(
                        hue = CapabilityKind.Image.hue(),
                        icon = CapabilityKind.Image.icon,
                        name = stringResource(CapabilityKind.Image.titleRes),
                        source = imageSource(snapshot),
                        state = available,
                        stateWarn = false,
                        onClick = { onOpenCapability(CapabilityKind.Image) },
                        modifier = Modifier.weight(1f),
                    )
                    CapabilityTile(
                        hue = SitesHue(),
                        icon = Icons.Rounded.Language,
                        name = stringResource(R.string.capability_sites),
                        source = stringResource(
                            R.string.capability_tile_sites_summary,
                            snapshot.sites.size,
                            snapshot.sites.count { it.loggedIn },
                        ),
                        state = if (expired) {
                            stringResource(R.string.capability_state_expired, snapshot.expiredCount)
                        } else {
                            available
                        },
                        stateWarn = expired,
                        onClick = onOpenSites,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        state.failure?.let { message ->
            item(key = "refresh_failure") {
                EtaText(
                    text = message,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
            }
        }
        snapshot.sessionReadFailure?.let { message ->
            item(key = "session_failure") {
                EtaText(
                    text = message,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
            }
        }
    }
}

@Composable
private fun capturedSource(snapshot: CapabilitySnapshot, key: String): String? =
    snapshot.taken[key]?.let { stringResource(R.string.capability_tile_source_taken, it) }

@Composable
private fun searchSource(snapshot: CapabilitySnapshot): String = capturedSource(snapshot, "web_search")
    ?: stringResource(
    when (snapshot.searchBackend) {
        WebToolBackend.BUILTIN -> R.string.capability_tile_source_search_builtin
        WebToolBackend.DEEPSEEK -> R.string.capability_row_deepseek
        WebToolBackend.CUSTOM -> R.string.capability_row_custom
    },
)

@Composable
private fun readSource(snapshot: CapabilitySnapshot): String = capturedSource(snapshot, "fetch_url")
    ?: stringResource(
    when (snapshot.fetchBackend) {
        WebToolBackend.BUILTIN -> R.string.capability_tile_source_read_builtin
        WebToolBackend.DEEPSEEK -> R.string.capability_row_deepseek
        WebToolBackend.CUSTOM -> R.string.capability_row_custom
    },
)

@Composable
private fun imageSource(snapshot: CapabilitySnapshot): String = capturedSource(snapshot, "search_images")
    ?: stringResource(
        when (snapshot.imageBackend) {
            WebToolBackend.BUILTIN -> R.string.capability_tile_source_image
            WebToolBackend.CUSTOM -> R.string.capability_row_custom
            // 搜图没有 DeepSeek 协议；照实说不支持，免得用户以为选了 DeepSeek 就能搜图。
            WebToolBackend.DEEPSEEK -> R.string.capability_tile_source_image_unsupported
        },
    )
