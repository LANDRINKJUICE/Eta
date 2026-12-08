package io.github.mangi.eta.ui.screens.sites

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 站点页：一行一站。
 *
 * 点行 → 打开该站点的登录页；右侧开关 → 允不允许 agent 用这个站点的登录态。
 * 登录态在 IO 线程读，开关变化与回到前台都重读，避免显示与真实状态不一致。
 */
@Composable
internal fun SitesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<SiteRow>>(emptyList()) }
    var showImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    val importText = remember { TextFieldState() }

    suspend fun refresh() {
        rows = withContext(Dispatchers.IO) { loadRows(context) }
    }

    LaunchedEffect(Unit) { refresh() }

    // 登录窗是另一个页面；回到站点页就重新读一次，避免显示的还是登录前的状态。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch { refresh() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ScaffoldPage(
        title = stringResource(R.string.route_sites),
        onBack = onBack,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Glass.Add,
                contentDescription = stringResource(R.string.sites_import),
                onClick = {
                    importError = null
                    importText.setTextAndPlaceCursorAtEnd("")
                    showImport = true
                },
            )
        },
        overlay = {
            GlassDialog(
                show = showImport,
                backdrop = currentGlassOverlayBackdrop(),
                title = stringResource(R.string.sites_import),
                summary = stringResource(R.string.sites_import_hint),
                onDismissRequest = { showImport = false },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextField(
                        state = importText,
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
                        label = stringResource(R.string.sites_import_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    importError?.let { message ->
                        Text(
                            text = stringResource(R.string.sites_import_failed, message),
                            color = MiuixTheme.colorScheme.error,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                    DialogActions(
                        confirmText = stringResource(R.string.sites_import_confirm),
                        onCancel = { showImport = false },
                        onConfirm = {
                            SiteStore.import(context, importText.text.toString())
                                .onSuccess {
                                    showImport = false
                                    scope.launch { refresh() }
                                }
                                .onFailure { failure ->
                                    importError = failure.message ?: context.getString(R.string.sites_import_failed, "")
                                }
                        },
                    )
                }
            }
        },
    ) {
        item(key = "sites_title") {
            SmallTitle(stringResource(R.string.route_sites))
        }
        item(key = "sites_list") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                rows.forEach { row ->
                    BasicComponent(
                        title = row.site.name,
                        summary = stringResource(
                            if (row.loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                        ),
                        endActions = {
                            Switch(
                                checked = row.enabled,
                                onCheckedChange = { enabled ->
                                    SiteSettingsRepository.setEnabled(context, row.site.id, enabled)
                                    scope.launch { refresh() }
                                },
                            )
                        },
                        onClick = { openLoginPage(context, row.site) },
                    )
                }
            }
        }
        item(key = "sites_hint") {
            FooterHint(stringResource(R.string.sites_hint))
        }
    }
}

private data class SiteRow(
    val site: SiteDefinition,
    val enabled: Boolean,
    val loggedIn: Boolean,
)

private fun loadRows(context: Context): List<SiteRow> {
    val all = SiteCatalog.all(context)
    val sessions = SiteSessions.load(all)
    return all.map { site ->
        SiteRow(
            site = site,
            enabled = SiteSettingsRepository.isEnabled(context, site.id),
            loggedIn = sessions.isLoggedIn(site),
        )
    }
}

/**
 * 打开该站点的登录页。
 *
 * 用独立会话 key：登录时不打断 agent 正在用的页面，登录完 cookie 仍落在同一份 WebView 库里。
 * 地址随 Intent 一起交给浏览器窗口，由它在挂界面之前发起导航——不在这里抢跑，
 * 否则会和界面接管页面相互打断，表现就是"点了没反应、要再点一次"。
 */
private fun openLoginPage(context: Context, site: SiteDefinition) {
    val sessionKey = "site-login-${site.id}"
    context.startActivity(
        AgentBrowserActivity.createIntent(context, sessionKey, site.loginUrl),
    )
}