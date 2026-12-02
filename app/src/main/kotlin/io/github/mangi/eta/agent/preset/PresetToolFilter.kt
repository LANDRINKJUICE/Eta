package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.context.PersonalSearchTools
import io.github.mangi.eta.agent.model.catalog.AgentPhoneToolCatalog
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

    private fun isReadOnly(name: String): Boolean =
        name.isNotBlank() &&
            (name in SubagentProfile.READ_ONLY_TOOLS ||
                name in PersonalSearchTools.names ||
                name in AgentPhoneToolCatalog.reads)
}
