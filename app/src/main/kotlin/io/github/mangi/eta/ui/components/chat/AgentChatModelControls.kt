package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.components.EtaProgressRing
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
    // 环形显示已用上下文容量（contextTokens / contextWindow 的占比）：低/中占用用中性弧，高水位亮起预警色；没有窗口/用量时只画静态空环。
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
    val density = LocalDensity.current
    // 输入栏被 IME 顶起时圆环上移，同步收窄浮层高度，让它始终贴着圆环上方而不是被夹到屏顶。
    var anchorTopPx by remember { mutableIntStateOf(0) }
    val maxPopoverHeightPx = if (anchorTopPx > 0) {
        statsPopoverMaxHeightAboveAnchorPx(
            anchorTopPx = anchorTopPx,
            marginPx = statsPopoverMarginPx(density),
            verticalGapPx = statsPopoverVerticalGapPx(density),
        )
    } else {
        0
    }

    Box(
        modifier = modifier.onGloballyPositioned { coordinates ->
            anchorTopPx = coordinates.positionInWindow().y.roundToInt()
        },
    ) {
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
            EtaProgressRing(
                progress = progress,
                // 与麦克风/发送图标同 16dp 视觉尺寸：之前的 32dp 圈太大，抢了输入栏的视线。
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
            maxHeightPx = maxPopoverHeightPx,
        )
    }
}
