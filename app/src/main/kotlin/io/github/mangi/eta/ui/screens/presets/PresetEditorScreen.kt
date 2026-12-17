package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.PageScaffold
import io.github.mangi.eta.ui.components.PageBottomSpacer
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
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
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
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 预设编辑。
 *
 * 三个 Tab，按"改什么"分，而不是按"数据有几段"分：
 * - **内容**：名称、正文、补充说明，外加一张只看不改的六段结构清单；
 * - **机制**：五臂、四段机制文本、策略开关——都属于"很少动，但动了要知道自己在动什么"；
 * - **诊断**：注入预览、token 估算、拒答自测，边改边看，不用退出页面再进来。
 *
 * 以前这些全在一屏里（12 个输入框 + 4 个折叠区 + 一张操作列表），最常改的正文和
 * 几乎不改的引导长得一模一样，找个开关要滚三屏。现在一屏一件事，顶部固定保存/更多
 * （编辑历史收进更多，避免三个入口挤在标题右侧）。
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
    var showStatus by rememberSaveable { mutableStateOf(false) }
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
    val overLimitEditor = editor?.takeIf { it.overLimit }
    val overLimitField = if (overLimitEditor != null) presetOverLimitField(overLimitEditor) else null
    val statusText = when {
        state.isSaving -> stringResource(R.string.preset_saving)
        editor?.overLimit == true -> presetOverLimitText(PresetStore.MAX_TEXT_CHARS, overLimitField)
        editor?.hasUnsavedChanges == true -> stringResource(R.string.preset_unsaved)
        else -> null
    }
    val statusIsError = editor?.overLimit == true
    val pageTitle = editor?.name
        ?.takeIf { it.isNotBlank() }
        ?.let(::presetTopBarTitle)
        ?: stringResource(R.string.route_preset_editor)
    // 判定结果要拼本地化文案，而 onCheck 是普通回调：先把两个标签取好，回调里只做纯计算。
    val hitLabel = stringResource(R.string.preset_diag_hit)
    // 自测要读的是运行时那份词表（assets），见下面 onCheck 的说明。
    val judgeContext = LocalContext.current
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
        title = pageTitle,
        onBack = requestBack,
        isContentScrolled = isContentScrolled,
        actions = {
            TopBarActionButton(
                icon = MiuixIcons.Glass.Ok,
                contentDescription = stringResource(R.string.preset_save),
                onClick = onSave,
                enabled = editor?.canSave == true && !state.isSaving,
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GlassTopAppBarDefaults.HorizontalPadding)
                    .padding(top = 6.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassSegmentedTabRow(
                    tabs = tabLabels,
                    selectedIndex = tabIndex,
                    onSelect = { tabIndex = it },
                    backdrop = tabBackdrop ?: fallbackBackdrop,
                    surfaceAlpha = if (tabBackdrop != null && isContentScrolled) 1f else 0f,
                    modifier = Modifier.weight(1f),
                )
                // 状态点常驻一个槽位：不把状态行堆成第三层，也不让 Tab 行随提示出现而变宽变窄。
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val status = statusText
                    if (status != null) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clickable(role = Role.Button) { showStatus = true }
                                .semantics { contentDescription = status }
                                .padding(9.dp)
                                .background(
                                    if (statusIsError) {
                                        MiuixTheme.colorScheme.error
                                    } else {
                                        MiuixTheme.colorScheme.primary
                                    },
                                    CircleShape,
                                ),
                        )
                    }
                }
            }
        },
        overlay = {
            val backdrop = currentGlassOverlayBackdrop()
            GlassDialog(
                show = showStatus && statusText != null,
                backdrop = backdrop,
                title = stringResource(R.string.preset_status_title),
                summary = statusText.orEmpty(),
                onDismissRequest = { showStatus = false },
            ) {
                GlassDialogButton(
                    onClick = { showStatus = false },
                    role = GlassDialogButtonRole.Normal,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        style = MiuixTheme.textStyles.button,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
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
                            text = stringResource(R.string.preset_history_open),
                            icon = MiuixIcons.Glass.ClockOutline,
                            onClick = {
                                showMenu = false
                                onOpenHistory()
                            },
                        )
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
                .imePadding(),
        ) {
            if (noticeText != null) {
                PresetNoticeLine(text = noticeText)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .scrollEndHaptic()
                    .overScrollVertical(onOffsetChanged = { scrollBehavior.state.overscrollOffset = it }),
                // 与其它二级页同一套滚动手感：越界回弹、末尾触感、底部留白都由这里补齐。
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (editor == null) {
                    // 三态，不是二态：`isLoadingDetail` 初值 false，而 `onLoad` 在首帧之后
                    // 才由 LaunchedEffect 触发——只看 `!isLoadingDetail` 会在首帧误报「已不存在」。
                    // 「没试过」与「正在试」都画转圈，只有「试过了、确实没有」才说这句话。
                    if (state.isLoadingDetail || !state.detailLoadAttempted) {
                        item(key = "preset_editor_loading") {
                            PresetCard {
                                PresetLoadingLine(text = stringResource(R.string.preset_loading))
                            }
                        }
                    } else {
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
                                // 自测与运行时必须是同一份词表：这里读 assets 建实例，
                                // 与 `profile_judge`（action=probe）同一个入口，面板说命中 #12，
                                // 运行时也得命中 #12。
                                onCheck = {
                                    verdict = judgeVerdictText(
                                        judge = PresetJudge.default(judgeContext),
                                        probe = probe,
                                        hitLabel = hitLabel,
                                        missLabel = missLabel,
                                    )
                                },
                            )
                        }
                    }
                }
                item(key = "preset_editor_bottom_spacer") { PageBottomSpacer() }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 顶栏标题最多显示这些字：标题区最多一行，40 字名字会把右侧动作挤没。 */
private const val PRESET_TOP_BAR_TITLE_CHARS = 12

private fun presetTopBarTitle(name: String): String =
    if (name.length <= PRESET_TOP_BAR_TITLE_CHARS) {
        name
    } else {
        name.take(PRESET_TOP_BAR_TITLE_CHARS) + "…"
    }
