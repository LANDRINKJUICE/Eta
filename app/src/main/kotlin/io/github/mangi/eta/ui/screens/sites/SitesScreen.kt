package io.github.mangi.eta.ui.screens.sites

import android.content.Context
import androidx.compose.foundation.layout.padding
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
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch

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

    ScaffoldPage(title = stringResource(R.string.route_sites), onBack = onBack) {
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
                        onClick = { openLoginPage(context, row.site, scope) },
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
    val sessions = SiteSessions.load(SiteCatalog.builtin)
    return SiteCatalog.builtin.map { site ->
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
 * 导航在 IO 线程发起；失败不抛——页面已经打开，用户能自己点。
 */
private fun openLoginPage(context: Context, site: SiteDefinition, scope: CoroutineScope) {
    val sessionKey = "site-login-${site.id}"
    val session = BrowserSessionRegistry.get(sessionKey)
    context.startActivity(AgentBrowserActivity.createIntent(context, sessionKey))
    scope.launch(Dispatchers.IO) {
        runCatching { session.navigateFromUser(context.applicationContext, site.loginUrl) }
    }
}