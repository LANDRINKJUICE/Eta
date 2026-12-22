package io.github.mangi.eta.ui.screens.sites

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Refresh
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
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteJson
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteOverrides
import io.github.mangi.eta.agent.site.SiteRuntimeStore
import io.github.mangi.eta.agent.site.SiteSecrets
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDangerActionCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogFooter
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaDelayedLoading
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.etaCardRowItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import io.github.mangi.eta.ui.design.EtaDimens

/**
 * 站点详情：启停、登录、能力清单、试跑、网络信息、删除（仅导入站点）。
 *
 * 数据每次回到前台都重读；试跑直接调模型那条执行器，保证界面与模型行为一致。
 */
@Composable
internal fun SiteDetailScreen(
    siteId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 缓存不只存站点定义：enabled/loggedIn 等状态若首帧用默认值，重进时会先闪错状态再跳回来。
    val cachedDisplay = remember(siteId) { lastSiteFor(siteId) }
    var site by remember(siteId) { mutableStateOf(cachedDisplay?.site) }
    var enabled by remember(siteId) { mutableStateOf(cachedDisplay?.enabled ?: true) }
    var loggedIn by remember(siteId) { mutableStateOf(cachedDisplay?.loggedIn ?: false) }
    // 内置站点是否被用户改过：改过就必须显示出来，否则看不出当前用的是哪份定义。
    var overridden by remember(siteId) { mutableStateOf(cachedDisplay?.overridden ?: false) }
    // cookie 名写错时的提示：不显示的话界面只说"未登录"，用户不知道是自己填错了。
    var loginHint by remember(siteId) { mutableStateOf(cachedDisplay?.loginHint) }
    var showDelete by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf<String?>(null) }
    var testResult by remember { mutableStateOf<JSONObject?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    // 有上次快照时首帧就画内容，后台重读完再替换；没快照才走 loading。
    var loading by remember(siteId) { mutableStateOf(cachedDisplay?.site == null) }
    var showEditor by remember { mutableStateOf(false) }
    val editorState = remember { TextFieldState() }
    var editorError by remember { mutableStateOf<String?>(null) }
    var savingEditor by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    // 试跑参数：有必填参数的操作需要用户填，否则只能跑无参操作。
    var testTarget by remember { mutableStateOf<SiteOperation?>(null) }
    // 关闭后保留最后一次目标，让对话框的退出动画有内容可画。
    var retainedTestTarget by remember { mutableStateOf<SiteOperation?>(null) }
    LaunchedEffect(testTarget) {
        if (testTarget != null) retainedTestTarget = testTarget
    }
    val testArgsState = remember { TextFieldState() }
    var testArgsError by remember { mutableStateOf<String?>(null) }
    // 密钥编辑：缺哪个就列哪个，填了就能用；模型和用户都不用记字段名。
    var showSecrets by remember { mutableStateOf(false) }
    // 密钥列表与已填值由 refresh() 在 IO 线程算好，组合期只读这两个状态，不再碰文件。
    var requiredSecretKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var secretValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    suspend fun refresh() {
        // 已经有内容时重读不回到 loading：那会把整页换成空白/spinner 再换回来。
        if (site == null) loading = true
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val all = SiteCatalog.all(context)
                val target = all.firstOrNull { it.id == siteId }
                val sessions = SiteSessions.load(all, SiteAuthHealthRepository.expiredSiteIds(context))
                SiteSnapshot(
                    site = target,
                    enabled = SiteSettingsRepository.isEnabled(context, siteId),
                    loggedIn = target != null && sessions.isLoggedIn(target),
                    overridden = SiteStore.isOverridden(context, siteId),
                    readFailure = sessions.readFailure(),
                    loginHint = target?.let { sessions.loginHint(it) },
                    secretKeys = target?.let { runCatching { SiteSecrets.requiredKeys(it) }.getOrElse { emptyList() } }
                        .orEmpty(),
                    secretValues = target?.let { SiteRuntimeStore.loadSecrets(context, it.id) }.orEmpty(),
                )
            }
        }
        loaded.onSuccess { snapshot ->
            publishLastSite(siteId, snapshot)
            site = snapshot.site
            enabled = snapshot.enabled
            loggedIn = snapshot.loggedIn
            overridden = snapshot.overridden
            loadError = snapshot.readFailure
            loginHint = snapshot.loginHint
            requiredSecretKeys = snapshot.secretKeys
            secretValues = snapshot.secretValues
        }.onFailure { failure ->
            loadError = failure.message ?: failure.javaClass.simpleName
        }
        loading = false
    }

    // 与 SitesScreen 同理：已 RESUMED 的 lifecycle owner 注册 observer 会立即回放 ON_RESUME，
    // 首帧不能跑两遍全量站点+cookie 读取；合并在途请求，后续真正回前台仍会重读。
    val refreshJob = remember(siteId) { mutableStateOf<Job?>(null) }
    fun requestRefresh() {
        if (refreshJob.value?.isActive == true) return
        refreshJob.value = scope.launch { refresh() }
    }

    LaunchedEffect(siteId) { requestRefresh() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) requestRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val current = site
    val secretKeys = requiredSecretKeys
    // 只在"换了站点 / 需要的密钥变了"时重建输入框：否则每次 refresh（含回前台）都会重置用户正在输入的内容。
    val secretFieldStates = remember(current?.id, secretKeys) {
        secretKeys.associateWith { TextFieldState(secretValues[it].orEmpty()) }
    }

    // 读数通常几十毫秒：loading 只撑几帧，不该一闪转圈，也不该先空一帧再整页出现。
    val loadingVisible = rememberEtaDelayedLoading(loading)

    EtaScaffoldPage(
        title = current?.name ?: stringResource(R.string.route_site_detail),
        onBack = onBack,
        actions = {
            if (current != null && current.operations.isNotEmpty()) {
                EtaIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.sites_test),
                    enabled = testing == null,
                    onClick = {
                        val first = current.operations.first()
                        testing = first.name
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                SiteTester.test(context, current.siteKey(), first.name)
                            }
                            testing = null
                            testResult = result
                        }
                    },
                )
            }
        },
        overlay = {
                EtaDialog(onDismissRequest = { showSecrets = false }, show = showSecrets) {
                    EtaDialogTitle(text = stringResource(R.string.sites_secrets_title))
                    EtaDialogContent {
                        EtaText(
                            text = stringResource(R.string.sites_secrets_hint),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                        secretKeys.forEach { key ->
                            EtaField(label = key) {
                                EtaInputField(
                                    state = secretFieldStates.getValue(key),
                                    label = key,
                                )
                            }
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.action_save),
                        onCancel = { showSecrets = false },
                        onConfirm = {
                            val target = current
                            val values = secretKeys.associateWith { secretFieldStates.getValue(it).text.toString() }
                            showSecrets = false
                            if (target != null) {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching { SiteRuntimeStore.saveSecrets(context, target.id, values) }.isSuccess
                                    }
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(
                                            if (ok) R.string.sites_secrets_saved else R.string.sites_secrets_save_failed,
                                        ),
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                    refresh()
                                }
                            }
                        },
                    )
                }
            EtaConfirmDialog(
                show = showDelete,
                title = stringResource(R.string.sites_delete),
                description = stringResource(R.string.sites_delete_confirm, current?.name.orEmpty()),
                confirmText = stringResource(R.string.sites_delete),
                destructive = true,
                onConfirm = {
                    showDelete = false
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) {
                            if (current?.builtin == true) {
                                SiteOverrides.removeBuiltin(context, siteId)
                            } else {
                                SiteStore.remove(context, siteId)
                            }
                        }
                        if (removed) {
                            onBack()
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.sites_delete_failed),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                onDismiss = { showDelete = false },
            )
                EtaDialog(onDismissRequest = { if (!savingEditor) showEditor = false }, show = showEditor) {
                    EtaDialogTitle(text = stringResource(R.string.sites_edit_definition))
                    EtaDialogContent {
                        EtaText(
                            text = stringResource(R.string.sites_edit_definition_hint),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                        EtaField(label = stringResource(R.string.sites_edit_definition_hint)) {
                            EtaTextArea(state = editorState, label = "")
                        }
                        editorError?.let { message ->
                            EtaInfoBar(
                                text = message,
                                tone = EtaInfoTone.Danger,
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.action_save),
                        confirmEnabled = !savingEditor,
                        confirmLoading = savingEditor,
                        onCancel = { showEditor = false },
                        onConfirm = {
                            savingEditor = true
                            editorError = null
                            scope.launch {
                                val raw = editorState.text.toString()
                                val builtin = current?.builtin == true
                                val result = withContext(Dispatchers.IO) {
                                    // 内置站点走"覆盖"（校验必须是内置），自定义站点走"导入"（允许任意 id）。
                                    if (builtin) SiteStore.saveOverride(context, raw)
                                    else SiteStore.import(context, raw)
                                }
                                savingEditor = false
                                result.fold(
                                    onSuccess = {
                                        showEditor = false
                                        refresh()
                                    },
                                    onFailure = { failure ->
                                        // 校验失败必须指出具体哪一项，不能只说"保存失败"。
                                        editorError = failure.message
                                            ?: context.getString(R.string.sites_edit_failed)
                                    },
                                )
                            }
                        },
                    )
                }
            EtaConfirmDialog(
                show = showRestore,
                title = stringResource(R.string.sites_restore),
                description = stringResource(R.string.sites_restore_confirm, current?.name.orEmpty()),
                confirmText = stringResource(R.string.sites_restore),
                destructive = true,
                onConfirm = {
                    showRestore = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            SiteStore.remove(context, siteId) &&
                                SiteOverrides.restoreBuiltin(context, siteId)
                        }
                        if (ok) {
                            refresh()
                        } else {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.sites_restore_failed),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                onDismiss = { showRestore = false },
            )
            // 关闭时保留最后一次非空值，让 EtaDialog 的退出动画播完；否则卸载是同一帧的，动画没机会跑。
            val target = testTarget ?: retainedTestTarget
            if (target != null) {
                EtaDialog(
                    onDismissRequest = { testTarget = null },
                    show = testTarget != null,
                    onDismissFinished = { if (testTarget == null) retainedTestTarget = null },
                ) {
                    EtaDialogTitle(text = target.title)
                    EtaDialogContent {
                        EtaText(
                            text = stringResource(R.string.sites_test_args_hint),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                        EtaField(label = stringResource(R.string.sites_test_args_label)) {
                            EtaTextArea(state = testArgsState, label = "")
                        }
                        testArgsError?.let { message ->
                            EtaInfoBar(
                                text = message,
                                tone = EtaInfoTone.Danger,
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.sites_test),
                        confirmEnabled = testing == null,
                        confirmLoading = testing != null,
                        onCancel = { testTarget = null },
                        onConfirm = {
                            // DialogFooter 不是 inline，这里不能用 return@ 做提前退出，
                            // 所以把失败路径写成 if/else。
                            val operation = target
                            val parsed = runCatching { JSONObject(testArgsState.text.toString()) }
                            if (operation == null) {
                                testTarget = null
                            } else if (parsed.isFailure) {
                                testArgsError = parsed.exceptionOrNull()?.message ?: "参数不是合法 JSON"
                            } else {
                                testArgsError = null
                                testTarget = null
                                testing = operation.name
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        SiteTester.test(
                                            context,
                                            current?.siteKey().orEmpty(),
                                            operation.name,
                                            parsed.getOrThrow(),
                                        )
                                    }
                                    testing = null
                                    testResult = result
                                }
                            }
                        },
                    )
                }
            }
            EtaNoticeDialog(
                show = testResult != null,
                title = stringResource(
                    if (testResult?.optBoolean("ok", false) == true) {
                        R.string.sites_test_ok
                    } else {
                        R.string.sites_test_failed
                    },
                ),
                description = testSummary(testResult),
                confirmText = stringResource(R.string.action_close),
                onConfirm = { testResult = null },
                onDismiss = { testResult = null },
            )
        },
    ) {
        if (loading) {
            if (loadingVisible) {
                item(key = "loading") {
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
            return@EtaScaffoldPage
        }
        if (current == null) {
            item(key = "missing") {
                EtaEmptyState(
                    title = stringResource(R.string.sites_missing),
                    icon = Icons.Rounded.Language,
                    action = {
                        EtaButton(
                            text = stringResource(R.string.action_back),
                            onClick = onBack,
                        )
                    },
                )
            }
            return@EtaScaffoldPage
        }

        item(key = "overview") {
            EtaSectionHeader(text = current.domains.joinToString("、"))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaSwitchItem(
                    title = stringResource(R.string.sites_enable),
                    summary = stringResource(R.string.sites_enable_summary),
                    checked = enabled,
                    onCheckedChange = { value ->
                        enabled = value
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                SiteSettingsRepository.setEnabled(context, current.id, value)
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
                    },
                )
                // 只有配了网页登录地址的站点才显示"登录"入口；哔咔这类纯 API 鉴权的站点没有网页登录页。
                if (current.loginUrl.isNotBlank()) {
                    EtaNavItem(
                        title = stringResource(R.string.sites_login),
                        summary = stringResource(
                            if (loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                        ),
                        onClick = { openLoginPage(context, current) },
                    )
                }
                loginHint?.let { hint ->
                    EtaInfoItem(
                        title = stringResource(R.string.sites_login_hint_title),
                        summary = hint,
                    )
                }
                // 需要密钥的站点（如哔咔）这里给入口，填了就能用。
                if (secretKeys.isNotEmpty()) {
                    EtaNavItem(
                        title = stringResource(R.string.sites_secrets_title),
                        summary = stringResource(R.string.sites_secrets_summary),
                        onClick = { showSecrets = true },
                    )
                }
            }
        }

        item(key = "capabilities_title") {
            EtaSectionHeader(text = stringResource(R.string.sites_capabilities))
        }
        if (current.operations.isEmpty()) {
            item(key = "capabilities", contentType = "site_empty") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaInfoItem(
                        title = stringResource(R.string.sites_no_capabilities_title),
                        summary = stringResource(
                            if (current.builtin) R.string.sites_no_capabilities_builtin
                            else R.string.sites_no_capabilities,
                        ),
                    )
                }
            }
        } else {
            etaCardRowItems(
                count = current.operations.size,
                key = { "capability_${current.operations[it].name}" },
                modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding),
                bottomPadding = EtaSpacing.m,
                contentType = "site_capability",
            ) { index ->
                val operation = current.operations[index]
                EtaNavItem(
                    title = operation.title,
                    summary = operation.description,
                    enabled = testing == null,
                    endActions = {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (operation.writes) {
                                EtaBadge(
                                    text = stringResource(R.string.sites_writes_badge),
                                    variant = EtaBadgeVariant.Destructive,
                                )
                            }
                            if (testing == operation.name) {
                                EtaText(
                                    text = stringResource(R.string.sites_test_running),
                                    style = Eta.typography.caption1,
                                    color = Eta.colors.mutedForeground,
                                )
                            } else {
                                EtaText(
                                    text = stringResource(R.string.sites_test),
                                    style = Eta.typography.caption1,
                                    color = Eta.colors.brandForeground,
                                )
                            }
                        }
                    },
                    onClick = {
                        if (testing != null) return@EtaNavItem
                        val required = SiteArguments.required(operation)
                        val defaults = SiteArguments.defaults(operation)
                        if (required.isEmpty()) {
                            // 无必填参数：直接用定义里的默认值跑。
                            testing = operation.name
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    SiteTester.test(context, current.siteKey(), operation.name)
                                }
                                testing = null
                                testResult = result
                            }
                        } else {
                            // 有必填参数：先让用户填，别直接报 SITE_ARGS_MISSING。
                            testArgsError = null
                            testArgsState.setTextAndPlaceCursorAtEnd(
                                JSONObject().also { json ->
                                    defaults.forEach { (key, value) -> json.put(key, value) }
                                }.toString(),
                            )
                            testTarget = operation
                        }
                    },
                )
            }
        }

        item(key = "network_title") {
            EtaSectionHeader(text = stringResource(R.string.sites_network))
        }
        item(key = "network") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = stringResource(R.string.sites_domains),
                    summary = current.domains.joinToString("、"),
                )
                EtaInfoItem(
                    title = stringResource(R.string.sites_referer),
                    summary = current.referer,
                )
                EtaInfoItem(
                    title = stringResource(R.string.sites_source),
                    summary = when {
                        // 内置站点被改过时要说清楚，否则用户以为还在用代码里那份。
                        current.builtin && overridden -> stringResource(R.string.sites_source_builtin_overridden)
                        current.builtin -> stringResource(R.string.sites_source_builtin)
                        else -> stringResource(R.string.sites_source_custom)
                    },
                )
            }
        }

        // 编辑定义：内置站点也能改——接口失效时这是唯一不用等发版的自救手段。
        item(key = "edit") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = stringResource(R.string.sites_edit_definition),
                    summary = stringResource(
                        if (current.builtin) R.string.sites_edit_definition_builtin
                        else R.string.sites_edit_definition_custom,
                    ),
                    onClick = {
                        editorState.setTextAndPlaceCursorAtEnd(SiteJson.encode(current))
                        editorError = null
                        showEditor = true
                    },
                )
                if (current.builtin) {
                    EtaInfoItem(
                        title = stringResource(R.string.sites_restore),
                        summary = stringResource(R.string.sites_restore_summary),
                        onClick = { showRestore = true },
                    )
                }
            }
        }

        item(key = "delete") {
            EtaDangerActionCard(
                text = stringResource(R.string.sites_delete),
                onClick = { showDelete = true },
            )
        }

        loadError?.let { message ->
            item(key = "load_error") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaInfoItem(
                        title = stringResource(R.string.sites_load_failed),
                        summary = message,
                    )
                }
            }
        }
    }
}

