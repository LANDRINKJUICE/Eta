package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.model.AgentContextUsageUi
import io.github.mangi.eta.ui.model.formatContextUsage

@Composable
internal fun AgentContextUsageButton(
    usage: AgentContextUsageUi,
    onCompact: () -> Unit = {},
    canCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val progress = usage.progress
    val isDark = Eta.colors.isDark
    val ink = Eta.colors.foreground
    // 常态低占用采用中性细环，避免小比例蓝色缺口在输入栏里看起来像卡住的加载圈；高水位再亮起预警色。
    val progressColor = when {
        progress == null -> ink.copy(alpha = if (isDark) 0.36f else 0.32f)
        progress >= 0.92f -> Eta.colors.destructive
        progress >= 0.75f -> Eta.colors.warning
        else -> ink.copy(alpha = if (isDark) 0.48f else 0.42f)
    }
    val locale = LocalConfiguration.current.locales[0]
    val summary = formatContextUsage(
        usage = usage,
        noUsageText = stringResource(R.string.context_no_previous_usage),
        noLimitText = stringResource(R.string.context_no_model_limit),
        locale = locale,
    )
    val detail = when {
        usage.contextWindow == null -> summary
        usage.contextTokens == null -> stringResource(R.string.context_usage_after_response)
        else -> stringResource(R.string.context_usage_previous_response, summary)
    }
    val usageDescription = stringResource(
        R.string.context_usage_description,
        summary.replace('\n', ' '),
    )
    var showPopover by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed)

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(EtaDimens.touchTarget)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = { showPopover = !showPopover },
                )
                .semantics { contentDescription = usageDescription },
            contentAlignment = Alignment.Center,
        ) {
            EtaProgressIndicator(
                size = EtaDimens.iconSmall,
                color = progressColor,
                // 缩放放在内层进度环：外层 48dp 热区不跟着缩。
                modifier = Modifier.graphicsLayer { scaleX = pressScale; scaleY = pressScale },
            )
        }
        ContextUsageStatsPopoverPopup(
            usage = usage,
            summaryText = summary,
            detailText = detail,
            canCompact = canCompact,
            onCompact = onCompact,
            onDismissRequest = { showPopover = false },
            show = showPopover,
        )
    }
}
