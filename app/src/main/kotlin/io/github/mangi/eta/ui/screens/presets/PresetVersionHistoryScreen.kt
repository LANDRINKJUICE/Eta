package io.github.mangi.eta.ui.screens.presets

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetVersion
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.PresetEditorUi
import io.github.mangi.eta.ui.model.PresetUiState
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassDialog

/**
 * 编辑历史：每次保存前的旧版本，最多 20 条。
 *
 * 回滚会把「当前版本」再记一条，所以误点回滚也能再退回来。
 */
@Composable
internal fun PresetVersionHistoryScreen(
    presetId: String,
    state: PresetUiState,
    onLoad: (String) -> Unit,
    onRestore: (PresetVersion) -> Unit,
    onBack: () -> Unit,
    onNoticeShown: () -> Unit,
) {
    LaunchedEffect(presetId) { onLoad(presetId) }

    val pageTitle = stringResource(R.string.route_preset_history)
    val sectionTitle = stringResource(R.string.preset_history_section)
    val emptyText = stringResource(R.string.preset_history_empty)
    val confirmTitle = stringResource(R.string.preset_history_restore)
    val confirmBody = stringResource(R.string.preset_history_restore_confirm)
    val versions = if (state.historyPresetId == presetId) state.history else emptyList()
    var pending by remember { mutableStateOf<PresetVersion?>(null) }
    val noticeText = state.notice?.let { presetNoticeRes(it) }?.let { stringResource(it) }
    val context = LocalContext.current
    // 最新那版历史要跟"当前正在编辑的那一版"比，才知道最后一改是什么。
    val currentVersion = remember(state.editor, presetId) {
        state.editor?.takeIf { it.id == presetId }?.let(::versionOf)
    }

    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(2_200L)
            onNoticeShown()
        }
    }

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            GlassDialog(
                show = pending != null,
                backdrop = currentGlassOverlayBackdrop(),
                title = confirmTitle,
                summary = confirmBody,
                onDismissRequest = { pending = null },
            ) {
                DialogActions(
                    confirmText = stringResource(R.string.preset_history_restore),
                    onCancel = { pending = null },
                    onConfirm = {
                        pending?.let(onRestore)
                        pending = null
                    },
                )
            }
        },
    ) {
        if (noticeText != null) {
            item(key = "preset_history_notice") {
                PresetNoticeLine(text = noticeText)
            }
        }
        item(key = "preset_history_title") { SmallTitle(sectionTitle) }
        if (versions.isEmpty()) {
            if (!state.isLoadingDetail) item(key = "preset_history_empty") {
                // 与列表页统一：空态是卡片里的一行说明，而不是另一套整块插画。
                PresetCard { BasicComponent(title = emptyText) }
            }
        } else {
            item(key = "preset_history_list") {
                PresetCard {
                    versions.forEachIndexed { index, version ->
                        val newer = if (index == 0) {
                            currentVersion
                        } else {
                            versions.getOrNull(index - 1)
                        }
                        BasicComponent(
                            title = relativeTime(version.ts),
                            summary = historySummary(context, version, newer),
                            endActions = {
                                TextButton(
                                    text = stringResource(R.string.preset_history_restore),
                                    minWidth = 0.dp,
                                    minHeight = 32.dp,
                                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    onClick = { pending = version },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 当前草稿对应的一版：只用来给最新那条历史做差异摘要。 */
private fun versionOf(editor: PresetEditorUi): PresetVersion = PresetVersion(
    ts = 0L,
    name = editor.savedName,
    main = editor.savedMain,
    boost = editor.savedBoost,
    policy = editor.savedPolicy,
    arms = editor.savedArms,
    frame = editor.savedFrame,
)

private fun relativeTime(ts: Long): String =
    if (ts <= 0L) {
        ""
    } else {
        DateUtils.getRelativeTimeSpanString(
            ts,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }

/**
 * 历史行的摘要说"这一版是什么、相对新一版改了什么"，而不是重复预设名。
 *
 * 每行都挂同一个名字，20 行看起来一模一样；差异项才是用户决定回滚到哪一版的信息。
 */
private fun historySummary(
    context: Context,
    version: PresetVersion,
    newer: PresetVersion?,
): String {
    val parts = mutableListOf(
        context.getString(R.string.preset_history_diff_body, version.main.length),
    )
    if (version.boost.isNotBlank()) {
        parts += context.getString(R.string.preset_history_diff_boost, version.boost.length)
    }
    if (newer != null) {
        if (version.name != newer.name) parts += context.getString(R.string.preset_history_diff_name)
        if (version.policy != newer.policy) parts += context.getString(R.string.preset_history_diff_policy)
        if (version.arms != newer.arms) parts += context.getString(R.string.preset_history_diff_arms)
        if (version.frame != newer.frame) parts += context.getString(R.string.preset_history_diff_frame)
    }
    return parts.joinToString(" · ")
}