/** SiteDefinition 需要稳定可传给测试器的 id；这里包一层，避免把整个对象塞进 Intent 路由。 */
private fun SiteDefinition.siteKey(): String = id

private fun testSummary(result: JSONObject?): String {
    if (result == null) return ""
    val parts = mutableListOf<String>()
    result.optString("model_text").takeIf { it.isNotBlank() }?.let(parts::add)
    val status = result.optInt("http_status", 0)
    if (status > 0) parts.add("HTTP $status")
    result.optString("code").takeIf { it.isNotBlank() }?.let(parts::add)
    result.optString("message").takeIf { it.isNotBlank() }?.let(parts::add)
    val preview = result.optString("preview").takeIf { it.isNotBlank() }
    if (preview != null) parts.add(preview)
    return parts.joinToString("\n").ifBlank { "—" }
}

/** 详情页一次读取的全部状态；字段多了以后别再往 Triple 里塞。 */
internal data class SiteSnapshot(
    val site: SiteDefinition?,
    val enabled: Boolean,
    val loggedIn: Boolean,
    val overridden: Boolean,
    val readFailure: String?,
    val loginHint: String?,
    /** 该站点需要哪些密钥、已填了什么。放在 IO 线程算，组合期不碰文件。 */
    val secretKeys: List<String>,
    val secretValues: Map<String, String>,
)

/**
 * 上次成功读到的站点定义，按 id 存：每次进详情页都重建 state，
 * 没有它首帧是空白、数据到后整页出现，就是「闪跳」。
 */
private data class SiteDisplayCache(
    val site: SiteDefinition?,
    val enabled: Boolean,
    val loggedIn: Boolean,
    val overridden: Boolean,
    val loginHint: String?,
)

private val siteCacheLock = Any()
// 按 siteId 存：列表页会为每个站点预热，单槽会被最后一个站点覆盖，回到原站点反而没缓存。
private val cachedSites = HashMap<String, SiteDisplayCache>()

private fun lastSiteFor(siteId: String): SiteDisplayCache? = synchronized(siteCacheLock) {
    cachedSites[siteId]
}

internal fun publishLastSite(siteId: String, snapshot: SiteSnapshot) {
    synchronized(siteCacheLock) {
        cachedSites[siteId] = SiteDisplayCache(
            site = snapshot.site,
            enabled = snapshot.enabled,
            loggedIn = snapshot.loggedIn,
            overridden = snapshot.overridden,
            loginHint = snapshot.loginHint,
        )
    }
}
