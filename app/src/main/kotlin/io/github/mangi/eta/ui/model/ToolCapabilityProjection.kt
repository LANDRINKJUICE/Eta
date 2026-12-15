package io.github.mangi.eta.ui.model

import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import io.github.mangi.eta.agent.tool.LocalToolRequirement
import io.github.mangi.eta.agent.tool.RootRequirement
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.ui.screens.capabilities.CapabilityKind

/**
 * 浏览器的几个说明卡展示同一工具的不同操作，要求仍来自实际执行工具。
 *
 * 查不到时**不抛**：这张表只决定"要不要 root / 这台机器支不支持"，缺一条的正确降级是
 * "当成不需要额外权限、照常显示"，而不是让整页崩掉。曾经 `requireNotNull` 在新增 preset
 * 工具后直接把工具能力页打崩了——用户侧的现象是"点开工具页面闪退"，而根因只是少登记一行。
 * 缺登记仍然要能看见，所以留一条日志（含 id），别让它悄悄过去。
 */
internal fun toolCardRequirement(id: String): LocalToolRequirement {
    val toolName = actualToolName(id)
    return AgentToolRequirements.find(toolName) ?: run {
        AndroidAgentLogger.warnThrottled("tool_card_requirement_missing") { "Unknown tool card: $id" }
        LocalToolRequirement(RootRequirement.NONE)
    }
}

internal fun visibleOnCurrentDevice(id: String, rootGranted: Boolean, colorOs: Boolean): Boolean {
    val requirement = toolCardRequirement(id)
    return (rootGranted || requirement.rootRequirement != RootRequirement.REQUIRED) &&
        (colorOs || !requirement.colorOs)
}

internal fun actualToolName(id: String): String = when (id) {
    "browser_read", "browser_interact", "browser_screenshot" -> "browser_use"
    else -> id
}

internal fun projectToolGroups(groups: List<ToolGroupUi>, showAll: Boolean, rootGranted: Boolean, colorOs: Boolean): List<ToolGroupUi> =
    groups.map { group ->
        group.copy(tools = group.tools.filter { showAll || visibleOnCurrentDevice(it.id, rootGranted, colorOs) })
    }.filter { it.tools.isNotEmpty() }

/** 普通权限的缺失优先给出可执行的授权入口，查看增强说明本身不会请求 Root。 */
internal fun toolCardAction(id: String, capabilities: AgentToolCapabilities): AgentToolsAction? {
    val requirement = toolCardRequirement(id)
    return when (capabilities.unavailableCode(actualToolName(id))) {
        "ROOT_REQUIRED", "DEVICE_UNSUPPORTED" -> AgentToolsAction.OpenEnhancements
        null -> when {
            id == "web_search" -> AgentToolsAction.OpenCapability(CapabilityKind.Search)
            id == "fetch_url" -> AgentToolsAction.OpenCapability(CapabilityKind.Read)
            id == "generate_image" -> AgentToolsAction.OpenImageGenSettings
            id.startsWith("browser_") -> AgentToolsAction.OpenBrowser
            !capabilities.rootAvailable && requirement.rootRequirement == RootRequirement.PARTIAL ->
                AgentToolsAction.OpenEnhancements
            else -> null
        }
        else -> AgentToolsAction.OpenPermissions
    }
}
