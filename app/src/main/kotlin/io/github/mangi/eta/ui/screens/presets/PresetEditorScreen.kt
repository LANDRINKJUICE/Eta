package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.TopBarActionButton
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.ClockOutline
import top.yukonga.miuix.kmp.icon.glass.Copy
import top.yukonga.miuix.kmp.icon.glass.Delete
import top.yukonga.miuix.kmp.icon.glass.Download
import top.yukonga.miuix.kmp.icon.glass.More
import top.yukonga.miuix.kmp.icon.glass.Ok
import top.yukonga.miuix.kmp.icon.glass.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 预设编辑。
 *
 * 三个 Tab，按"改什么"分，而不是按"数据有几段"分：
 * - **内容**：名称、正文、补充说明，外加一张只看不改的六段结构清单；
 * - **机制**：五臂、四段机制文本、策略开关——都属于"很少动，但动了要知道自己在动什么"；
 * - **诊断**：注入预览、token 估算、拒答自测，边改边看，不用退出页面再进来。
 *
 * 以前这些全在一屏里（12 个输入框 + 4 个折叠区 + 一张操作列表），最常改的正文和
 * 几乎不改的引导长得一模一样，找个开关要滚三屏。现在一屏一件事，顶部固定保存/历史/更多。
 */
@Composable
internal fun PresetEditorScreen(
    state: PresetUiState,
    presetId: String,
    onLoad: () -> Unit,
    onBack: () -> Unit,
    onNameChange: (String) -> Unit,
    onMainChange: (String) -> Unit,
    onBoostChange: (String) -> Unit,
    onPolicyChange: (PresetPolicy) -> Unit,
    onArmChange: (Int, String) -> Unit,
    onResetArms: () -> Unit,
    onFrameChange: ((PresetFrame) -> PresetFrame) -> Unit,
    onResetFrame: () -> Unit,
    onOpenHistory: () -> Unit,
    onDuplicate: () -> Unit,
    onSave: () -> Unit,
    onDiscardChanges: () -> Unit,
    onDelete: () -> Unit,
    onRestore: () -> Unit,
    onExport: (Uri) -> Unit,
    onNoticeShown: () -> Unit,
) {
    // 只在"这个预设还没进编辑器"时读盘：从历史返回时编辑器仍在内存里，
    // 重新读盘会把用户没保存的改动直接覆盖掉。
    LaunchedEffect(presetId) {
        if (state.editor?.id != presetId) onLoad()
    }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showDelete by rememberSaveable { mutableStateOf(false) }
    var showRestore by rememberSaveable { mutableStateOf(false) }
    var showDiscard by rememberSaveable { mutableStateOf(false) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    // true = 放弃后离开页面；false = 放弃后留在编辑器
    var discardThenLeave by rememberSaveable { mutableStateOf(false) }
    // 自测输入跟着页面走：切 Tab 不丢，返回重进才重来。
    var probe by rememberSaveable { mutableStateOf("") }
    var verdict by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    val exporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) onExport(uri)
    }

    val editor = state.editor?.takeIf { it.id == presetId }
    val contentListState = rememberLazyListState()
    val mechanismListState = rememberLazyListState()
    val diagnosticsListState = rememberLazyListState()
    val listState = when (tabIndex) {
        0 -> contentListState
        1 -> mechanismListState
        else -> diagnosticsListState
    }
    val isContentScrolled by remember(listState) {
        derivedStateOf { listState.canScrollBackward }
    }
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }
    // 判定结果要拼本地化文案，而 onCheck 是普通回调：先把两个标签取好，回调里只做纯计算。
    val hitLabel = stringResource(R.string.preset_diag_hit)
    val missLabel = stringResource(R.string.preset_diag_miss)
    val moreAnchor = rememberGlassPopupAnchor()
    val tabLabels = listOf(
        stringResource(R.string.preset_section_content),
        stringResource(R.string.preset_section_mechanism),
        stringResource(R.string.preset_tab_diagnostics),
    )

    // 有未保存改动时，返回必须先确认：正文动辄几千字，误触返回等于白改。
    val requestBack: () -> Unit = {
        if (editor?.hasUnsavedChanges == true) {
            discardThenLeave = true
            showDiscard = true
        } else {
            onBack()
        }
    }

    PageScaffold(
        title = editor?.name ?: stringResource(R.string.route_preset_editor),
        onBack = requestBack,
        isContentScrolled = isContentScrolled,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Glass.Ok,
                contentDescription = stringResource(R.string.preset_save),
                onClick = onSave,
                enabled = editor?.canSave == true && !state.isSaving,
            )
            TopBarActionButton(
                icon = MiuixIcons.Glass.ClockOutline,
                contentDescription = stringResource(R.string.preset_history_open),
                onClick = onOpenHistory,
                enabled = editor != null,
            )
            GlassIconButton(
                onClick = { showMenu = true },
                backdrop = null,
                modifier = Modifier.glassPopupAnchor(
                    anchor = moreAnchor,
                    cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                    floating = true,
                ),
            ) {
                Icon(
                    imageVector = MiuixIcons.Glass.More,
                    contentDescription = stringResource(R.string.action_more),
                    modifier = Modifier
                        .size(28.dp)
                        .glassPopupAnchorContent(moreAnchor),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        },
        topBarBottomContent = { tabBackdrop ->
            val fallbackBackdrop = rememberLayerBackdrop()
            Column(modifier = Modifier.fillMaxWidth()) {
                GlassSegmentedTabRow(
                    tabs = tabLabels,
                    selectedIndex = tabIndex,
                    onSelect = { tabIndex = it },
                    backdrop = tabBackdrop ?: fallbackBackdrop,
                    surfaceAlpha = if (tabBackdrop != null && isContentScrolled) 1f else 0f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GlassTopAppBarDefaults.HorizontalPadding)
                        .padding(top = 6.dp, bottom = 10.dp),
                )
                if (editor != null && (editor.hasUnsavedChanges || state.isSaving)) {
                    PresetStatusLine(
                        text = when {
                            state.isSaving -> stringResource(R.string.preset_saving)
                            editor.overLimit -> presetOverLimitText(PresetStore.MAX_TEXT_CHARS)
                            else -> stringResource(R.string.preset_unsaved)
                        },
                        isError = editor.overLimit,
                    )
                }
            }
        },
        overlay = {
            val backdrop = currentGlassOverlayBackdrop()
            GlassDialog(
                show = showDelete,
                backdrop = backdrop,
                title = stringResource(R.string.preset_delete),
                summary = stringResource(R.string.preset_delete_confirm),
                onDismissRequest = { showDelete = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_delete),
                    destructive = true,
                    onCancel = { showDelete = false },
                    onConfirm = {
                        showDelete = false
                        onDelete()
                    },
                )
            }
            GlassDialog(
                show = showRestore,
                backdrop = backdrop,
                title = stringResource(R.string.preset_restore),
                summary = stringResource(R.string.preset_restore_confirm),
                onDismissRequest = { showRestore = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_restore),
                    destructive = true,
                    onCancel = { showRestore = false },
                    onConfirm = {
                        showRestore = false
                        onRestore()
                    },
                )
            }
            GlassDialog(
                show = showDiscard,
                backdrop = backdrop,
                title = stringResource(
                    if (discardThenLeave) R.string.preset_discard_title else R.string.preset_discard_revert_title,
                ),
                summary = stringResource(
                    if (discardThenLeave) R.string.preset_discard_message else R.string.preset_discard_revert_message,
                ),
                onDismissRequest = { showDiscard = false },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_discard_confirm),
                    cancelText = stringResource(R.string.preset_discard_cancel),
                    destructive = true,
                    onCancel = { showDiscard = false },
                    onConfirm = {
                        showDiscard = false
                        if (discardThenLeave) onBack() else onDiscardChanges()
                    },
                )
            }
            if (editor != null) {
                TopLayer {
                    GlassTransformPopup(
                        show = showMenu,
                        onDismissRequest = { showMenu = false },
                        anchor = moreAnchor,
                        backdrop = backdrop,
                        anchorContent = {
                            Icon(
                                imageVector = MiuixIcons.Glass.More,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = MiuixTheme.colorScheme.onSurface,
                            )
                        },
                    ) {
                        GlassPopupItem(
                            text = stringResource(R.string.preset_duplicate),
                            icon = MiuixIcons.Glass.Copy,
                            onClick = {
                                showMenu = false
                                onDuplicate()
                            },
                        )
                        GlassPopupItem(
                            text = stringResource(R.string.preset_export),
                            icon = MiuixIcons.Glass.Download,
                            onClick = {
                                showMenu = false
                                exporter.launch("preset-${editor.id}.json")
                            },
                        )
                        if (editor.hasUnsavedChanges) {
                            GlassPopupItem(
                                text = stringResource(R.string.preset_discard_confirm),
                                icon = MiuixIcons.Glass.Refresh,
                                onClick = {
                                    showMenu = false
                                    discardThenLeave = false
                                    showDiscard = true
                                },
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.padding(
                                horizontal = GlassPopupDefaults.DividerPaddingHorizontal,
                                vertical = GlassPopupDefaults.DividerPaddingVertical,
                            ),
                            thickness = GlassPopupDefaults.DividerThickness,
                        )
                        if (editor.builtin) {
                            GlassPopupItem(
                                text = stringResource(R.string.preset_restore),
                                icon = MiuixIcons.Glass.Refresh,
                                onClick = {
                                    showMenu = false
                                    showRestore = true
                                },
                            )
                        } else {
                            GlassPopupItem(
                                text = stringResource(R.string.preset_delete),
                                icon = MiuixIcons.Glass.Delete,
                                contentColor = MiuixTheme.colorScheme.error,
                                onClick = {
                                    showMenu = false
                                    showDelete = true
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { paddingValues, scrollBehavior, sidePadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .horizontalCutoutPadding()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = sidePadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            if (noticeText != null) {
                PresetNoticeLine(text = noticeText)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (editor == null) {
                    if (!state.isLoadingDetail) {
                        item(key = "preset_editor_empty") {
                            PresetCard {
                                BasicComponent(title = stringResource(R.string.preset_editor_missing))
                            }
                        }
                    }
                } else {
                    when (tabIndex) {
                        0 -> presetContentTab(
                            editor = editor,
                            onNameChange = onNameChange,
                            onMainChange = onMainChange,
                            onBoostChange = onBoostChange,
                        )

                        1 -> presetMechanismTab(
                            editor = editor,
                            onArmChange = onArmChange,
                            onResetArms = onResetArms,
                            onFrameChange = onFrameChange,
                            onResetFrame = onResetFrame,
                            onPolicyChange = onPolicyChange,
                        )

                        else -> item(key = "preset_editor_diagnostics") {
                            PresetDiagnosticsTab(
                                editor = editor,
                                probe = probe,
                                verdict = verdict,
                                onProbeChange = {
                                    probe = it
                                    verdict = ""
                                },
                                onLoadSample = {
                                    probe = PRESET_JUDGE_SAMPLE
                                    verdict = ""
                                },
                                onCheck = { verdict = judgeVerdictText(probe, hitLabel, missLabel) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
