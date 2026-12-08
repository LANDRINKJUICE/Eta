package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.subagent.SubagentProfile
import org.json.JSONArray
import org.json.JSONObject

/**
 * 按预设的工具档位裁剪工具目录。
 *
 * `NONE` 直接给空数组：模型连工具定义都看不到，就不会"顺手帮你查一下"。
 * `READ_ONLY` 与子智能体的只读集合保持一致，避免两套口径。
 */
internal object PresetToolFilter {

    fun apply(tools: JSONArray, profile: PresetToolProfile): JSONArray = when (profile) {
        PresetToolProfile.ALL -> tools
        PresetToolProfile.NONE -> JSONArray()
        PresetToolProfile.READ_ONLY -> JSONArray().also { filtered ->
            for (index in 0 until tools.length()) {
                val tool = tools.optJSONObject(index) ?: continue
                val name = tool.optJSONObject("function")?.optString("name").orEmpty()
                if (isReadOnly(name)) filtered.put(JSONObject(tool.toString()))
            }
        }
    }

    /**
     * 运行时的兜底：`apply` 只裁请求里的工具目录，模型仍可能凭历史里的工具名发出调用。
     * 这里给出同一个口径的判定，供 loop 在执行前复核。
     */
    fun allows(name: String, profile: PresetToolProfile): Boolean = when (profile) {
        PresetToolProfile.ALL -> true
        PresetToolProfile.NONE -> false
        PresetToolProfile.READ_ONLY -> isReadOnly(name)
    }

    /**
     * 按模型发出的顺序合并执行结果。
     *
     * Anthropic 要求 `tool_result` 与 `tool_use` 严格同序，错序直接 400；
     * 而被预设拦下的调用是"没执行"的，很容易被追加到末尾。这里把顺序固定下来：
     * 输入什么顺序，输出就是什么顺序，缺的那条用 [rejected] 补位。
     */
    fun <T> mergeInCallOrder(
        callIds: List<String>,
        executed: Map<String, T>,
        rejected: (String) -> T,
    ): List<T> = callIds.map { id -> executed[id] ?: rejected(id) }

    private fun isReadOnly(name: String): Boolean =
        name.isNotBlank() &&
            (name in SubagentProfile.READ_ONLY_TOOLS ||
                name in PersonalSearchTools.names ||
                name in AgentPhoneToolCatalog.reads ||
                name in AgentPresetToolCatalog.reads ||
                // 站点工具对只读档位同样放行：站点自己声明 writes，具体能不能写由站点定义决定。
                name.startsWith("site_"))
}
