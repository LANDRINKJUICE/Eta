package io.github.mangi.eta.ui.screens.symbiote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.symbiote.SymbioteMeta
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SymbioteDetailScreen(
    meta: SymbioteMeta?,
    enabled: Boolean,
    bridgeStatus: Map<String, Boolean>,
    logs: List<String>,
    onBack: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onRestart: (String) -> Unit,
    onRefreshLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ScaffoldPage(title = meta?.name ?: "Symbiote", onBack = onBack, modifier = modifier) {
        if (meta == null) {
            item {
                ListEmptyState(
                    title = "插件不存在",
                    summary = "它可能已经被卸载，返回列表刷新。",
                )
            }
        } else {
            item { SmallTitle("基本信息") }
            item {
                DetailCard {
                    InfoRow("ID", meta.id)
                    InfoRow("版本", meta.version)
                    InfoRow("引擎", meta.engine)
                    if (meta.author.isNotBlank()) InfoRow("作者", meta.author)
                    if (meta.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = meta.description,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            item { SmallTitle("目标应用") }
            if (meta.target.isEmpty()) {
                item {
                    DetailCard {
                        Text(
                            text = "没有声明目标应用",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                meta.target.forEach { packageName ->
                    item(key = "target-$packageName") {
                        DetailCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = packageName,
                                        style = MiuixTheme.textStyles.body2,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (bridgeStatus[packageName] == true) {
                                            "Bridge 在线"
                                        } else {
                                            "Bridge 离线"
                                        },
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                TextButton(
                                    text = "重启",
                                    onClick = { onRestart(packageName) },
                                )
                            }
                        }
                    }
                }
            }

            if (meta.engine == SymbioteMeta.ENGINE_RULES) {
                item { SmallTitle("规则") }
                if (meta.rules.isEmpty()) {
                    item {
                        DetailCard {
                            Text(
                                text = "没有规则",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else {
                    items(meta.rules) { rule ->
                        DetailCard {
                            Text(
                                text = "${rule.className}.${rule.methodName}",
                                style = MiuixTheme.textStyles.body2,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "paramCount=${rule.paramCount} · ${rule.action}" +
                                    rule.value?.let { " · $it" }.orEmpty(),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            } else {
                item { SmallTitle("脚本") }
                item {
                    DetailCard {
                        Text(
                            text = meta.script?.takeIf { it.isNotBlank() } ?: "没有脚本内容",
                            style = MiuixTheme.textStyles.footnote1,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            item { SmallTitle("操作") }
            item {
                DetailCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "启用",
                            style = MiuixTheme.textStyles.body2,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = enabled, onCheckedChange = onToggle)
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        text = "卸载插件",
                        onClick = onRemove,
                    )
                }
            }

            item { SmallTitle("日志") }
            item {
                DetailCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "最近操作",
                            style = MiuixTheme.textStyles.body2,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(text = "刷新", onClick = onRefreshLogs)
                    }
                    if (logs.isEmpty()) {
                        Text(
                            text = "暂无日志",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    } else {
                        logs.takeLast(30).forEach { line ->
                            Text(
                                text = line,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
