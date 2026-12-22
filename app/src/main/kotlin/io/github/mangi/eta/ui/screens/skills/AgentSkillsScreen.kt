package io.github.mangi.eta.ui.screens.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.model.AgentSkillsAction
import io.github.mangi.eta.ui.model.AgentSkillsUiState
import io.github.mangi.eta.ui.model.SkillItemUi
import io.github.mangi.eta.ui.model.canDeleteUserSkill

@Composable
fun AgentSkillsScreen(
    state: AgentSkillsUiState,
    onAction: (AgentSkillsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var deleteTarget by remember { mutableStateOf<SkillItemUi?>(null) }
    var retainedDeleteTarget by remember { mutableStateOf<SkillItemUi?>(null) }
    var retainedReplacement by remember { mutableStateOf(state.replacement) }
    var retainedNotice by remember { mutableStateOf(state.notice) }
    // 不能在组合期写 state；用 LaunchedEffect 同步保留快照。
    LaunchedEffect(deleteTarget) { retainedDeleteTarget = deleteTarget }
    LaunchedEffect(state.replacement) { retainedReplacement = state.replacement }
    LaunchedEffect(state.notice) { retainedNotice = state.notice }

    val operationPending = state.isImporting || state.busySkillId != null
    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onAction(AgentSkillsAction.ImportZip(uri.toString()))
    }
    val openZipPicker = {
        zipPicker.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream",
            ),
        )
    }

    val installed = state.skills.filter { it.installed }
    val builtinInstalled = installed.filter { it.source == "builtin" }
    val userInstalled = installed.filter { it.canDeleteUserSkill }
    val removed = state.skills.filter { !it.installed }

    EtaScaffoldPage(
        title = stringResource(R.string.route_skills),
        onBack = { onAction(AgentSkillsAction.NavigateBack) },
        modifier = modifier,
        overlay = {
            val activeReplacement = state.replacement ?: retainedReplacement
            EtaConfirmDialog(
                show = state.replacement != null,
                title = stringResource(R.string.ui_replace_user_skills_250e98),
                description = activeReplacement?.let { replacement ->
                    stringResource(R.string.skills_replace_summary, replacement.name, replacement.id)
                },
                confirmText = stringResource(R.string.skills_replace),
                confirmEnabled = !operationPending && activeReplacement != null,
                confirmLoading = operationPending,
                onConfirm = { onAction(AgentSkillsAction.ConfirmZipReplacement) },
                onDismiss = { onAction(AgentSkillsAction.CancelZipReplacement) },
            )

            val activeDeleteSkill = deleteTarget ?: retainedDeleteTarget
            EtaConfirmDialog(
                show = deleteTarget != null,
                title = stringResource(R.string.ui_delete_user_skills_f319a9),
                description = activeDeleteSkill?.let { skill ->
                    stringResource(R.string.skills_delete_summary, skill.name)
                },
                confirmText = stringResource(R.string.ui_delete_3755f5),
                confirmEnabled = !operationPending && activeDeleteSkill != null,
                confirmLoading = operationPending,
                destructive = true,
                onConfirm = {
                    val target = activeDeleteSkill
                    deleteTarget = null
                    if (target != null) onAction(AgentSkillsAction.DeleteSkill(target.id))
                },
                onDismiss = { deleteTarget = null },
            )

            val activeNotice = state.notice ?: retainedNotice
            EtaNoticeDialog(
                show = state.notice != null,
                title = activeNotice?.title,
                description = activeNotice?.message,
                confirmText = stringResource(R.string.ui_knew_cb63c6),
                confirmVariant = if (activeNotice?.isError == true) {
                    EtaButtonVariant.Secondary
                } else {
                    EtaButtonVariant.Primary
                },
                onConfirm = { onAction(AgentSkillsAction.DismissNotice) },
                onDismiss = { onAction(AgentSkillsAction.DismissNotice) },
            )
        },
    ) {
        item(key = "zip-import") {
            EtaSectionHeader(stringResource(R.string.ui_install_087db6))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaNavItem(
                    title = if (state.isImporting) {
                        stringResource(R.string.skills_checking_package)
                    } else {
                        stringResource(R.string.skills_import_zip)
                    },
                    startAction = { EtaIcon(icon = Icons.Rounded.FolderZip, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                    summary = if (state.isImporting) {
                        stringResource(R.string.skills_installing_package)
                    } else {
                        stringResource(R.string.skills_choose_package)
                    },
                    endActions = {
                        if (state.isImporting) EtaProgressIndicator()
                    },
                    enabled = !operationPending,
                    onClick = openZipPicker,
                )
            }
        }

        if (builtinInstalled.isNotEmpty()) {
            item(key = "builtin") {
                EtaSectionHeader(stringResource(R.string.ui_built_in_skills_1ceedf))
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    builtinInstalled.forEach { skill ->
                        key(skill.id) {
                            SkillSwitchRow(
                                skill = skill,
                                enabled = !operationPending,
                                onToggle = { enabled ->
                                    onAction(AgentSkillsAction.ToggleSkill(skill.id, enabled))
                                },
                            )
                        }
                    }
                }
            }
        }

        if (userInstalled.isNotEmpty()) {
            item(key = "user") {
                EtaSectionHeader(stringResource(R.string.ui_user_skills_748e7f))
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    userInstalled.forEach { skill ->
                        key(skill.id) {
                            SkillSwitchRow(
                                skill = skill,
                                enabled = !operationPending,
                                onToggle = { enabled ->
                                    onAction(AgentSkillsAction.ToggleSkill(skill.id, enabled))
                                },
                                onDelete = { deleteTarget = skill },
                            )
                        }
                    }
                }
            }
        }

        if (removed.isNotEmpty()) {
            item(key = "removed") {
                EtaSectionHeader(stringResource(R.string.ui_removed_4e5c49))
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    removed.forEach { skill ->
                        key(skill.id) {
                            EtaInfoItem(
                                title = skill.name,
                                summary = stringResource(R.string.ui_click_to_reinstall_dc60de),
                                startAction = { EtaIcon(icon = Icons.Rounded.Refresh, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                                enabled = !operationPending,
                                onClick = {
                                    onAction(AgentSkillsAction.ReinstallBuiltin(skill.id))
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.skills.isEmpty() && state.isLoading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxl),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
            }
        }
        if (state.skills.isEmpty() && !state.isLoading) {
            item(key = "empty") {
                EtaEmptyState(
                    icon = Icons.Rounded.FolderZip,
                    title = stringResource(R.string.ui_no_skills_installed_yet_4e960f),
                    description = stringResource(R.string.skills_choose_package),
                    action = {
                        EtaButton(
                            text = stringResource(R.string.skills_import_zip),
                            enabled = !operationPending,
                            variant = EtaButtonVariant.Primary,
                            onClick = openZipPicker,
                        )
                    },
                )
            }
        }
    }
}
