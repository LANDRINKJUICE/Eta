package io.github.mangi.eta.ui.screens.symbiote

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.agent.symbiote.RepoPlugin
import io.github.mangi.eta.agent.symbiote.SymbioteMeta
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.state.SymbiotesUiState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

@Composable
internal fun SymbiotesScreen(
    state: SymbiotesUiState,
    onBack: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImport: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRepoUrlChange: (String) -> Unit,
    onRepoTokenChange: (String) -> Unit,
    onRefreshRepo: () -> Unit,
    onInstallRepo: (RepoPlugin) -> Unit,
    onOpenDetail: (String) -> Unit,
    onRefreshLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onImport(it.toString()) }
    }

    ScaffoldPage(
        title = "Symbiote",
        onBack = onBack,
        modifier = modifier,
        actions = {
            TextButton(text = "本地导入", onClick = {
                zipPicker.launch(
                    arrayOf(
                        "application/zip",
                        "application/x-zip-compressed",
                        "application/octet-stream",
                    ),
                )
            })
        },
    ) {
        item { SmallTitle("运行状态") }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                insideMargin = PaddingValues(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusRow(
                        "LSPosed 模块",
                        if (EtaApp.serviceInstance != null) "已连接" else "未连接",
                    )
                    StatusRow(
                        "已启用目标",
                        "${state.enabledIds.size} 个应用",
                    )
                    StatusRow(
                        "Bridge 在线",
                        "${state.bridgeStatus.count { it.value }}/${state.bridgeStatus.size}",
                    )
                }
            }
        }

        item { SmallTitle("插件仓库") }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                insideMargin = PaddingValues(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsTextField(
                        label = "GitHub 仓库地址",
                        value = state.repoUrl,
                        onChange = onRepoUrlChange,
                    )
                    SettingsTextField(
                        label = "Token（可选，私有仓库或限速时用）",
                        value = state.repoToken,
                        secret = true,
                        onChange = onRepoTokenChange,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            text = if (state.repoLoading) "刷新中…" else "刷新仓库",
                            onClick = onRefreshRepo,
                            enabled = !state.repoLoading,
                        )
                        state.repoError?.let { error ->
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = error,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (state.repoLoading) {
                        InfiniteProgressIndicator()
                    }
                    state.repoPlugins.forEach { plugin ->
                        RepoPluginRow(plugin = plugin, onInstall = { onInstallRepo(plugin) })
                    }
                }
            }
        }

        if (state.loading) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    InfiniteProgressIndicator()
                }
            }
        } else if (state.symbiotes.isEmpty()) {
            item {
                ListEmptyState(
                    title = "还没有 Symbiote",
                    summary = "通用操作能力不需要插件：在 LSPosed 里勾选目标应用，重启应用即可用 app_operate 直控。插件只做额外 hook，可从仓库安装或本地导入。",
                )
            }
        } else {
            item { SmallTitle("已安装") }
            items(state.symbiotes, key = { it.id }) { meta ->
                SymbioteCard(
                    meta = meta,
                    enabled = meta.id in state.enabledIds,
                    bridgeOnline = meta.target.any { state.bridgeStatus[it] == true },
                    onToggle = { onToggle(meta.id, it) },
                    onClick = { onOpenDetail(meta.id) },
                )
            }
        }

        if (state.logs.isNotEmpty()) {
            item { SmallTitle("最近操作") }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.logs.takeLast(8).forEach { line ->
                            Text(
                                text = line,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(text = "刷新日志", onClick = onRefreshLogs)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MiuixTheme.textStyles.body2)
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun RepoPluginRow(plugin: RepoPlugin, onInstall: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "${plugin.name}  v${plugin.version}",
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${plugin.engine} · ${plugin.target.size} 个应用" +
                    plugin.description.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(text = "安装", onClick = onInstall)
    }
}

@Composable
private fun SymbioteCard(
    meta: SymbioteMeta,
    enabled: Boolean,
    bridgeOnline: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        insideMargin = PaddingValues(16.dp),
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = true,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SymbioteIcon(meta)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = meta.name,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "v${meta.version} · ${meta.engine} · ${meta.target.size} 个应用",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (bridgeOnline) "Bridge 在线" else "Bridge 离线",
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (bridgeOnline) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun SymbioteIcon(meta: SymbioteMeta) {
    val shape = RoundedCornerShape(14.dp)
    val bitmap = meta.iconPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = meta.name,
            modifier = Modifier.size(48.dp).clip(shape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(shape)
                .background(MiuixTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = meta.name.take(1),
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
