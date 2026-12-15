package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.core.AndroidAgentLogger

import org.json.JSONArray
import org.json.JSONObject
import io.github.mangi.eta.agent.model.catalog.AgentTerminalToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentFileToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.context.PersonalSearchTools

internal enum class RootRequirement { NONE, PARTIAL, REQUIRED }
internal enum class LsposedRequirement { NONE, OPTIONAL, REQUIRED }

internal enum class ToolSystemAccess { NONE, NOTIFICATIONS, USAGE, LOCATION, CALENDAR_READ, CALENDAR_WRITE }

internal data class LocalToolRequirement(
    val rootRequirement: RootRequirement,
    val lsposedRequirement: LsposedRequirement = LsposedRequirement.NONE,
    val accessibility: Boolean = false,
    val systemAccess: ToolSystemAccess = ToolSystemAccess.NONE,
    val colorOs: Boolean = false,
    val gui: Boolean = false,
    val freshObservation: Boolean = false,
)

/** 展示、模型目录与执行边界共同使用的本地工具能力合同。未登记的工具不能发布。 */
internal object AgentToolRequirements {
    private val definitions = buildMap {
        fun register(root: RootRequirement, vararg names: String) {
            names.forEach { name ->
                check(put(name, LocalToolRequirement(root)) == null) { "Duplicate tool: $name" }
            }
        }
        register(
            RootRequirement.NONE,
            "get_current_context", "search_apps", "launch_app", "present_to_user", "open_uri", "browser_use", "web_search", "fetch_url", "search_images",
            "web_search_config", "fetch_url_config", "search_images_config",
            "observe_screen", "release_gui", "tap", "tap_area", "tap_element", "long_press",
            "long_press_element", "swipe", "scroll", "scroll_element", "type_text", "input_text",
            "replace_text", "clear_text", "set_clipboard", "get_clipboard", "paste_text",
            "wait", "wait_for_text", "wait_for_package", "open_system_panel",
            "set_alarm", "set_timer", "device_status", "inspect_app", "media_control", "set_volume",
            "search_notification_history", "recent_app_activity", "app_usage_summary",
            "get_current_location", "get_device_environment", "memory_get", "memory_write",
            "character_memory_get", "character_memory_write",
            "skills_list", "skills_read", "skills_read_resource", "skills_list_curated",
            "skills_inspect_github", "skills_install_from_github",
            "generate_image",
            // 九个 preset 工具全部登记：工具能力页对每个条目都查这张表，
            // 漏一个就是 `requireNotNull` 抛异常 —— 表现是"打开工具能力页直接闪退"。
            // 新增 preset 工具时必须同步补这里，`PresetToolsTest` 有一条用例钉住两边数量一致。
            "profile_list", "profile_read", "profile_update", "profile_create", "profile_apply",
            "profile_delete", "profile_restore", "profile_history", "profile_judge_probe",
            "site_list", "site_add", "site_set_enabled", "site_remove",
            "site_read", "site_update", "site_restore",
            // 这三个之前只靠 site_ 前缀兜底：能用，但依赖表里没登记。
            "site_test", "site_schema", "site_set_secret",
            "capability_list", "capability_bind", "capability_unbind", "capability_test",
        )
        register(
            RootRequirement.PARTIAL,
            "press_key", "network_info", "get_setting", "recent_notifications",
            "search_personal_orders", "terminal", "terminal_job", "terminal_daemon", "read_file",
            "write_file", "list_directory", "read_image", "edit_file", "stat_file", "glob_files", "grep_files",
        )
        register(
            RootRequirement.REQUIRED,
            "top_memory_apps", "top_storage_apps", "wifi_credentials", "read_sms_code",
            "get_logcat", "set_setting", "set_device_state", "app_state_control",
            "list_alarms", "list_active_timers", "get_health_summary", "search_clipboard_history",
            "search_media", "search_audio", "search_recordings", "search_files",
            "search_calendar_events", "search_contacts", "search_call_history", "search_messages",
            "search_downloads", "search_notes", "search_coloros_recordings",
            "search_recording_summaries", "search_system_memories", "search_saved_places",
            "search_qq_chat_images", "search_wechat_chat_images",
        )
        PersonalSearchTools.names.forEach { put(it, LocalToolRequirement(RootRequirement.REQUIRED, colorOs = true)) }
        AgentPhoneToolCatalog.entries.forEach { entry ->
            put(entry.name, LocalToolRequirement(entry.root, colorOs = entry.colorOs,
                systemAccess = if (entry.name.contains("calendar")) {
                    if (entry.write) ToolSystemAccess.CALENDAR_WRITE else ToolSystemAccess.CALENDAR_READ
                } else ToolSystemAccess.NONE))
        }
        put("search_calendar_events", LocalToolRequirement(RootRequirement.PARTIAL, systemAccess = ToolSystemAccess.CALENDAR_READ))
        listOf(
            "observe_screen", "tap", "tap_area", "tap_element", "long_press",
            "long_press_element", "swipe", "scroll", "scroll_element", "type_text", "input_text",
            "replace_text", "clear_text", "paste_text", "press_key", "open_system_panel",
            "wait_for_text", "wait_for_package",
        ).forEach { name -> put(name, getValue(name).copy(accessibility = true)) }
        listOf(
            "observe_screen", "launch_app", "present_to_user", "open_uri", "open_system_panel",
            "wait", "wait_for_text", "wait_for_package", "set_clipboard", "get_clipboard",
        ).forEach { name -> put(name, getValue(name).copy(gui = true)) }
        listOf(
            "tap", "tap_area", "tap_element", "long_press", "long_press_element", "swipe",
            "scroll", "scroll_element", "type_text", "input_text", "replace_text", "clear_text",
            "paste_text", "press_key",
        ).forEach { name -> put(name, getValue(name).copy(gui = true, freshObservation = true)) }
        mapOf(
            "recent_notifications" to ToolSystemAccess.NOTIFICATIONS,
            "search_notification_history" to ToolSystemAccess.NOTIFICATIONS,
            "search_personal_orders" to ToolSystemAccess.NOTIFICATIONS,
            "recent_app_activity" to ToolSystemAccess.USAGE,
            "app_usage_summary" to ToolSystemAccess.USAGE,
            "get_current_location" to ToolSystemAccess.LOCATION,
        ).forEach { (name, access) -> put(name, getValue(name).copy(systemAccess = access)) }
        listOf(
            "search_notes", "search_coloros_recordings", "search_recording_summaries",
            "search_system_memories", "search_saved_places",
        ).forEach { name -> put(name, getValue(name).copy(colorOs = true)) }
        // 系统记忆优先使用 Hook 桥接，框架失联时仍有独立的 Root 快照来源。
        listOf("search_system_memories", "search_saved_places", "search_personal_orders").forEach { name ->
            put(name, getValue(name).copy(lsposedRequirement = LsposedRequirement.OPTIONAL))
        }
    }

