package io.github.mangi.eta.ui.screens.sites

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.data.repository.SiteAuthHealthRepository
import io.github.mangi.eta.agent.site.SiteArguments
import io.github.mangi.eta.agent.site.SiteCatalog
import io.github.mangi.eta.agent.site.SiteDefinition
import io.github.mangi.eta.agent.site.SiteJson
import io.github.mangi.eta.agent.site.SiteSessions
import io.github.mangi.eta.agent.site.SiteOperation
import io.github.mangi.eta.agent.site.SiteOverrides
import io.github.mangi.eta.agent.site.SiteStore
import io.github.mangi.eta.agent.site.SiteTester
import io.github.mangi.eta.agent.site.SiteRuntimeStore
import io.github.mangi.eta.agent.site.SiteSecrets
import io.github.mangi.eta.data.repository.SiteSettingsRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Refresh
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
    var site by remember { mutableStateOf<SiteDefinition?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var loggedIn by remember { mutableStateOf(false) }
    // 内置站点是否被用户改过：改过就必须显示出来，否则看不出当前用的是哪份定义。
    var overridden by remember { mutableStateOf(false) }
    // cookie 名写错时的提示：不显示的话界面只说"未登录"，用户不知道是自己填错了。
    var loginHint by remember { mutableStateOf<String?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf<String?>(null) }
    var testResult by remember { mutableStateOf<JSONObject?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    val editorState = remember { TextFieldState() }
    var editorError by remember { mutableStateOf<String?>(null) }
    var savingEditor by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    // 试跑参数：有必填参数的操作需要用户填，否则只能跑无参操作。
    var testTarget by remember { mutableStateOf<SiteOperation?>(null) }
    val testArgsState = remember { TextFieldState() }
    var testArgsError by remember { mutableStateOf<String?>(null) }
    // 密钥编辑：缺哪个就列哪个，填了就能用；模型和用户都不用记字段名。
    var showSecrets by remember { mutableStateOf(false) }
    // 密钥列表与已填值由 refresh() 在 IO 线程算好，组合期只读这两个状态，不再碰文件。
    var requiredSecretKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var secretValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    suspend fun refresh() {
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
    }

    LaunchedEffect(siteId) { refresh() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) scope.launch { refresh() }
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
    ScaffoldPage(
        title = current?.name ?: stringResource(R.string.route_site_detail),
        onBack = onBack,
        actions = {
            if (current != null && current.operations.isNotEmpty()) {
                TopBarActionButton(
                    icon = MiuixIcons.Glass.Refresh,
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
            val backdrop = currentGlassOverlayBackdrop()
            // 密钥弹窗：每个需要的密钥一个输入框，保存后即生效。
            GlassDialog(
                show = showSecrets,
                backdrop = backdrop,
                title = stringResource(R.string.sites_secrets_title),
                summary = stringResource(R.string.sites_secrets_hint),
                onDismissRequest = { showSecrets = false },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    secretKeys.forEach { key ->
                        GlassTextField(
                            state = secretFieldStates.getValue(key),
                            lineLimits = TextFieldLineLimits.SingleLine,
                            label = key,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    DialogActions(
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
            }
            GlassDialog(
                show = showDelete,
                backdrop = backdrop,
                title = stringResource(R.string.sites_delete),
                summary = stringResource(R.string.sites_delete_confirm, current?.name.orEmpty()),
                onDismissRequest = { showDelete = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.sites_delete),
                    destructive = true,
                    onCancel = { showDelete = false },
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
                )
            }
            // 编辑定义：内置站点也能改。接口失效时这是唯一不用等发版的自救手段。
            GlassDialog(
                show = showEditor,
                backdrop = backdrop,
                title = stringResource(R.string.sites_edit_definition),
                summary = stringResource(R.string.sites_edit_definition_hint),
                onDismissRequest = { if (!savingEditor) showEditor = false },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextField(
                        state = editorState,
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 12),
                        label = stringResource(R.string.sites_edit_definition_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    editorError?.let { message ->
                        Text(
                            text = message,
                            color = MiuixTheme.colorScheme.error,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                    DialogActions(
                        confirmText = stringResource(R.string.action_save),
                        confirmEnabled = !savingEditor,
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
            }

            GlassDialog(
                show = showRestore,
                backdrop = backdrop,
                title = stringResource(R.string.sites_restore),
                summary = stringResource(R.string.sites_restore_confirm, current?.name.orEmpty()),
                onDismissRequest = { showRestore = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.sites_restore),
                    destructive = true,
                    onCancel = { showRestore = false },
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
                )
            }

            // 试跑参数：有必填参数的操作先在这里填，填错也当场说清楚。
            val target = testTarget
            GlassDialog(
                show = target != null,
                backdrop = backdrop,
                title = target?.title.orEmpty(),
                summary = stringResource(R.string.sites_test_args_hint),
                onDismissRequest = { testTarget = null },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextField(
                        state = testArgsState,
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
                        label = stringResource(R.string.sites_test_args_label),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    testArgsError?.let { message ->
                        Text(
                            text = message,
                            color = MiuixTheme.colorScheme.error,
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                    DialogActions(
                        confirmText = stringResource(R.string.sites_test),
                        confirmEnabled = testing == null,
                        onCancel = { testTarget = null },
                        onConfirm = {
                            // DialogActions 不是 inline，这里不能用 return@ 做提前退出，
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

            val result = testResult
            GlassDialog(
                show = result != null,
                backdrop = backdrop,
                title = stringResource(
                    if (result?.optBoolean("ok", false) == true) {
                        R.string.sites_test_ok
                    } else {
                        R.string.sites_test_failed
                    },
                ),
                summary = testSummary(result),
                onDismissRequest = { testResult = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.action_save),
                    onCancel = { testResult = null },
                    onConfirm = { testResult = null },
                )
            }
        },
    ) {
        if (current == null) {
            item(key = "missing") {
                ListEmptyState(title = stringResource(R.string.sites_missing))
            }
            return@ScaffoldPage
        }

        item(key = "overview") {
            SmallTitle(current.domains.joinToString("、"))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.sites_enable),
                    summary = stringResource(R.string.sites_enable_summary),
                    checked = enabled,
                    onCheckedChange = { value ->
                        enabled = value
                        if (!SiteSettingsRepository.setEnabled(context, current.id, value)) {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.sites_toggle_failed),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                        scope.launch { refresh() }
                    },
                )
                // 只有配了网页登录地址的站点才显示"登录"入口；哔咔这类纯 API 鉴权的站点没有网页登录页。
                if (current.loginUrl.isNotBlank()) {
                    ArrowPreference(
                        title = stringResource(R.string.sites_login),
                        summary = stringResource(
                            if (loggedIn) R.string.sites_login_state else R.string.sites_logout_state,
                        ),
                        onClick = { openLoginPage(context, current) },
                    )
                }
                loginHint?.let { hint ->
                    BasicComponent(
                        title = stringResource(R.string.sites_login_hint_title),
                        summary = hint,
                    )
                }
                // 需要密钥的站点（如哔咔）这里给入口，填了就能用。
                if (secretKeys.isNotEmpty()) {
                    ArrowPreference(
                        title = stringResource(R.string.sites_secrets_title),
                        summary = stringResource(R.string.sites_secrets_summary),
                        onClick = { showSecrets = true },
                    )
                }
            }
        }

        item(key = "capabilities_title") {
            SmallTitle(stringResource(R.string.sites_capabilities))
        }
        item(key = "capabilities") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (current.operations.isEmpty()) {
                    // 小标题已经写了「能力」，这里再写一次就成了重复标题；空状态该说的是"怎么加"。
                    // 内置站点与自定义站点的下一步不一样，分开说，别让人以为内置的也要自己写 JSON。
                    BasicComponent(
                        title = stringResource(R.string.sites_no_capabilities_title),
                        summary = stringResource(
                            if (current.builtin) R.string.sites_no_capabilities_builtin
                            else R.string.sites_no_capabilities,
                        ),
                    )
                } else {
                    current.operations.forEach { operation ->
                        ArrowPreference(
                            title = operation.title,
                            summary = operation.description,
                            endActions = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (operation.writes) {
                                        Text(
                                            text = stringResource(R.string.sites_writes_badge),
                                            style = MiuixTheme.textStyles.footnote2,
                                            color = MiuixTheme.colorScheme.error,
                                            modifier = Modifier.padding(end = 8.dp),
                                        )
                                    }
                                    if (testing == operation.name) {
                                        Text(
                                            text = stringResource(R.string.sites_test_running),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.sites_test),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        )
                                    }
                                }
                            },
                            onClick = {
                                if (testing != null) return@ArrowPreference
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
            }
        }

        item(key = "network_title") {
            SmallTitle(stringResource(R.string.sites_network))
        }
        item(key = "network") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.sites_domains),
                    summary = current.domains.joinToString("、"),
                )
                BasicComponent(
                    title = stringResource(R.string.sites_referer),
                    summary = current.referer,
                )
                BasicComponent(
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
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(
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
                    BasicComponent(
                        title = stringResource(R.string.sites_restore),
                        summary = stringResource(R.string.sites_restore_summary),
                        onClick = { showRestore = true },
                    )
                }
            }
        }

        item(key = "delete") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                BasicComponent(
                    title = stringResource(R.string.sites_delete),
                    titleColor = BasicComponentDefaults.titleColor(
                        color = MiuixTheme.colorScheme.error,
                    ),
                    // 完整确认语放在弹窗里（点删除才看得到），这里再写一遍就是重复。
                    summary = stringResource(R.string.sites_delete_summary),
                    onClick = { showDelete = true },
                )
            }
        }

        loadError?.let { message ->
            item(key = "load_error") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    BasicComponent(
                        title = stringResource(R.string.sites_load_failed),
                        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.error),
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
private data class SiteSnapshot(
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
