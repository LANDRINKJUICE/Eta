package io.github.mangi.eta.ui.screens.sites

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Language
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteSecrets
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogFooter
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.etaCardRowItems
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var brokenFiles by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showImport by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    val importText = remember { TextFieldState() }

    suspend fun refresh() {
        // 已有内容时重读不回 loading：否则回到前台会先多一次整页重组。
        if (rows.isEmpty()) isLoading = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val all = SiteCatalog.all(context)
                val disabled = SiteSettingsRepository.disabledSiteIds(context)
                // 一次 IO 只读一遍 cookie 库：SiteSessions.load 的主成本是逐域 CookieManager IPC，
                // 旧实现在 loadRows 和此处各调一次，首屏等待翻倍。
                val sessions = SiteSessions.load(all, SiteAuthHealthRepository.expiredSiteIds(context))
                val readFailure = sessions.readFailure()
                val loadedRows = all.map { site ->
                    val enabled = site.id !in disabled
                    val loggedIn = sessions.isLoggedIn(site)
                    // 顺手预热详情缓存：从列表点进详情首帧就有内容，不再空白等 IO 后整页跳入。
                    publishLastSite(
                        site.id,
                        SiteSnapshot(
                            site = site,
                            enabled = enabled,
                            loggedIn = loggedIn,
                            overridden = SiteStore.isOverridden(context, site.id),
                            readFailure = readFailure,
                            loginHint = sessions.loginHint(site),
                            secretKeys = runCatching { SiteSecrets.requiredKeys(site) }.getOrElse { emptyList() },
                            secretValues = site.secrets,
                        ),
                    )
                    SiteRow(site = site, enabled = enabled, loggedIn = loggedIn)
                }
                SitePageData(loadedRows, readFailure, SiteStore.broken(context))
            }
        }
        loaded.onSuccess { data ->
            rows = data.rows
            sessionError = data.sessionError
            brokenFiles = data.brokenFiles
            loadError = null
        }.onFailure { failure ->
            loadError = failure.message ?: failure.javaClass.simpleName
        }
        isLoading = false
    }

    // LifecycleRegistry 给已 RESUMED 的 owner addObserver 时会立即回放一次 ON_RESUME，
    // 与 LaunchedEffect 的首屏 refresh 撞成两次全量 cookie 读取；合并在途请求只跑一次。
    val refreshJob = remember { mutableStateOf<Job?>(null) }
    fun requestRefresh() {
        if (refreshJob.value?.isActive == true) return
        refreshJob.value = scope.launch { refresh() }
    }

    LaunchedEffect(Unit) { requestRefresh() }

    // 登录窗与详情页都是另外的页面；回到这里就重读一次，避免显示的还是旧状态。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) requestRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    EtaScaffoldPage(
        title = stringResource(R.string.route_sites),
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.sites_import),
                onClick = {
                    importError = null
                    importText.setTextAndPlaceCursorAtEnd("")
                    showImport = true
                },
            )
        },
        overlay = {
                EtaDialog(onDismissRequest = { showImport = false }, show = showImport) {
                    EtaDialogTitle(text = stringResource(R.string.sites_import))
                    EtaDialogContent {
                        EtaField(label = stringResource(R.string.sites_import_hint)) {
                            EtaTextArea(state = importText, label = "")
                        }
                        importError?.let { message ->
                            EtaInfoBar(
                                text = stringResource(R.string.sites_import_failed, message),
                                tone = EtaInfoTone.Danger,
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.sites_import_confirm),
                        onCancel = { showImport = false },
                        onConfirm = {
                            val raw = importText.text.toString()
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    SiteStore.import(context, raw)
                                }
                                result.onSuccess {
                                    showImport = false
                                    requestRefresh()
                                }.onFailure { failure ->
                                    importError = failure.message
                                        ?: context.getString(R.string.sites_import_failed, "")
                                }
                            }
                        },
                    )
                }
        },
    ) {
        val builtin = rows.filter { it.site.builtin }
        val custom = rows.filter { !it.site.builtin }

        if (builtin.isNotEmpty()) {
            item(key = "builtin_title", contentType = "sites_section") {
                EtaSectionHeader(text = stringResource(R.string.sites_section_builtin))
            }
            etaCardRowItems(
                count = builtin.size,
                key = { "builtin_${builtin[it].site.id}" },
                modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding),
                bottomPadding = EtaSpacing.m,
                contentType = "site_row",
            ) { index ->
                val row = builtin[index]
                SiteRowItem(
                    row = row,
                    onToggle = { enabled -> toggleSite(context, row, enabled, scope) { requestRefresh() } },
                    onClick = { onOpenDetail(row.site.id) },
                )
            }
        }

        item(key = "custom_title", contentType = "sites_section") {
            EtaSectionHeader(text = stringResource(R.string.sites_section_custom))
        }
        if (isLoading && rows.isEmpty()) {
            item(key = "sites_loading", contentType = "sites_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxxl),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
            }
        }
        if (custom.isEmpty() && !isLoading) {
            item(key = "custom_empty", contentType = "sites_empty") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaEmptyState(
                        title = stringResource(R.string.sites_empty_title),
                        description = stringResource(R.string.sites_empty_summary),
                        icon = Icons.Rounded.Language,
                        action = {
                            EtaButton(
                                text = stringResource(R.string.sites_import),
                                variant = EtaButtonVariant.Primary,
                                onClick = {
                                    importError = null
                                    importText.setTextAndPlaceCursorAtEnd("")
                                    showImport = true
                                },
                            )
                        },
                    )
                }
            }
        } else if (custom.isNotEmpty()) {
            etaCardRowItems(
                count = custom.size,
                key = { "custom_${custom[it].site.id}" },
                modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding),
                bottomPadding = EtaSpacing.m,
                contentType = "site_row",
            ) { index ->
                val row = custom[index]
                SiteRowItem(
                    row = row,
                    onToggle = { enabled -> toggleSite(context, row, enabled, scope) { requestRefresh() } },
                    onClick = { onOpenDetail(row.site.id) },
                )
            }
        }

        loadError?.let { message ->
            item(key = "load_error", contentType = "sites_error") {
                ErrorCard(
                    title = stringResource(R.string.sites_load_failed),
                    summary = message,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m),
                )
            }
        }
        sessionError?.let { message ->
            item(key = "session_error", contentType = "sites_error") {
                ErrorCard(
                    title = stringResource(R.string.sites_session_read_failed),
                    summary = message,
                    modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding).padding(bottom = EtaSpacing.m),
                )
            }
        }
        if (brokenFiles.isNotEmpty()) {
            item(key = "broken_files", contentType = "sites_error") {
                Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.s)) {
                    brokenFiles.forEach { (fileName, reason) ->
                        EtaInfoBar(
                            text = "$fileName\n${stringResource(R.string.sites_broken_file, reason)}",
                            tone = EtaInfoTone.Danger,
                            icon = Icons.Rounded.ErrorOutline,
                            modifier = Modifier
                                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                                .padding(bottom = EtaSpacing.m),
                        )
                    }
                }
            }
        }
        item(key = "sites_hint", contentType = "sites_hint") {
            EtaText(
                text = stringResource(R.string.sites_hint),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
            )
        }
    }
}

