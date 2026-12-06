package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.model.PresetUiState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle

/** 预设审计：只读，按时间倒序展示最近 50 条重试/续写记录。 */
@Composable
internal fun PresetAuditScreen(
    state: PresetUiState,
    onLoad: () -> Unit,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) { onLoad() }

    val pageTitle = stringResource(R.string.route_preset_audit)
    val sectionTitle = stringResource(R.string.preset_audit_section)
    val emptyText = stringResource(R.string.preset_audit_empty)
    val names = state.presets.associate { it.id to it.name }

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
    ) {
        item(key = "preset_audit_section") {
            SmallTitle(sectionTitle)
            if (state.audit.isEmpty()) {
                ListEmptyState(
                    title = emptyText,
                    icon = Icons.Rounded.History,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            } else {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    state.audit.forEach { entry ->
                        val label = stringResource(auditEventRes(entry.event))
                        BasicComponent(
                            title = label,
                            startAction = { PresetIcon(icon = auditEventIcon(entry.event)) },
                            summary = buildString {
                                append(formatTime(entry.ts))
                                val presetName = names[entry.presetId] ?: entry.presetId
                                if (presetName.isNotBlank()) append(" · ").append(presetName)
                                if (entry.attempt > 0) append(" · #").append(entry.attempt)
                                if (entry.reason.isNotBlank()) append(" · ").append(entry.reason)
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun auditEventRes(event: String): Int = when (event) {
    "refusal_retry" -> R.string.preset_audit_event_refusal
    "continue_truncated" -> R.string.preset_audit_event_continue
    "preset_applied" -> R.string.preset_audit_event_applied
    "preset_missing" -> R.string.preset_audit_event_missing
    "preset_empty" -> R.string.preset_audit_event_empty
    "content_filter_retry" -> R.string.preset_audit_event_filter
    else -> R.string.preset_audit_event_other
}

private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatTime(epochMillis: Long): String =
    if (epochMillis <= 0L) {
        "--"
    } else {
        runCatching {
            Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(TIME_FORMATTER)
        }.getOrDefault("--")
    }

/** 审计事件图标：与文案语义对齐，扫一眼就能分出"注入/重试/续写"。 */
private fun auditEventIcon(event: String): ImageVector = when (event) {
    "preset_applied" -> Icons.Rounded.Security
    "preset_missing" -> Icons.Rounded.History
    "continue_truncated" -> Icons.Rounded.Bolt
    else -> Icons.Rounded.Refresh
}
