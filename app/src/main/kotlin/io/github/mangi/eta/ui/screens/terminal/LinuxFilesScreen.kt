package io.github.mangi.eta.ui.screens.terminal

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.LinuxFileExplorer
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
internal fun LinuxFilesScreen(
    context: Context,
    distribution: String,
    onBack: () -> Unit,
) {
    val appContext = context.applicationContext
    val linuxDistribution = remember(distribution) {
        LinuxDistribution.entries.firstOrNull { it.wireName == distribution }
    }
    val rootfsDir = remember(linuxDistribution) {
        linuxDistribution?.let { LinuxEnvironmentPaths.rootfsDir(appContext, it) }
    }
    val installed = rootfsDir != null && LinuxEnvironmentPaths.rootfsReady(rootfsDir.absolutePath)

    val shellSupervisor = remember { ShellProcessSupervisor() }
    DisposableEffect(Unit) {
        onDispose { shellSupervisor.beginClosing() }
    }

    var currentPath by remember { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<LinuxFileExplorer.Entry>?>(null) }
    var listError by remember { mutableStateOf<Int?>(null) }
    var openFilePath by remember { mutableStateOf<String?>(null) }
    var fileResult by remember { mutableStateOf<LinuxFileExplorer.ReadResult?>(null) }

    LaunchedEffect(currentPath, linuxDistribution) {
        val dir = rootfsDir ?: return@LaunchedEffect
        if (!installed) return@LaunchedEffect
        entries = null
        listError = null
        val result = withContext(Dispatchers.IO) {
            LinuxFileExplorer.list(shellSupervisor, dir, currentPath)
        }
        when (result) {
            is LinuxFileExplorer.ListResult.Success -> entries = result.entries
            LinuxFileExplorer.ListResult.NotDirectory ->
                listError = R.string.linux_files_error_not_directory
            LinuxFileExplorer.ListResult.Unreadable,
            LinuxFileExplorer.ListResult.CommandFailed,
            LinuxFileExplorer.ListResult.NotInstalled ->
                listError = R.string.linux_files_error_unreadable
        }
    }

    LaunchedEffect(openFilePath) {
        val path = openFilePath ?: return@LaunchedEffect
        val dir = rootfsDir ?: return@LaunchedEffect
        fileResult = null
        fileResult = withContext(Dispatchers.IO) {
            LinuxFileExplorer.readText(shellSupervisor, dir, path)
        }
    }

    fun closeFile() {
        openFilePath = null
        fileResult = null
    }

    val viewerBackState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = viewerBackState,
        isBackEnabled = openFilePath != null,
        onBackCompleted = { closeFile() },
    )

    EtaScaffoldPage(
        title = stringResource(R.string.linux_files_title),
        onBack = { if (openFilePath != null) closeFile() else onBack() },
    ) {
        when {
            linuxDistribution == null -> {
                item(key = "invalid-distribution") {
                    StateMessage(stringResource(R.string.linux_files_invalid_distribution), Icons.Rounded.ErrorOutline)
                }
            }
            !installed -> {
                item(key = "not-installed") {
                    StateMessage(stringResource(R.string.linux_files_not_installed), Icons.Rounded.Terminal)
                }
            }
            openFilePath != null -> {
                item(key = "viewer-path") {
                    PathBar(openFilePath.orEmpty())
                }
                when (val result = fileResult) {
                    is LinuxFileExplorer.ReadResult.Text -> {
                        if (result.truncated) {
                            item(key = "viewer-truncated") {
                                HintText(stringResource(R.string.linux_files_truncated_hint))
                            }
                        }
                        item(key = "viewer-content") {
                            EtaCard(
                                modifier = Modifier
                                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                                    .padding(bottom = EtaSpacing.m),
                            ) {
                                Column(modifier = Modifier.padding(EtaSpacing.l)) {
                                    SelectionContainer {
                                        EtaText(
                                            text = result.content,
                                            style = Eta.typography.body1.copy(fontFamily = EtaMonospace),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    LinuxFileExplorer.ReadResult.Binary -> {
                        item(key = "viewer-binary") {
                            StateMessage(stringResource(R.string.linux_files_binary_hint), Icons.AutoMirrored.Rounded.InsertDriveFile)
                        }
                    }
                    LinuxFileExplorer.ReadResult.NotFile -> {
                        item(key = "viewer-not-file") {
                            StateMessage(stringResource(R.string.linux_files_error_not_file), Icons.Rounded.ErrorOutline)
                        }
                    }
                    LinuxFileExplorer.ReadResult.Unreadable,
                    LinuxFileExplorer.ReadResult.CommandFailed,
                    LinuxFileExplorer.ReadResult.NotInstalled -> {
                        item(key = "viewer-error") {
                            StateMessage(stringResource(R.string.linux_files_error_unreadable), Icons.Rounded.ErrorOutline)
                        }
                    }
                    null -> item(key = "viewer-loading") { LoadingRow() }
                }
            }
            else -> {
                item(key = "path-bar") {
                    PathBar(currentPath)
                }
                val currentEntries = entries
                val hasParent = currentPath != "/"
                if (hasParent) {
                    item(key = "..") {
                        FileRow(
                            name = "../",
                            isDir = true,
                            summary = null,
                            onClick = {
                                currentPath = currentPath.trimEnd('/')
                                    .substringBeforeLast('/')
                                    .ifBlank { "/" }
                            },
                        )
                    }
                }
                when {
                    listError != null -> {
                        item(key = "list-error") {
                            StateMessage(stringResource(listError ?: R.string.linux_files_error_unreadable), Icons.Rounded.ErrorOutline)
                        }
                    }
                    currentEntries == null -> {
                        item(key = "list-loading") { LoadingRow() }
                    }
                    currentEntries.isEmpty() -> {
                        item(key = "list-empty") {
                            StateMessage(stringResource(R.string.linux_files_empty), Icons.Rounded.FolderOpen)
                        }
                    }
                    else -> {
                        itemsIndexed(currentEntries, key = { _, entry -> entry.name }) { _, entry ->
                            FileRow(
                                name = entry.name,
                                isDir = entry.isDir,
                                summary = if (entry.isDir) {
                                    null
                                } else {
                                    Formatter.formatShortFileSize(appContext, entry.sizeBytes)
                                },
                                onClick = {
                                    val target = currentPath.trimEnd('/') + "/" + entry.name
                                    if (entry.isDir) {
                                        currentPath = target
                                    } else {
                                        openFilePath = target
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PathBar(path: String) {
    EtaText(
        text = path,
        style = Eta.typography.caption1.copy(fontFamily = EtaMonospace),
        color = Eta.colors.mutedForeground,
        modifier = Modifier
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.xs, bottom = EtaSpacing.s),
    )
}

@Composable
private fun StateMessage(message: String, icon: ImageVector) {
    EtaEmptyState(title = message, icon = icon)
}

@Composable
private fun LoadingRow() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = EtaSpacing.xxxl),
        contentAlignment = Alignment.Center,
    ) {
        EtaProgressIndicator(size = EtaSpacing.xxl)
    }
}

@Composable
private fun HintText(message: String) {
    EtaText(
        text = message,
        style = Eta.typography.caption1,
        color = Eta.colors.mutedForeground,
        modifier = Modifier
            .padding(horizontal = EtaSpacing.l)
            .padding(bottom = EtaSpacing.s),
    )
}

@Composable
private fun FileRow(
    name: String,
    isDir: Boolean,
    summary: String?,
    onClick: () -> Unit,
) {
    val icon = if (isDir) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
    ) {
        EtaNavItem(
            title = name,
            summary = summary,
            startAction = {
                EtaIcon(
                    icon = icon,
                    contentDescription = null,
                    modifier = Modifier.padding(end = EtaSpacing.m),
                    tint = if (isDir) Eta.colors.brandForeground else Eta.colors.mutedForeground,
                    size = EtaSpacing.xxl,
                )
            },
            onClick = onClick,
        )
    }
}