private fun toggleSite(
    context: Context,
    row: SiteRow,
    enabled: Boolean,
    scope: kotlinx.coroutines.CoroutineScope,
    refresh: suspend () -> Unit,
) {
    scope.launch {
        val ok = withContext(Dispatchers.IO) {
            SiteSettingsRepository.setEnabled(context, row.site.id, enabled)
        }
        if (!ok) {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.sites_toggle_failed),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
        refresh()
    }
}

@Composable
private fun ErrorCard(
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
) {
    EtaInfoBar(
        text = "$title\n$summary",
        tone = EtaInfoTone.Danger,
        icon = Icons.Rounded.ErrorOutline,
        modifier = modifier,
    )
}

/** 一行：站点图标 + 名字 + 状态摘要 + 开关 + 右箭头。 */
@Composable
private fun SiteRowItem(
    row: SiteRow,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val summary = listOfNotNull(
        stringResource(if (row.loggedIn) R.string.sites_login_state else R.string.sites_logout_state),
        row.site.operations.takeIf { it.isNotEmpty() }?.let {
            stringResource(R.string.sites_capabilities_count, it.size)
        },
    ).joinToString(" · ")
    val switchInteraction = remember { MutableInteractionSource() }
    val switchPressed by switchInteraction.collectIsPressedAsState()
    val switchScale = rememberEtaPressScale(switchPressed)
    EtaNavItem(
        title = row.site.name,
        summary = summary,
        onClick = onClick,
        startAction = {
            Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                SiteAvatar(row.site, loggedIn = row.loggedIn)
            }
        },
        endActions = {
            Box(
                modifier = Modifier
                    .toggleable(
                        value = row.enabled,
                        interactionSource = switchInteraction,
                        indication = null,
                        enabled = true,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    )
                    .heightIn(min = EtaDimens.touchTarget),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        scaleX = switchScale
                        scaleY = switchScale
                    },
                ) {
                    EtaSwitchIndicator(checked = row.enabled)
                }
            }
        },
    )
}

/** 站点头像：中性字首 + 小型登录态圆点，状态不靠整块颜色表达。 */
@Composable
internal fun SiteAvatar(site: SiteDefinition, loggedIn: Boolean = true) {
    val colors = Eta.colors
    val contentColor = if (loggedIn) colors.brandForeground else colors.mutedForeground
    Box(
        modifier = Modifier
            .size(EtaSpacing.xxxl + EtaSpacing.s)
            .clip(EtaShapes.large)
            .background(colors.primarySubtle),
        contentAlignment = Alignment.Center,
    ) {
        EtaText(
            text = site.name.take(1).uppercase(),
            style = Eta.typography.subtitle2,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(EtaSpacing.xxs)
                .size(EtaSpacing.sm)
                .clip(EtaShapes.full)
                .background(if (loggedIn) colors.brandCompound else colors.border),
        )
    }
}

internal data class SiteRow(
    val site: SiteDefinition,
    val enabled: Boolean,
    val loggedIn: Boolean,
)

private data class SitePageData(
    val rows: List<SiteRow>,
    val sessionError: String?,
    val brokenFiles: List<Pair<String, String>>,
)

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
