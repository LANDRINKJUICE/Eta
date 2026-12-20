package io.github.mangi.eta.ui.screens.terminal

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentPaths
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.SharedFolderMount
import io.github.mangi.eta.agent.terminal.linux.SharedFolderMounts
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.runOneShotShell
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaActionTextField
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaDialog
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PICKER_LIST_MAX_HEIGHT = EtaDimens.textAreaMaxHeight + EtaSpacing.xxxl + EtaSpacing.s

@Composable
internal fun SharedFoldersScreen(
    context: Context,
    onBack: () -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val shellSupervisor = remember { ShellProcessSupervisor() }
    DisposableEffect(Unit) {
        onDispose { shellSupervisor.beginClosing() }
    }
    val rootfsPaths = remember(context.applicationContext) {
        // 除了两个 rootfs，还要挡住工作区自身（及其父目录 files/）：共享源若是工作区的
        // 祖先/后代，bind 目标会落进源树里，形成递归挂载。
        listOf(
            AlpineEnvironmentPaths.rootfsDir(context.applicationContext).absolutePath,
            LinuxEnvironmentPaths.rootfsDir(
                context.applicationContext,
                LinuxDistribution.DEBIAN,
            ).absolutePath,
            context.applicationContext.filesDir.absolutePath,
            EtaLayout.workspaceHost(context.applicationContext.filesDir).absolutePath,
        )
    }

    var mounts by remember { mutableStateOf(SharedFolderMounts.current()) }
    var sourceExists by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var showPicker by remember { mutableStateOf(false) }
    var pickerSession by remember { mutableIntStateOf(0) }
    var removeTarget by remember { mutableStateOf<SharedFolderMount?>(null) }
    var retainedRemoveTarget by remember { mutableStateOf<SharedFolderMount?>(null) }
    if (removeTarget != null) retainedRemoveTarget = removeTarget
    var notice by remember { mutableStateOf<String?>(null) }
    val publicAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Environment.isExternalStorageManager()) {
            pickerSession += 1
            showPicker = true
        } else {
            notice = context.getString(R.string.capability_workspace_public_denied)
        }
    }

    fun refreshSources(list: List<SharedFolderMount>) {
        if (list.isEmpty()) {
            sourceExists = emptyMap()
            return
        }
        coroutineScope.launch {
            sourceExists = withContext(Dispatchers.IO) { probeSources(shellSupervisor, list) }
        }
    }

    LaunchedEffect(Unit) { refreshSources(mounts) }

    val onAddMountClick: () -> Unit = {
        if (TerminalRuntime.rootAvailable || Environment.isExternalStorageManager()) {
            pickerSession += 1
            showPicker = true
        } else {
            try {
                publicAccessLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            } catch (_: android.content.ActivityNotFoundException) {
                notice = context.getString(R.string.capability_workspace_public_denied)
            }
        }
    }
    val onConfirmPicker: (String, String) -> Unit = { source, name ->
        val updated = mounts + SharedFolderMount(name = name, sourcePath = source)
        if (SharedFolderMounts.save(updated)) {
            mounts = updated
            refreshSources(updated)
            showPicker = false
        } else {
            notice = context.getString(R.string.shared_folders_error_save)
        }
    }
    val activeRemoveTarget = removeTarget ?: retainedRemoveTarget
    val onConfirmRemove: (SharedFolderMount) -> Unit = { target ->
        val updated = mounts.filterNot { it.name == target.name }
        if (SharedFolderMounts.save(updated)) {
            mounts = updated
            removeTarget = null
            refreshSources(updated)
        } else {
            notice = context.getString(R.string.shared_folders_error_save)
            removeTarget = null
        }
    }

    EtaScaffoldPage(
        title = stringResource(R.string.shared_folders_title),
        onBack = onBack,
        overlay = {
            SharedFolderPickerDialog(
                show = showPicker,
                session = pickerSession,
                context = context,
                supervisor = shellSupervisor,
                existing = mounts,
                extraForbiddenRoots = rootfsPaths,
                onDismiss = { showPicker = false },
                onConfirm = onConfirmPicker,
            )
            EtaConfirmDialog(
                show = removeTarget != null,
                title = stringResource(R.string.shared_folders_remove_title),
                description = activeRemoveTarget?.let { target ->
                    stringResource(R.string.shared_folders_remove_message, target.name, target.sourcePath)
                },
                confirmText = stringResource(R.string.action_delete),
                destructive = true,
                confirmEnabled = activeRemoveTarget != null,
                onDismiss = {
                    removeTarget = null
                    retainedRemoveTarget = null
                },
                onConfirm = { activeRemoveTarget?.let(onConfirmRemove) },
            )
        },
    ) {
        item(key = "mounts-card") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaSpacing.m)
                    .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
            ) {
                if (mounts.isEmpty()) {
                    EtaInfoItem(
                        title = stringResource(R.string.shared_folders_empty),
                        summary = stringResource(R.string.shared_folders_entry_summary),
                    )
                }
                mounts.forEach { mount ->
                    val missing = sourceExists[mount.sourcePath] == false
                    EtaInfoItem(
                        title = mount.name,
                        summary = buildString {
                            append(mount.sourcePath)
                            append("\n")
                            append(
                                context.getString(
                                    R.string.shared_folders_mount_point,
                                    "${SharedFolderMounts.LINUX_MOUNTS_ROOT}/${mount.name}",
                                ),
                            )
                            if (missing) {
                                append(" · ")
                                append(context.getString(R.string.shared_folders_source_missing))
                            }
                        },
                        endActions = {
                            EtaIconButton(
                                icon = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.action_delete),
                                onClick = { removeTarget = mount },
                            )
                        },
                    )
                }
                EtaNavItem(
                    title = stringResource(R.string.shared_folders_add),
                    startAction = {
                        EtaIcon(
                            icon = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = Eta.colors.brandForeground,
                            size = EtaDimens.icon,
                        )
                    },
                    onClick = onAddMountClick,
                )
            }
        }
        notice?.let { message ->
            item(key = "notice-card") {
                EtaCard(
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = EtaSpacing.m)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    EtaInfoItem(
                        title = message,
                        endActions = {
                            EtaIconButton(
                                icon = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close),
                                onClick = { notice = null },
                            )
                        },
                    )
                }
            }
        }
        item(key = "footer-note") {
            EtaText(
                text = stringResource(R.string.shared_folders_footer),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.animateItem().padding(horizontal = EtaSpacing.xl + EtaSpacing.s),
            )
        }
    }
}