    val toolNames: Set<String> get() = definitions.keys

    /**
     * 站点声明的操作工具（`site_<站点>_<操作>`）在运行期才知道名字，注册不进 [definitions]
     * （那里的 put 会做重名检查）。这里给它们一条显式通道：不要求 root，也不参与能力裁剪。
     */
    /**
     * 站点操作工具名可以是自定义的（`tool_name`），不一定带 `site_` 前缀。
     * 这些名字由目录生成时动态登记，否则会被当成未知工具直接抛异常。
     */
    private val dynamicSiteTools = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun registerDynamicSiteTools(names: Collection<String>) {
        dynamicSiteTools.clear()
        dynamicSiteTools.addAll(names)
    }

    fun find(name: String): LocalToolRequirement? =
        definitions[PersonalSearchTools.canonical(name)]
            ?: siteRequirement(name)
            ?: if (name in dynamicSiteTools) LocalToolRequirement(RootRequirement.NONE) else null

    /** 站点操作工具：与 fetch_url 同级（需要出网、不需要 root）。 */
    private fun siteRequirement(name: String): LocalToolRequirement? =
        if (name.startsWith("site_")) LocalToolRequirement(RootRequirement.NONE) else null

    /**
     * 这个工具要不要求 root。
     *
     * 查不到时按 [RootRequirement.NONE] 处理并留痕，**不抛**：这个函数在**请求路径**上
     * （`AgentToolCatalog` 装目录时逐工具调用），抛出去就是整轮请求失败。
     * 少登记一条的正确降级是"当成不需要 root、照常下发"，而不是让用户这一轮直接没有回复。
     */
    fun rootRequirement(name: String): RootRequirement {
        val requirement = find(name)
        if (requirement == null) {
            AndroidAgentLogger.warnThrottled("tool_requirement_missing") {
                "Missing tool requirements, assuming NONE: $name"
            }
            return RootRequirement.NONE
        }
        return requirement.rootRequirement
    }

    fun requiresAccessibility(name: String): Boolean = find(name)?.accessibility == true

    fun requiresGuiControl(name: String?): Boolean = name?.let(::find)?.gui == true

    fun requiresFreshObservation(name: String): Boolean = find(name)?.freshObservation == true

    fun hasForegroundIntentFallback(name: String?): Boolean = name == "set_alarm" || name == "set_timer"

    fun rootDenied(name: String, arguments: JSONObject, rootAvailable: Boolean): Boolean {
        if (rootAvailable) return false
        if (rootRequirement(name) == RootRequirement.REQUIRED) return true
        return when (name) {
            "press_key" -> arguments.optString("button").equals("PASTE", ignoreCase = true)
            else -> false
        }
    }

    /** 复制后收窄，不能修改下一轮或另一个 run 共用的原始 Schema。 */
    fun project(tools: JSONArray, rootAvailable: Boolean): JSONArray = JSONArray().also { result ->
        for (index in 0 until tools.length()) {
            val original = tools.getJSONObject(index)
            val name = original.getJSONObject("function").getString("name")
            val requirement = rootRequirement(name)
            if (!rootAvailable && requirement == RootRequirement.REQUIRED) continue
            val tool = JSONObject(original.toString())
            if (!rootAvailable) projectUnprivileged(tool.getJSONObject("function"))
            result.put(tool)
        }
    }

    private fun projectUnprivileged(function: JSONObject) {
        val properties = function.getJSONObject("parameters").optJSONObject("properties")
        if (function.getString("name") in AgentFileToolCatalog.names + AgentTerminalToolCatalog.names) {
            properties?.optJSONObject("identity")?.put("enum", JSONArray().put("user"))
                ?.put("description", "显式选择宿主身份；当前可用 user（Eta App UID）。省略时沿用本次运行的默认身份。")
        }
        when (function.getString("name")) {
            "read_image" -> properties?.getJSONObject("path")?.put("description",
                "当前应用有权读取的绝对图片路径、file URI 或已授权的 content URI。")
            "press_key" -> properties?.getJSONObject("button")?.let { button ->
                val values = button.getJSONArray("enum")
                button.put("enum", JSONArray().also { allowed ->
                    for (i in 0 until values.length()) {
                        val value = values.getString(i)
                        if (!value.equals("PASTE", ignoreCase = true)) allowed.put(value)
                    }
                })
                button.put("description", "无障碍支持的系统按键；输入文本请使用 type_text。")
            }
            "search_personal_orders" -> function.put("description",
                "从用户已授权保存的通知历史检索外卖、购物、快递、票券和出行订单。")
        }
    }
}
