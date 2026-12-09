package io.github.mangi.eta.ui.screens.sites

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Add
import top.yukonga.miuix.kmp.icon.glass.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 站点页：分「内置」「导入」两组，一行一站。
 *
 * 行内：图标 + 名字 + 登录状态/能力数 + 开关；点行进入详情，点开关启停。
 * 登录态在 IO 线程读，开关变化与回到前台都重读，避免显示与真实状态不一致。
 */
@Composable
internal fun SitesScreen(
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<SiteRow>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var brokenFiles by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    val importText = remember { TextFieldState() }

    suspend fun refresh() {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                Triple(loadRows(context), SiteSessions.load(SiteCatalog.all(context), SiteAuthHealthRepository.expiredSiteIds(context)).readFailure(), SiteStore.broken(context))
            }
        }
        loaded.onSuccess { (loadedRows, readFailure, broken) ->
            rows = loadedRows
            sessionError = readFailure
            brokenFiles = broken
            loadError = null
        }.onFailure { failure ->
            loadError = failure.message ?: failure.javaClass.simpleName
        }
    }

    LaunchedEffect(Unit) { refresh() }

    // 登录窗与详情页都是另外的页面；回到这里就重读一次，避免显示的还是旧状态。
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
                                    importError = failure.message
                                        ?: context.getString(R.string.sites_import_failed, "")
                                }
                        },
                    )
                }
            }
        },
    ) {
        val builtin = rows.filter { it.site.builtin }
        val custom = rows.filter { !it.site.builtin }

        if (builtin.isNotEmpty()) {
            item(key = "builtin_title") {
                SmallTitle(stringResource(R.string.sites_section_builtin))
            }
            item(key = "builtin_list") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    builtin.forEach { row ->
                        SiteRowItem(
                            row = row,
                            onToggle = { enabled ->
                                if (!SiteSettingsRepository.setEnabled(context, row.site.id, enabled)) {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(R.string.sites_toggle_failed),
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                scope.launch { refresh() }
                            },
                            onClick = { onOpenDetail(row.site.id) },
                        )
                    }
                }
            }
        }

        item(key = "custom_title") {
            SmallTitle(stringResource(R.string.sites_section_custom))
        }
        item(key = "custom_list") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (custom.isEmpty()) {
                    ListEmptyState(
                        title = stringResource(R.string.sites_empty_title),
                        summary = stringResource(R.string.sites_empty_summary),
                        icon = Icons.Rounded.Language,
                        action = {
                            TextButton(
                                text = stringResource(R.string.sites_import),
                                onClick = {
                                    importError = null
                                    importText.setTextAndPlaceCursorAtEnd("")
                                    showImport = true
                                },
                            )
                        },
                    )
                } else {
                    custom.forEach { row ->
                        SiteRowItem(
                            row = row,
                            onToggle = { enabled ->
                                if (!SiteSettingsRepository.setEnabled(context, row.site.id, enabled)) {
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(R.string.sites_toggle_failed),
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                scope.launch { refresh() }
                            },
                            onClick = { onOpenDetail(row.site.id) },
                        )
                    }
                }
            }
        }

        loadError?.let { message ->
            item(key = "load_error") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    BasicComponent(
                        title = stringResource(R.string.sites_load_failed),
                        titleColor = top.yukonga.miuix.kmp.basic.BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.error,
                        ),
                        summary = message,
                    )
                }
            }
        }
        sessionError?.let { message ->
            item(key = "session_error") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    BasicComponent(
                        title = stringResource(R.string.sites_session_read_failed),
                        titleColor = top.yukonga.miuix.kmp.basic.BasicComponentDefaults.titleColor(
                            color = MiuixTheme.colorScheme.error,
                        ),
                        summary = message,
                    )
                }
            }
        }
        if (brokenFiles.isNotEmpty()) {
            item(key = "broken_files") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    brokenFiles.forEach { (fileName, reason) ->
                        BasicComponent(
                            title = fileName,
                            titleColor = top.yukonga.miuix.kmp.basic.BasicComponentDefaults.titleColor(
                                color = MiuixTheme.colorScheme.error,
                            ),
                            summary = stringResource(R.string.sites_broken_file, reason),
                        )
                    }
                }
            }
        }
        item(key = "sites_hint") {
            FooterHint(stringResource(R.string.sites_hint))
        }
    }
}

/** 一行：站点图标 + 名字 + 状态摘要 + 开关 + 右箭头。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SiteRowItem(
    row: SiteRow,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick),
        startAction = { SiteAvatar(row.site) },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = row.enabled, onCheckedChange = onToggle)
                Icon(
                    imageVector = MiuixIcons.Glass.ChevronForward,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(16.dp),
                )
            }
        },
    ) {
        Column {
            Text(
                text = row.site.name,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(
                        if (row.loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                    ),
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (row.loggedIn) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
                if (row.site.operations.isNotEmpty()) {
                    Text(
                        text = "·",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(
                        text = stringResource(R.string.sites_capabilities_count, row.site.operations.size),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

/** 站点头像：用域名首字母，颜色由 id 稳定散列，不依赖外部图片。 */
@Composable
internal fun SiteAvatar(site: SiteDefinition) {
    val palette = listOf(
        Color(0xFF5B8DEF),
        Color(0xFFEF6C77),
        Color(0xFF2FB6A6),
        Color(0xFFF2A83B),
        Color(0xFF8E7CF0),
    )
    val color = palette[(site.id.hashCode() and 0x7FFFFFFF) % palette.size]
    Box(
        modifier = Modifier
            .padding(end = 10.dp)
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = site.name.take(1).uppercase(),
            style = MiuixTheme.textStyles.title4,
            color = color,
        )
    }
}

internal data class SiteRow(
    val site: SiteDefinition,
    val enabled: Boolean,
    val loggedIn: Boolean,
)

private fun loadRows(context: Context): List<SiteRow> {
    val all = SiteCatalog.all(context)
    val sessions = SiteSessions.load(all, SiteAuthHealthRepository.expiredSiteIds(context))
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
internal fun openLoginPage(context: Context, site: SiteDefinition) {
    val sessionKey = "site-login-${site.id}"
    runCatching {
        context.startActivity(
            AgentBrowserActivity.createIntent(context, sessionKey, site.loginUrl),
        )
    }.onFailure { error ->
        // 打不开浏览器（极少见）不能装作点了没反应：留日志并当面告诉用户。
        io.github.mangi.eta.core.AndroidAgentLogger.warn(
            "open site login failed: ${site.id} -> ${error.javaClass.simpleName}: ${error.message}",
        )
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.sites_open_login_failed, error.message ?: ""),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
}