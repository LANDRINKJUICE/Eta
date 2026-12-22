package io.github.mangi.eta.ui.screens.tools

import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Security
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaChip
import io.github.mangi.eta.ui.design.components.EtaContentScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.etaCardRowItems
import io.github.mangi.eta.ui.model.AgentToolsAction
import io.github.mangi.eta.ui.model.AgentToolsUiState
import io.github.mangi.eta.ui.model.ToolGroupUi
import io.github.mangi.eta.ui.model.projectToolGroups
import io.github.mangi.eta.ui.state.rememberDeviceCapabilities
import kotlinx.coroutines.launch
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing

private const val ALL_GROUP_FILTER = "__all__"

@Composable
fun AgentToolsScreen(
    state: AgentToolsUiState,
    onAction: (AgentToolsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    remember(context.applicationContext) {
        Prefs.initLocal(context)
        true
    }
    val localPrefs = remember { Prefs.localAgentPreferences() }
    var disabledTools by remember { mutableStateOf(Prefs.disabledTools(localPrefs)) }
    DisposableEffect(localPrefs) {
        val target = localPrefs ?: return@DisposableEffect onDispose {}
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { changed, key ->
            if (key == Prefs.Keys.AGENT_DISABLED_TOOLS_JSON) {
                disabledTools = Prefs.disabledTools(changed)
            }
        }
        target.registerOnSharedPreferenceChangeListener(listener)
        onDispose { target.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val setToolEnabled: (String, Boolean) -> Unit = { toolId, enabled ->
        val canonical = Prefs.canonicalToolSwitchId(toolId)
        val next = disabledTools.toMutableSet().apply {
            if (enabled) {
                remove(toolId)
                remove(canonical)
            } else {
                add(canonical)
            }
        }
        disabledTools = next
        Prefs.setToolEnabled(toolId, enabled, EtaApp.serviceInstance)
    }

    val setGroupEnabled: (Collection<String>, Boolean) -> Unit = { toolIds, enabled ->
        val next = disabledTools.toMutableSet().apply {
            toolIds.forEach { id ->
                val canonical = Prefs.canonicalToolSwitchId(id)
                if (enabled) {
                    remove(id)
                    remove(canonical)
                } else {
                    add(canonical)
                }
            }
        }
        disabledTools = next
        Prefs.setToolsEnabled(toolIds, enabled, EtaApp.serviceInstance)
    }

    val capabilities = rememberDeviceCapabilities()
    var showAll by rememberSaveable { mutableStateOf(false) }
    var selectedGroupId by rememberSaveable { mutableStateOf(ALL_GROUP_FILTER) }
    val currentListState = rememberLazyListState()
    val allListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = if (showAll) 1 else 0, pageCount = { 2 })
    val currentPage by remember { derivedStateOf { pagerState.currentPage } }

    EtaContentScaffoldPage(
        title = stringResource(R.string.ui_tool_ability_9f0f80),
        onBack = { onAction(AgentToolsAction.NavigateBack) },
        modifier = modifier,
    ) {
        // tabs 与卡片同一条 16dp 页网格：全宽贴边会让「当前设备/全部能力」看起来和下面割裂。
        // 顶部留 8dp 与其它页 EtaTabs 的 vertical = s 一致——原信息条已删，不留白 tabs 会贴着标题。
        EtaTabs(
            tabs = listOf(
                stringResource(R.string.capability_current_device),
                stringResource(R.string.capability_all),
            ),
            selectedIndex = pagerState.targetPage,
            onSelect = { index ->
                showAll = index == 1
                coroutineScope.launch { pagerState.animateScrollToPage(index) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.s),
        )
        HorizontalPager(
            state = pagerState,
            // Column 给非 weight 子项的 maxHeight 是 Infinity，fillMaxSize 会把它设成 minHeight 而崩。
            modifier = Modifier.weight(1f).fillMaxWidth(),
            userScrollEnabled = false,
            beyondViewportPageCount = 0,
            key = { it },
        ) { page ->
            val pageShowAll = page == 1
            val pageListState = if (pageShowAll) allListState else currentListState
            val pageVisibleGroups = projectToolGroups(
                state.groups,
                pageShowAll,
                capabilities.root.isGranted,
                capabilities.tools.colorOs,
            )
            val pageFilterId = if (selectedGroupId == ALL_GROUP_FILTER || pageVisibleGroups.any { it.id == selectedGroupId }) {
                selectedGroupId
            } else {
                ALL_GROUP_FILTER
            }
            val pageDisplayedGroups = if (pageFilterId == ALL_GROUP_FILTER) {
                pageVisibleGroups
            } else {
                pageVisibleGroups.filter { it.id == pageFilterId }
            }
            LazyColumn(
                state = pageListState,
                modifier = Modifier.fillMaxSize(),
                // 卡片自己带 16dp 页网格外边距；列表再加 8dp 会变成 24dp，与 SectionHeader 不齐。
                contentPadding = PaddingValues(bottom = EtaSpacing.xxl),
            ) {
                item(key = "category-filter") {
                    ToolCategoryFilterStrip(
                        groups = pageVisibleGroups,
                        disabledTools = disabledTools,
                        selectedGroupId = pageFilterId,
                        onSelectGroup = { selectedGroupId = it },
                    )
                }
                if (pageFilterId == ALL_GROUP_FILTER) {
                    item(key = "capability-discovery") {
                        EtaCard(
                            modifier = Modifier
                                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                                .padding(top = EtaSpacing.xs, bottom = EtaSpacing.s),
                        ) {
                            EtaNavItem(
                                title = stringResource(R.string.capability_enhancements),
                                summary = stringResource(R.string.capability_enhancements_summary),
                                // 和 ToolSwitchRow 同构：EtaItemLayout 的 startAction 不带尾部间距，
                                // 不包这一层 12dp 会让 Root 行文字贴着图标、比下面整列左移 12dp。
                                startAction = {
                                    Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                                        EtaIcon(
                                            icon = Icons.Rounded.Security,
                                            contentDescription = null,
                                            tint = Eta.colors.brandCompound,
                                            size = EtaDimens.icon,
                                        )
                                    }
                                },
                                onClick = { onAction(AgentToolsAction.OpenEnhancements) },
                            )
                        }
                    }
                }
                pageDisplayedGroups.forEach { group ->
                    val enabledCount = group.tools.count { Prefs.isToolEnabledInSet(it.id, disabledTools) }
                    val allEnabled = enabledCount == group.tools.size
                    item(key = "${group.id}-title") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = EtaDimens.pageHorizontalPadding),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                // SectionHeader 自带 16dp 起点，这里已经在外层加了 16，改成 0 避免双倍。
                                EtaSectionHeader(text = "${group.title} · $enabledCount/${group.tools.size}", horizontalPadding = EtaDimens.zero)
                            }
                            GroupBatchTogglePill(
                                allEnabled = allEnabled,
                                onToggleAll = {
                                    setGroupEnabled(group.tools.map { it.id }, !allEnabled)
                                },
                            )
                        }
                    }
                    etaCardRowItems(
                        count = group.tools.size,
                        key = { "${group.id}_tool_${group.tools[it].id}" },
                        modifier = Modifier.padding(horizontal = EtaDimens.pageHorizontalPadding),
                        bottomPadding = EtaSpacing.m,
                        contentType = "tool_switch_row",
                    ) { index ->
                        val tool = group.tools[index]
                        ToolSwitchRow(
                            tool = tool,
                            checked = Prefs.isToolEnabledInSet(tool.id, disabledTools),
                            onCheckedChange = { enabled -> setToolEnabled(tool.id, enabled) },
                            rootGranted = capabilities.root.isGranted,
                            capabilities = capabilities.tools,
                            onAction = onAction,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCategoryFilterStrip(
    groups: List<ToolGroupUi>,
    disabledTools: Set<String>,
    selectedGroupId: String,
    onSelectGroup: (String) -> Unit,
) {
    val totalCount = groups.sumOf { it.tools.size }
    val totalEnabled = groups.sumOf { group ->
        group.tools.count { Prefs.isToolEnabledInSet(it.id, disabledTools) }
    }
    val allLabel = stringResource(R.string.ui_misc_filter_all)
    val chips = remember(groups, totalEnabled, totalCount, disabledTools, allLabel) {
        buildList {
            add(ALL_GROUP_FILTER to "$allLabel $totalEnabled/$totalCount")
            groups.forEach { group ->
                val enabled = group.tools.count { Prefs.isToolEnabledInSet(it.id, disabledTools) }
                add(group.id to "${group.title} $enabled/${group.tools.size}")
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            // 列表横向内边距已去掉，这里补回 16dp 页网格。
            .padding(horizontal = EtaDimens.pageHorizontalPadding, vertical = EtaSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        chips.forEach { (key, label) ->
            EtaChip(
                text = label,
                selected = key == selectedGroupId,
                onClick = { onSelectGroup(key) },
            )
        }
    }
}

@Composable
internal fun GroupBatchTogglePill(
    allEnabled: Boolean,
    onToggleAll: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val label = stringResource(if (allEnabled) R.string.ui_misc_disable_all else R.string.ui_misc_enable_all)
    // 分组批量开关是行尾动作：用描边容器按钮，和左侧 chip 行视觉重量一致。
    EtaButton(
        text = label,
        onClick = onToggleAll,
        enabled = enabled,
        variant = EtaButtonVariant.Outline,
        modifier = modifier,
    )
}
