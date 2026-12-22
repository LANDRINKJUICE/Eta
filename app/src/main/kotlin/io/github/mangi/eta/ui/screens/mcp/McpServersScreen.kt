package io.github.mangi.eta.ui.screens.mcp

import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.mcp.McpServerManager
import io.github.mangi.eta.agent.mcp.validateMcpEndpoint
import io.github.mangi.eta.data.model.McpAuthorizationType
import io.github.mangi.eta.data.model.McpDiscoveryTruncation
import io.github.mangi.eta.data.model.McpProtocolMode
import io.github.mangi.eta.data.model.McpServerSetting
import io.github.mangi.eta.data.model.McpToolDefinition
import io.github.mangi.eta.data.repository.McpServerRepository
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDangerActionCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaDialogContent
import io.github.mangi.eta.ui.design.components.EtaDialogFooter
import io.github.mangi.eta.ui.design.components.EtaDialogTitle
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaInputField
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaSwitchIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.screens.tools.GroupBatchTogglePill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun McpServersScreen(
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // 首帧用 null 表示「flow 还没发第一笔」：先用 emptyList 会闪一次「还没有服务器」的空态。
    val serverList by McpServerRepository.serversFlow()
        .collectAsStateWithLifecycle<List<McpServerSetting>?>(initialValue = null)
    val servers = serverList.orEmpty()
    var showAdd by remember { mutableStateOf(false) }
    val nameState = remember { TextFieldState() }
    val urlState = remember { TextFieldState() }
    val tokenState = remember { TextFieldState() }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<Pair<String, EtaInfoTone>?>(null) }
    var tokenVisible by remember { mutableStateOf(false) }

    val totalTools = servers.sumOf { it.tools.size }
    val totalEnabledTools = servers.sumOf { server ->
        server.tools.count { it.name in server.enabledToolNames }
    }
    val allServersToolsEnabled = totalTools > 0 && totalEnabledTools == totalTools
    val onToggleAllServersTools: () -> Unit = {
        val target = !allServersToolsEnabled
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    McpServerRepository.setAllServersToolsEnabled(target)
                }
            }.onFailure { failure ->
                // 批量开关失败要让整页看得见，否则用户只看到开关弹回却不知道写盘失败。
                feedback = (failure.message ?: resources.getString(R.string.settings_write_failed)) to EtaInfoTone.Danger
            }
        }
    }

    val onConfirmAdd: () -> Unit = {
        val normalizedName = nameState.text.toString().trim()
        val normalizedUrl = urlState.text.toString().trim()
        val token = tokenState.text.toString()
        feedback = null
        error = when {
            normalizedName.isBlank() -> resources.getString(R.string.mcp_name_required)
            else -> runCatching { validateMcpEndpoint(normalizedUrl) }
                .exceptionOrNull()?.message
        }
        if (error == null) {
            scope.launch {
                working = true
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val draft = McpServerSetting(
                            id = "",
                            name = normalizedName,
                            url = normalizedUrl,
                            protocolMode = McpProtocolMode.AUTO,
                            authorizationType = if (token.isBlank()) {
                                McpAuthorizationType.NONE
                            } else {
                                McpAuthorizationType.BEARER
                            },
                        )
                        val discovered = McpServerManager.discover(draft, token)
                        McpServerRepository.add(discovered, token)
                    }
                }
                working = false
                result.onSuccess {
                    showAdd = false
                    nameState.clearText()
                    urlState.clearText()
                    tokenState.clearText()
                    error = null
                    val messageRes = if (it.toolsTruncationReason != null) {
                        R.string.mcp_server_added_truncated
                    } else {
                        R.string.mcp_server_added
                    }
                    feedback = resources.getString(messageRes, it.tools.size) to EtaInfoTone.Success
                }.onFailure {
                    error = it.message ?: resources.getString(R.string.mcp_connection_failed)
                    feedback = error.orEmpty() to EtaInfoTone.Danger
                }
            }
        }
    }

    EtaScaffoldPage(
        title = stringResource(R.string.route_mcp_servers),
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.mcp_add_server),
                onClick = { showAdd = true },
            )
        },
        overlay = {
                EtaDialog(onDismissRequest = { if (!working) showAdd = false }, show = showAdd) {
                    EtaDialogTitle(text = stringResource(R.string.mcp_add_server))
                    EtaDialogContent {
                        EtaField(label = stringResource(R.string.mcp_server_name)) {
                            EtaInputField(state = nameState, label = stringResource(R.string.mcp_server_name), enabled = !working)
                        }
                        EtaField(label = stringResource(R.string.mcp_server_url)) {
                            EtaInputField(
                                state = urlState,
                                label = stringResource(R.string.mcp_server_url),
                                enabled = !working,
                                keyboardType = KeyboardType.Uri,
                            )
                        }
                        EtaField(label = stringResource(R.string.mcp_bearer_optional)) {
                            EtaSecureTextField(
                                state = tokenState,
                                label = stringResource(R.string.mcp_bearer_optional),
                                enabled = !working,
                                visible = tokenVisible,
                                onVisibleChange = { tokenVisible = it },
                            )
                        }
                        error?.let {
                            EtaInfoBar(
                                text = it,
                                tone = EtaInfoTone.Danger,
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = if (working) {
                            stringResource(R.string.mcp_connecting)
                        } else {
                            stringResource(R.string.mcp_add_server)
                        },
                        onCancel = { showAdd = false },
                        onConfirm = onConfirmAdd,
                        confirmEnabled = !working,
                        confirmLoading = working,
                    )
                }
        },
    ) {
        feedback?.let { (message, tone) ->
            item(key = "feedback") {
                EtaInfoBar(
                    text = message,
                    tone = tone,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(top = EtaSpacing.s),
                )
            }
        }
        item(key = "servers") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    EtaSectionHeader(
                        text = stringResource(R.string.mcp_configured_servers, servers.size),
                        horizontalPadding = EtaDimens.zero,
                    )
                }
                if (totalTools > 0) {
                    GroupBatchTogglePill(
                        allEnabled = allServersToolsEnabled,
                        onToggleAll = onToggleAllServersTools,
                    )
                }
            }
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                if (serverList == null) {
                    // 首帧还在等 flow 的第一笔：什么都不画，不能把空态当作真的一份都没有。
                } else if (servers.isEmpty()) {
                    EtaEmptyState(
                        title = stringResource(R.string.mcp_empty_title),
                        description = stringResource(R.string.mcp_empty_summary),
                        icon = Icons.Rounded.Hub,
                        action = {
                            EtaButton(
                                text = stringResource(R.string.mcp_add_server),
                                variant = EtaButtonVariant.Primary,
                                onClick = { showAdd = true },
                            )
                        },
                    )
                } else {
                    servers.forEach { server ->
                        val summaryRes = if (server.toolsTruncationReason != null) {
                            R.string.mcp_server_row_summary_truncated
                        } else {
                            R.string.mcp_server_row_summary
                        }
                        EtaNavItem(
                            title = server.name,
                            summary = stringResource(
                                summaryRes,
                                server.activeTools.size,
                                server.tools.size,
                            ),
                            startAction = { EtaIcon(icon = Icons.Rounded.Hub, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                            onClick = { onNavigate(AppRoute.McpServerDetail(server.id)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun McpServerDetailScreen(
    serverId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    // 首帧用 null 表示「flow 还没发第一笔」：emptyList 会先闪一次「服务器不存在」的空态。
    val serverList by McpServerRepository.serversFlow()
        .collectAsStateWithLifecycle<List<McpServerSetting>?>(initialValue = null)
    val server = serverList?.firstOrNull { it.id == serverId }
    var working by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Pair<String, EtaInfoTone>?>(null) }
    var showDelete by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    var tokenVisible by remember { mutableStateOf(false) }
    val tokenState = remember { TextFieldState() }

    var optimisticServerEnabled by remember(server?.id, server?.enabled) {
        mutableStateOf(server?.enabled ?: true)
    }
    var optimisticEnabledTools by remember(server?.id, server?.enabledToolNames) {
        mutableStateOf(server?.enabledToolNames.orEmpty())
    }

    val onToggleServerEnabled: (Boolean) -> Unit = { enabled ->
        val current = server
        if (current != null) {
            val previous = optimisticServerEnabled
            optimisticServerEnabled = enabled
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        McpServerRepository.update(current.copy(enabled = enabled))
                    }
                }.onFailure { failure ->
                    optimisticServerEnabled = previous
                    feedback = (failure.message ?: resources.getString(R.string.settings_write_failed)) to EtaInfoTone.Danger
                }
            }
        }
    }

    val onToggleTool: (McpToolDefinition, Boolean) -> Unit = { tool, enabled ->
        val previous = optimisticEnabledTools
        optimisticEnabledTools = previous.toMutableSet().apply {
            if (enabled) add(tool.name) else remove(tool.name)
        }
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    McpServerRepository.setToolEnabled(serverId, tool.name, enabled)
                }
            }.onFailure { failure ->
                optimisticEnabledTools = previous
                feedback = (failure.message ?: resources.getString(R.string.settings_write_failed)) to EtaInfoTone.Danger
            }
        }
    }

    val onToggleAllTools: (Boolean) -> Unit = { enabled ->
        val current = server
        if (current != null) {
            val previous = optimisticEnabledTools
            optimisticEnabledTools = if (enabled) {
                current.tools.mapTo(linkedSetOf()) { it.name }
            } else {
                emptySet()
            }
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        McpServerRepository.setAllToolsEnabled(serverId, enabled)
                    }
                }.onFailure { failure ->
                    optimisticEnabledTools = previous
                    feedback = (failure.message ?: resources.getString(R.string.settings_write_failed)) to EtaInfoTone.Danger
                }
            }
        }
    }

    val onRefresh: () -> Unit = {
        scope.launch {
            working = true
            val result = withContext(Dispatchers.IO) {
                runCatching { McpServerManager.refresh(serverId) }
            }
            working = false
            // 刷新结果（成功条数或失败原因）要留在页面上，不能只靠 Toast 一闪而过。
            feedback = result.fold(
                onSuccess = {
                    val messageRes = if (it.toolsTruncationReason != null) {
                        R.string.mcp_refreshed_truncated
                    } else {
                        R.string.mcp_refreshed
                    }
                    resources.getString(messageRes, it.tools.size) to EtaInfoTone.Success
                },
                onFailure = {
                    (it.message ?: resources.getString(R.string.mcp_refresh_failed)) to EtaInfoTone.Danger
                },
            )
        }
    }

    val saveToken: () -> Unit = {
        server?.let { current ->
            val token = tokenState.text.toString()
            scope.launch(Dispatchers.IO) {
                McpServerRepository.update(
                    current.copy(
                        authorizationType = if (token.isBlank()) {
                            McpAuthorizationType.NONE
                        } else {
                            McpAuthorizationType.BEARER
                        },
                    ),
                    bearerToken = token,
                )
            }
            tokenState.clearText()
            showToken = false
        }
    }

    EtaScaffoldPage(
        title = server?.name ?: stringResource(R.string.route_mcp_server_detail),
        onBack = onBack,
        actions = {
            EtaIconButton(
                icon = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.mcp_refresh_tools),
                enabled = server != null && !working,
                onClick = onRefresh,
            )
        },
        overlay = {
                EtaDialog(onDismissRequest = { showToken = false }, show = showToken) {
                    EtaDialogTitle(text = stringResource(R.string.mcp_update_token))
                    EtaDialogContent {
                        EtaText(
                            text = stringResource(R.string.mcp_update_token_summary),
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                        )
                        EtaField(label = stringResource(R.string.mcp_bearer_token)) {
                            EtaSecureTextField(
                                state = tokenState,
                                label = stringResource(R.string.mcp_bearer_token),
                                visible = tokenVisible,
                                onVisibleChange = { tokenVisible = it },
                            )
                        }
                    }
                    EtaDialogFooter(
                        confirmText = stringResource(R.string.action_save),
                        onCancel = { showToken = false },
                        onConfirm = saveToken,
                    )
                }
            EtaConfirmDialog(
                show = showDelete,
                title = stringResource(R.string.mcp_delete_server),
                description = stringResource(R.string.mcp_delete_confirm, server?.name.orEmpty()),
                confirmText = stringResource(R.string.ui_delete_3755f5),
                destructive = true,
                onConfirm = {
                    scope.launch {
                        withContext(Dispatchers.IO) { McpServerRepository.delete(serverId) }
                        onBack()
                    }
                },
                onDismiss = { showDelete = false },
            )
        },
    ) {
        feedback?.let { (message, tone) ->
            item(key = "feedback") {
                EtaInfoBar(
                    text = message,
                    tone = tone,
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(top = EtaSpacing.s),
                )
            }
        }
        if (serverList == null) {
            // 还在读：先不画空态，等第一笔到了再判断这份服务器在不在。
            return@EtaScaffoldPage
        }
        if (server == null) {
            item(key = "missing") {
                EtaEmptyState(
                    title = stringResource(R.string.mcp_server_missing),
                    icon = Icons.Rounded.Hub,
                )
            }
            return@EtaScaffoldPage
        }
        item(key = "server") {
            EtaSectionHeader(text = stringResource(R.string.mcp_server_settings))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaSwitchItem(
                    title = stringResource(R.string.mcp_enable_server),
                    summary = server.url,
                    checked = optimisticServerEnabled,
                    onCheckedChange = onToggleServerEnabled,
                )
                EtaNavItem(
                    title = stringResource(R.string.mcp_update_token),
                    summary = stringResource(
                        if (server.authorizationType == McpAuthorizationType.BEARER) {
                            R.string.mcp_token_configured
                        } else {
                            R.string.mcp_no_authentication
                        },
                    ),
                    onClick = { showToken = true },
                )
            }
        }

        val enabledCount = server.tools.count { it.name in optimisticEnabledTools }
        val allEnabled = server.tools.isNotEmpty() && enabledCount == server.tools.size
        item(key = "tools-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = EtaDimens.pageHorizontalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    EtaSectionHeader(
                        text = stringResource(
                            R.string.ui_misc_mcp_tools_enabled_header,
                            stringResource(R.string.mcp_tools_count, server.tools.size),
                            enabledCount,
                        ),
                        horizontalPadding = EtaDimens.zero,
                    )
                }
                if (server.tools.isNotEmpty()) {
                    GroupBatchTogglePill(
                        allEnabled = allEnabled,
                        onToggleAll = { onToggleAllTools(!allEnabled) },
                    )
                }
            }
        }

        server.toolsTruncationReason?.let { reason ->
            item(key = "tools-truncated") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaInfoItem(
                        title = stringResource(R.string.mcp_tools_truncated_title, server.tools.size),
                        summary = stringResource(reason.summaryRes()),
                    )
                }
            }
        }

        if (server.tools.isEmpty()) {
            item(key = "tools-empty") {
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaEmptyState(
                        title = stringResource(R.string.mcp_no_tools),
                        description = stringResource(R.string.mcp_refresh_tools_hint),
                        icon = Icons.Rounded.Refresh,
                    )
                }
            }
        } else {
            itemsIndexed(
                items = server.tools,
                key = { _, tool -> "mcp-tool-${tool.name}" },
            ) { _, tool ->
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.xs),
                ) {
                    McpToolSwitchRow(
                        tool = tool,
                        checked = tool.name in optimisticEnabledTools,
                        onCheckedChange = { enabled -> onToggleTool(tool, enabled) },
                    )
                }
            }
        }

        item(key = "delete") {
            EtaDangerActionCard(
                text = stringResource(R.string.mcp_delete_server),
                onClick = { showDelete = true },
            )
        }
    }
}