@Composable
private fun SharedFolderPickerDialog(
    show: Boolean,
    session: Int,
    context: Context,
    supervisor: ShellProcessSupervisor,
    existing: List<SharedFolderMount>,
    extraForbiddenRoots: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (sourcePath: String, name: String) -> Unit,
) {
    if (!show) return
    EtaDialog(onDismissRequest = onDismiss) {
        EtaText(
            text = stringResource(R.string.shared_folders_picker_title),
            style = Eta.typography.subtitle2,
            modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
        )
        key(session) {
            SharedFolderPickerBody(
                show = show,
                context = context,
                supervisor = supervisor,
                existing = existing,
                extraForbiddenRoots = extraForbiddenRoots,
                onDismiss = onDismiss,
                onConfirm = onConfirm,
            )
        }
    }
}

@Composable
private fun SharedFolderPickerBody(
    show: Boolean,
    context: Context,
    supervisor: ShellProcessSupervisor,
    existing: List<SharedFolderMount>,
    extraForbiddenRoots: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (sourcePath: String, name: String) -> Unit,
) {
    var path by remember { mutableStateOf("/sdcard") }
    val pathInputState = remember { TextFieldState("/sdcard") }
    var entries by remember { mutableStateOf<List<String>?>(null) }
    var browseError by remember { mutableStateOf<String?>(null) }
    var nameInput by remember { mutableStateOf("sdcard") }
    var nameTouched by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    val nameState = rememberDraftTextFieldState(nameInput) {
        nameInput = it
        nameTouched = true
        formError = null
    }

    fun navigateTo(target: String) {
        val normalized = SharedFolderMounts.normalizeSourcePath(target) ?: "/"
        path = normalized
        pathInputState.setTextAndPlaceCursorAtEnd(normalized)
        browseError = null
        formError = null
        if (!nameTouched) nameInput = SharedFolderMounts.defaultName(normalized)
    }

    LaunchedEffect(show, path) {
        if (!show) return@LaunchedEffect
        entries = null
        val result = withContext(Dispatchers.IO) {
            runOneShotShell(
                processSupervisor = supervisor,
                identity = TerminalRuntime.defaultIdentity(TerminalEnvironment.ANDROID),
                command = "cd ${shellQuote(path)} && find . -mindepth 1 -maxdepth 1 -type d",
                timeoutSeconds = 15,
            )
        }
        if (result.exitCode != 0) {
            browseError = context.getString(R.string.shared_folders_browse_unavailable)
            entries = emptyList()
        } else {
            browseError = null
            entries = result.output.decodeToString().lineSequence()
                .map { it.removePrefix("./") }
                .filter { it.isNotBlank() && !it.startsWith(".") }
                .sorted()
                .toList()
        }
    }

    val onValidateAndConfirm: () -> Unit = {
        val sourceError = SharedFolderMounts.validateSource(path, existing, extraForbiddenRoots)
        val errorText = when (sourceError) {
            SharedFolderMounts.SourceError.INVALID_PATH ->
                context.getString(R.string.shared_folders_error_path_invalid)
            SharedFolderMounts.SourceError.FORBIDDEN_ROOT ->
                context.getString(R.string.shared_folders_error_path_forbidden)
            SharedFolderMounts.SourceError.DUPLICATE ->
                context.getString(R.string.shared_folders_error_path_duplicate)
            null -> when (SharedFolderMounts.validateName(nameInput, existing)) {
                SharedFolderMounts.NameError.INVALID ->
                    context.getString(R.string.shared_folders_error_name_invalid)
                SharedFolderMounts.NameError.DUPLICATE ->
                    context.getString(R.string.shared_folders_error_name_duplicate)
                null -> if (existing.size >= SharedFolderMounts.MAX_MOUNTS) {
                    context.getString(
                        R.string.shared_folders_error_limit,
                        SharedFolderMounts.MAX_MOUNTS,
                    )
                } else {
                    null
                }
            }
        }
        if (errorText != null) {
            formError = errorText
        } else {
            onConfirm(path, nameInput.trim())
        }
    }

    Column {
        val pathLabel = stringResource(R.string.shared_folders_path_label)
        EtaActionTextField(
            state = pathInputState,
            label = pathLabel,
            placeholder = pathLabel,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            onKeyboardAction = { navigateTo(pathInputState.text.toString()) },
        )
        if (browseError != null) {
            EtaText(
                text = browseError.orEmpty(),
                style = Eta.typography.caption1,
                color = Eta.colors.destructive,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = PICKER_LIST_MAX_HEIGHT)
                .padding(top = EtaSpacing.s),
        ) {
            if (path != "/") {
                item(key = "..") {
                    PickerRow(
                        label = "../",
                        onClick = {
                            navigateTo(path.trimEnd('/').substringBeforeLast('/').ifBlank { "/" })
                        },
                    )
                }
            }
            when {
                entries == null -> item(key = "loading") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = EtaSpacing.xxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaProgressIndicator(size = EtaDimens.icon)
                    }
                }
                entries.orEmpty().isEmpty() && browseError == null -> item(key = "empty") {
                    EtaText(
                        text = stringResource(R.string.shared_folders_picker_no_subfolders),
                        style = Eta.typography.caption1,
                        color = Eta.colors.mutedForeground,
                        modifier = Modifier.padding(horizontal = EtaSpacing.xs, vertical = EtaSpacing.m),
                    )
                }
                else -> items(entries.orEmpty(), key = { it }) { entry ->
                    PickerRow(
                        label = entry,
                        onClick = { navigateTo(path.trimEnd('/') + "/" + entry) },
                    )
                }
            }
        }
        EtaText(
            text = stringResource(R.string.shared_folders_selected_source, path),
            style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
            color = Eta.colors.mutedForeground,
            modifier = Modifier.padding(top = EtaSpacing.s),
        )
        val nameLabel = stringResource(R.string.shared_folders_name_label)
        EtaActionTextField(
            state = nameState,
            label = nameLabel,
            placeholder = nameLabel,
            modifier = Modifier.padding(top = EtaSpacing.s),
        )
        formError?.let { error ->
            EtaText(
                text = error,
                style = Eta.typography.caption1,
                color = Eta.colors.destructive,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = EtaSpacing.m),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        ) {
            EtaButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                variant = EtaButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
            EtaButton(
                text = stringResource(R.string.shared_folders_add),
                onClick = onValidateAndConfirm,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun probeSources(
    supervisor: ShellProcessSupervisor,
    mounts: List<SharedFolderMount>,
): Map<String, Boolean> {
    val script = mounts.joinToString("\n") { mount ->
        "if [ -d ${shellQuote(mount.sourcePath)} ]; then echo '${mount.name} 1'; else echo '${mount.name} 0'; fi"
    }
    val result = runOneShotShell(
        processSupervisor = supervisor,
        identity = TerminalRuntime.defaultIdentity(TerminalEnvironment.ANDROID),
        command = script,
        timeoutSeconds = 15,
    )
    if (result.exitCode != 0) return emptyMap()
    return result.output.decodeToString().lineSequence().mapNotNull { line ->
        val parts = line.trim().split(" ")
        if (parts.size == 2) parts[0] to (parts[1] == "1") else null
    }.toMap()
}

@Composable
private fun PickerRow(label: String, onClick: () -> Unit) {
    EtaNavItem(
        title = label,
        onClick = onClick,
        startAction = {
            EtaIcon(
                icon = Icons.Rounded.Folder,
                contentDescription = null,
                tint = Eta.colors.brandForeground,
                size = EtaDimens.iconSmallButton,
            )
        },
    )
}
