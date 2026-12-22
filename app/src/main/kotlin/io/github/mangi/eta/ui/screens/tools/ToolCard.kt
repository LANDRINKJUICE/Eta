package io.github.mangi.eta.ui.screens.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.RootRequirement
import io.github.mangi.eta.ui.components.iconForTool
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaSwitchIndicator
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.model.AgentToolsAction
import io.github.mangi.eta.ui.model.ToolItemUi
import io.github.mangi.eta.ui.model.actualToolName
import io.github.mangi.eta.ui.model.toolCardAction
import io.github.mangi.eta.ui.model.toolCardRequirement

@Composable
internal fun ToolSwitchRow(
    tool: ToolItemUi,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    rootGranted: Boolean,
    capabilities: AgentToolCapabilities,
    onAction: (AgentToolsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDescription by remember(tool.id) { mutableStateOf(false) }
    val description = if (!rootGranted && tool.id == "terminal") {
        stringResource(R.string.capability_terminal_ordinary_summary)
    } else {
        tool.summary
    }
    val requirementText = toolRequirementText(tool.id, rootGranted, capabilities)
    val fullDescription = listOfNotNull(description, requirementText).joinToString("\n\n")
    val action = toolCardAction(tool.id, capabilities)
    val actionLabel = when (action) {
        is AgentToolsAction.OpenCapability -> stringResource(R.string.web_tools_configure_action)
        AgentToolsAction.OpenImageGenSettings -> stringResource(R.string.image_gen_configure_action)
        AgentToolsAction.OpenBrowser -> stringResource(R.string.action_open_browser)
        AgentToolsAction.OpenPermissions -> stringResource(R.string.tools_manage_permissions)
        AgentToolsAction.OpenEnhancements -> null
        else -> null
    }
    val iconVector = iconForTool(tool.id)
    val switchInteraction = remember { MutableInteractionSource() }
    val switchPressed by switchInteraction.collectIsPressedAsState()
    val switchScale = rememberEtaPressScale(switchPressed)

    EtaInfoItem(
        title = tool.title,
        summary = description,
        enabled = true,
        // 开关自己持有 toggleable；整行不再直接翻转 checked，避免同一次点击切两次。
        modifier = modifier,
        startAction = {
            Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                EtaIcon(
                    icon = iconVector,
                    tint = if (checked) Eta.colors.brandCompound else Eta.colors.mutedForeground,
                )
            }
        },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (requirementText != null) {
                    EtaBadge(
                        text = requirementText,
                        variant = EtaBadgeVariant.Outline,
                        modifier = Modifier.padding(end = EtaSpacing.xs),
                    )
                }
                if (action != null && actionLabel != null) {
                    EtaTextButton(
                        text = actionLabel,
                        onClick = { onAction(action) },
                        leadingIcon = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    )
                }
                EtaIconButton(
                    icon = Icons.Rounded.Info,
                    contentDescription = stringResource(R.string.ui_description_named, tool.title),
                    onClick = { showDescription = true },
                )
                Box(
                    modifier = Modifier
                        .toggleable(
                            value = checked,
                            interactionSource = switchInteraction,
                            indication = null,
                            enabled = true,
                            role = Role.Switch,
                            onValueChange = onCheckedChange,
                        )
                        .heightIn(min = EtaDimens.touchTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = switchScale
                            scaleY = switchScale
                        },
                    ) {
                        EtaSwitchIndicator(checked = checked)
                    }
                }
            }
        },
    )

    EtaNoticeDialog(
        show = showDescription,
        title = tool.title,
        description = fullDescription,
        confirmText = stringResource(R.string.action_done),
        onConfirm = { showDescription = false },
        onDismiss = { showDescription = false },
    )
}

@Composable
private fun toolRequirementText(id: String, rootGranted: Boolean, capabilities: AgentToolCapabilities): String? {
    val requirement = toolCardRequirement(id)
    val unavailableCode = capabilities.unavailableCode(actualToolName(id))
    return when {
        !rootGranted && requirement.rootRequirement == RootRequirement.REQUIRED -> stringResource(R.string.capability_root_required)
        !capabilities.accessibilityAvailable && requirement.accessibility -> stringResource(R.string.capability_accessibility_required)
        unavailableCode == "NOTIFICATION_ACCESS_REQUIRED" -> stringResource(R.string.capability_notification_access_required)
        unavailableCode == "APP_USAGE_ACCESS_REQUIRED" -> stringResource(R.string.capability_usage_access_required)
        unavailableCode == "LOCATION_PERMISSION_REQUIRED" -> stringResource(R.string.capability_location_access_required)
        requirement.colorOs -> stringResource(R.string.capability_coloros_required)
        !rootGranted && requirement.rootRequirement == RootRequirement.PARTIAL -> stringResource(R.string.capability_root_partial)
        else -> null
    }
}