/**
 * MCP 单个工具行：
 * - 顶行左侧展示工具名称，右侧固定放置开关（展开长说明时开关仍保持在顶行右侧，绝不被长文挤到底部）；
 * - 说明默认折叠为 1～2 行紧凑摘要，长说明提供「展开 / 收起」并按 Markdown 排版展示全文。
 */
@Composable
private fun McpToolSwitchRow(
    tool: McpToolDefinition,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val displayTitle = tool.title.ifBlank { tool.name }
    val showRawName = tool.title.isNotBlank() && tool.title != tool.name
    val fallbackSummary = if (tool.readOnlyHint == true) {
        stringResource(R.string.mcp_read_only_tool)
    } else {
        stringResource(R.string.mcp_may_modify_data)
    }
    val rawDescription = tool.description.trim()
    val collapsedPreview = remember(rawDescription, fallbackSummary) {
        if (rawDescription.isBlank()) fallbackSummary else collapseDescriptionPreview(rawDescription)
    }
    val isinherentlyMultiLine = remember(rawDescription) {
        rawDescription.count { it == '\n' } >= 2 || rawDescription.length > 90
    }
    var hasVisualOverflow by remember(collapsedPreview) { mutableStateOf(false) }
    var expanded by rememberSaveable(tool.name) { mutableStateOf(false) }
    val canExpand = rawDescription.isNotBlank() && (isinherentlyMultiLine || hasVisualOverflow || expanded)
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val switchInteraction = remember { MutableInteractionSource() }
    val switchPressed by switchInteraction.collectIsPressedAsState()
    val switchScale = rememberEtaPressScale(switchPressed)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.touchTarget)
                // 行与内嵌开关各自只切一次：行用普通 clickable，避免两个 Role.Switch 双触发。
                .clickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    enabled = true,
                    role = Role.Button,
                    onClick = { onCheckedChange(!checked) },
                )
                .graphicsLayer { alpha = if (rowPressed) 0.94f else 1f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                EtaText(
                    text = displayTitle,
                    style = Eta.typography.body1Strong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showRawName) {
                    EtaText(
                        text = tool.name,
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(EtaSpacing.m))
            Box(
                modifier = Modifier
                    .toggleable(
                        value = checked,
                        interactionSource = switchInteraction,
                        indication = null,
                        enabled = true,
                        role = Role.Switch,
                        onValueChange = onCheckedChange,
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
                    EtaSwitchIndicator(checked = checked)
                }
            }
        }

        Spacer(Modifier.height(EtaSpacing.xs))

        if (!expanded) {
            BasicText(
                text = collapsedPreview,
                style = Eta.typography.caption1.copy(color = Eta.colors.mutedForeground),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (result.hasVisualOverflow != hasVisualOverflow) {
                        hasVisualOverflow = result.hasVisualOverflow
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (canExpand) {
                            Modifier.clickable { expanded = true }
                        } else {
                            Modifier
                        },
                    ),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = EtaSpacing.xs)
                    .clip(EtaShapes.medium)
                    .background(Eta.colors.muted)
                    .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
            ) {
                StaticMarkdown(
                    content = rawDescription,
                    tone = MarkdownTone.Thinking,
                )
            }
        }

        if (canExpand) {
            EtaTextButton(
                text = stringResource(
                    if (expanded) R.string.ui_misc_collapse_description else R.string.ui_misc_expand_description,
                ),
                onClick = { expanded = !expanded },
            )
        }
    }
}

/** 将可能带大量换行、标题井号与列表前缀的 MCP 工具原始说明收敛为紧凑的折叠态预览文本。 */
internal fun collapseDescriptionPreview(raw: String): String =
    raw.lineSequence()
        .map { line ->
            line.trim()
                .removePrefix("### ")
                .removePrefix("## ")
                .removePrefix("# ")
                .removePrefix("- ")
                .removePrefix("* ")
                .trim()
        }
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

private fun McpDiscoveryTruncation.summaryRes(): Int = when (this) {
    McpDiscoveryTruncation.TOOL_LIMIT -> R.string.mcp_tools_truncated_tool_limit
    McpDiscoveryTruncation.PAGE_LIMIT -> R.string.mcp_tools_truncated_page_limit
    McpDiscoveryTruncation.SIZE_LIMIT -> R.string.mcp_tools_truncated_size_limit
    McpDiscoveryTruncation.CURSOR_LOOP -> R.string.mcp_tools_truncated_cursor_loop
}
