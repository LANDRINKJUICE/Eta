package io.github.mangi.eta.ui.screens.presets

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetFrame
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaContentScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.model.PresetUiState
import kotlinx.coroutines.delay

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

    // 文案与动作绑在同一条 Pair 上：索引来自 EtaActionMenu，拆成两个列表容易错位误删。
    val moreMenu = buildList<Pair<EtaActionMenuItem, () -> Unit>> {
        add(EtaActionMenuItem(text = stringResource(R.string.preset_history_open)) to { onOpenHistory() })
        add(EtaActionMenuItem(text = stringResource(R.string.preset_duplicate)) to { onDuplicate() })
        add(EtaActionMenuItem(text = stringResource(R.string.preset_export)) to {
            exporter.launch("preset-${editor?.id}.json")
        })
        if (editor?.hasUnsavedChanges == true) {
            add(EtaActionMenuItem(text = stringResource(R.string.preset_discard_confirm)) to {
                discardThenLeave = false
                showDiscard = true
            })
        }
        if (editor?.builtin == true) {
            add(EtaActionMenuItem(text = stringResource(R.string.preset_restore)) to { showRestore = true })
        } else {
            add(EtaActionMenuItem(text = stringResource(R.string.preset_delete), destructive = true) to {
                showDelete = true
            })
        }
    }

    EtaContentScaffoldPage(
        title = pageTitle,
        onBack = requestBack,
        actions = {
            // 顶栏的保存是这一页的主操作：用容器按钮 + loading，而不是裸文字。
            EtaButton(
                text = stringResource(R.string.preset_save),
                onClick = onSave,
                enabled = editor?.canSave == true && !state.isSaving,
                loading = state.isSaving,
                variant = EtaButtonVariant.Primary,
            )
            EtaIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.action_more),
                onClick = { showMenu = true },
                enabled = editor != null,
            )
        },
        overlay = {
            EtaNoticeDialog(
                show = showStatus && statusText != null,
                title = stringResource(R.string.preset_status_title),
                description = statusText,
                confirmText = stringResource(R.string.action_close),
                onConfirm = { showStatus = false },
                onDismiss = { showStatus = false },
            )
            EtaConfirmDialog(
                show = showDelete,
                title = stringResource(R.string.preset_delete),
                description = stringResource(R.string.preset_delete_confirm),
                confirmText = stringResource(R.string.preset_delete),
                destructive = true,
                onConfirm = {
                    showDelete = false
                    onDelete()
                },
                onDismiss = { showDelete = false },
            )
            EtaConfirmDialog(
                show = showRestore,
                title = stringResource(R.string.preset_restore),
                description = stringResource(R.string.preset_restore_confirm),
                confirmText = stringResource(R.string.preset_restore),
                destructive = true,
                onConfirm = {
                    showRestore = false
                    onRestore()
                },
                onDismiss = { showRestore = false },
            )
            EtaConfirmDialog(
                show = showDiscard,
                title = stringResource(
                    if (discardThenLeave) R.string.preset_discard_title else R.string.preset_discard_revert_title,
                ),
                description = stringResource(
                    if (discardThenLeave) R.string.preset_discard_message else R.string.preset_discard_revert_message,
                ),
                confirmText = stringResource(R.string.preset_discard_confirm),
                cancelText = stringResource(R.string.preset_discard_cancel),
                destructive = true,
                onConfirm = {
                    showDiscard = false
                    if (discardThenLeave) onBack() else onDiscardChanges()
                },
                onDismiss = { showDiscard = false },
            )
            EtaActionMenu(
                show = showMenu && editor != null,
                title = null,
                items = moreMenu.map { it.first },
                onSelect = { index ->
                    showMenu = false
                    moreMenu.getOrNull(index)?.second?.invoke()
                },
                onDismiss = { showMenu = false },
            )
        },
    ) {
        if (noticeText != null) {
            PresetNoticeLine(text = noticeText)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Tab 条与下方卡片同一条 16dp 页网格：之前贴满屏幕，看起来和卡片不是一套。
                .padding(horizontal = EtaDimens.pageHorizontalPadding)
                .padding(vertical = EtaSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                EtaTabs(
                    tabs = tabLabels,
                    modifier = Modifier.fillMaxWidth(),
                    selectedIndex = tabIndex,
                    onSelect = { tabIndex = it },
                )
            }
            // 状态点只在有状态时占位：之前常驻 48dp 槽位把 Tab 条右端挤短 48dp，和下方卡片对不齐。
            val status = statusText
            if (status != null) {
                val statusInteraction = remember { MutableInteractionSource() }
                val statusPressed by statusInteraction.collectIsPressedAsState()
                val statusScale = rememberEtaPressScale(statusPressed)
                val statusBackground = rememberEtaPressedColor(
                    pressed = statusPressed,
                    resting = Color.Transparent,
                    pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
                )
                Box(
                    modifier = Modifier.size(EtaDimens.touchTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(EtaDimens.touchTarget)
                            .clickable(
                                interactionSource = statusInteraction,
                                indication = null,
                                role = Role.Button,
                            ) { showStatus = true }
                            .background(statusBackground)
                            .semantics { contentDescription = status },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(EtaSpacing.sm)
                                .graphicsLayer { scaleX = statusScale; scaleY = statusScale }
                                .background(
                                    if (statusIsError) Eta.colors.destructive else Eta.colors.brandCompound,
                                    EtaShapes.full,
                                ),
                        )
                    }
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            // 与其它二级页同一套底部留白：滚动到底时最后一项不贴边。
            contentPadding = PaddingValues(bottom = EtaSpacing.s),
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
                            EtaInfoItem(title = stringResource(R.string.preset_editor_missing))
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
            item(key = "preset_editor_bottom_spacer") {
                Spacer(modifier = Modifier.height(EtaSpacing.s))
            }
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
