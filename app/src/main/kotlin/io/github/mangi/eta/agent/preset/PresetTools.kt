package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 预设工具的执行器：模型通过它读写预设，不直接接触文件系统或数据库。
 *
 * 所有写入都走 `PresetStore.save`，因此与界面共享同一套校验（长度上限、原子写、历史快照、
 * 内置预设的自定义标记）。工具层只负责参数解析与错误码。
 */
internal class PresetTools(
    private val context: Context,
    private val conversationId: String?,
) {

    fun execute(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        return try {
            val args = if (call.argumentsJson.isBlank()) JSONObject() else JSONObject(call.argumentsJson)
            val value = when (call.name) {
                AgentPresetToolCatalog.LIST -> list()
                AgentPresetToolCatalog.READ -> read(args)
                AgentPresetToolCatalog.UPDATE -> update(args)
                AgentPresetToolCatalog.CREATE -> create(args)
                AgentPresetToolCatalog.BIND -> bind(args)
                else -> error("UNKNOWN_TOOL", "未知预设工具")
            }
            result(value)
        } catch (_: JSONException) {
            result(error("INVALID_TOOL_ARGUMENTS", "预设工具参数无效"))
        } catch (failure: IllegalArgumentException) {
            result(error("INVALID_TOOL_ARGUMENTS", failure.message ?: "预设工具参数无效"))
        }
    }

    private fun list(): JSONObject {
        val array = JSONArray()
        PresetStore.index(context).forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", meta.id)
                    .put("name", meta.name)
                    .put("builtin", meta.builtin)
                    .put("bytes", meta.bytes),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("guide", AgentPresetToolCatalog.GUIDE)
            .put("presets", array)
    }

    private fun read(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PRESET_NOT_FOUND", "预设不存在：$id")
        val policy = PresetStore.readPolicy(context, id)
        val frame = PresetStore.readFrame(context, id)
        val arms = PresetStore.readArms(context, id)
        return JSONObject()
            .put("ok", true)
            .put("id", meta.id)
            .put("name", meta.name)
            .put("builtin", meta.builtin)
            .put("main", PresetStore.readMain(context, id))
            .put("boost", PresetStore.readBoost(context, id))
            .put("tools", policy.tools.wireValue)
            .put("refusal_retry", policy.refusalRetry)
            .put("max_attempts", policy.maxAttempts)
            .put("continue_on_truncation", policy.continueOnTruncation)
            .put("envelope", policy.envelope)
            .put("turn_assertion", policy.turnAssertion)
            .put("arms", JSONArray(arms.ifEmpty { PresetTexts.defaultArms() }))
            .put("frame_envelope", frame.envelope)
            .put("frame_tail", frame.tail)
            .put("frame_assertion", frame.assertion)
    }

    private fun update(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PRESET_NOT_FOUND", "预设不存在：$id")
        val policy = PresetStore.readPolicy(context, id)
        val frame = PresetStore.readFrame(context, id)

        val main = args.optStringOrNull("main") ?: PresetStore.readMain(context, id)
        val boost = args.optStringOrNull("boost") ?: PresetStore.readBoost(context, id)
        if (main.length > PresetStore.MAX_TEXT_CHARS || boost.length > PresetStore.MAX_TEXT_CHARS) {
            return error("PRESET_TOO_LARGE", "正文或强化段超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
        }
        val requestedName = args.optStringOrNull("name")?.trim()
        if (meta.builtin && requestedName != null && requestedName != meta.name) {
            return error("PRESET_BUILTIN_RENAME_REJECTED", "内置预设的名称固定，请复制一份再改名")
        }
        val requestedTools = args.optStringOrNull("tools")?.trim()?.lowercase()
        if (requestedTools != null && PresetToolProfile.entries.none { it.wireValue == requestedTools }) {
            return error("INVALID_TOOL_ARGUMENTS", "tools 只能是 all / read / none，收到：$requestedTools")
        }
        val nextPolicy = policy.copy(
            tools = requestedTools?.let { PresetToolProfile.fromWire(it) } ?: policy.tools,
            refusalRetry = args.optBooleanOrNull("refusal_retry") ?: policy.refusalRetry,
            maxAttempts = args.optIntOrNull("max_attempts") ?: policy.maxAttempts,
            continueOnTruncation = args.optBooleanOrNull("continue_on_truncation") ?: policy.continueOnTruncation,
            envelope = args.optBooleanOrNull("envelope") ?: policy.envelope,
            turnAssertion = args.optBooleanOrNull("turn_assertion") ?: policy.turnAssertion,
        ).normalized()
        val nextFrame = frame.copy(
            envelope = args.optStringOrNull("frame_envelope") ?: frame.envelope,
            tail = args.optStringOrNull("frame_tail") ?: frame.tail,
            assertion = args.optStringOrNull("frame_assertion") ?: frame.assertion,
        )
        val arms = args.optJSONArray("arms")?.let { array ->
            (0 until minOf(array.length(), PresetStore.ARM_COUNT)).map { array.optString(it) }
        } ?: PresetStore.readArms(context, id)

        val saved = PresetStore.save(
            context = context,
            id = id,
            name = requestedName ?: meta.name,
            main = main,
            boost = boost,
            policy = nextPolicy,
            arms = arms,
            frame = nextFrame,
        )
        return if (saved) {
            JSONObject().put("ok", true).put("id", id)
        } else {
            error("PRESET_SAVE_REJECTED", "预设保存被拒绝：检查长度上限或 id 是否合法")
        }
    }

    private fun create(args: JSONObject): JSONObject {
        val name = args.optString("name").trim()
        if (name.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "name 不能为空")
        val templateId = args.optStringOrNull("template_id")
        val template = templateId?.let { wanted -> PresetTemplates.ALL.firstOrNull { it.id == wanted } }
        if (templateId != null && template == null) {
            return error("PRESET_TEMPLATE_NOT_FOUND", "模板不存在：$templateId")
        }
        val id = if (template != null) {
            val created = PresetStore.newId()
            val ok = PresetStore.save(
                context = context,
                id = created,
                name = name.take(PresetStore.MAX_NAME_CHARS),
                main = template.main,
                boost = template.boost,
                policy = template.policy,
            )
            if (!ok) return error("PRESET_SAVE_REJECTED", "从模板创建失败")
            created
        } else {
            PresetStore.create(
                context = context,
                name = name.take(PresetStore.MAX_NAME_CHARS),
                fromId = args.optStringOrNull("from_id"),
            ) ?: return error("PRESET_SAVE_REJECTED", "创建预设失败（来源 id 可能不存在）")
        }
        args.optStringOrNull("main")?.let { text ->
            if (text.length > PresetStore.MAX_TEXT_CHARS) {
                return error("PRESET_TOO_LARGE", "正文超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
            }
            val written = PresetStore.save(
                context = context,
                id = id,
                name = name.take(PresetStore.MAX_NAME_CHARS),
                main = text,
                boost = PresetStore.readBoost(context, id),
                policy = PresetStore.readPolicy(context, id),
                arms = PresetStore.readArms(context, id),
                frame = PresetStore.readFrame(context, id),
            )
            // 预设已经建出来了，正文却没写进去——不能回 ok，否则模型会以为内容已生效
            if (!written) {
                return error("PRESET_SAVE_REJECTED", "预设已创建（$id），但正文写入被拒绝，请用 preset_update 重试")
            }
        }
        return JSONObject().put("ok", true).put("id", id).put("name", name)
    }

    private fun bind(args: JSONObject): JSONObject {
        val requested = args.optString("preset_id").trim()
        if (requested.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "preset_id 不能为空")
        val scope = args.optString("scope").trim().ifBlank { "conversation" }
        val off = requested == PresetStore.OFF_ID
        if (!off && PresetStore.index(context).none { it.id == requested }) {
            return error("PRESET_NOT_FOUND", "预设不存在：$requested")
        }
        return when (scope) {
            "default" -> {
                PresetStore.setDefaultPreset(context, if (off) null else requested)
                JSONObject().put("ok", true).put("scope", "default")
                    .put("preset_id", if (off) PresetStore.OFF_ID else requested)
            }
            "conversation" -> {
                val target = conversationId?.takeIf { it.isNotBlank() }
                    ?: return error("PRESET_NO_CONVERSATION", "当前没有会话，只能设置默认预设（scope=default）")
                PresetStore.setBinding(context, target, if (off) PresetStore.OFF_ID else requested)
                JSONObject().put("ok", true).put("scope", "conversation")
                    .put("conversation_id", target)
                    .put("preset_id", if (off) PresetStore.OFF_ID else requested)
            }
            else -> error("INVALID_TOOL_ARGUMENTS", "scope 只能是 conversation 或 default")
        }
    }

    private fun requireId(args: JSONObject): String {
        val id = args.optString("preset_id").trim()
        require(id.isNotEmpty()) { "preset_id 不能为空" }
        require(PresetStore.isValidId(id)) { "preset_id 不合法：$id" }
        return id
    }

    private fun result(value: JSONObject) = AgentModelClient.ToolResult(value.toString())

    private fun error(code: String, message: String) =
        JSONObject().put("ok", false).put("code", code).put("message", message)

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) optBoolean(key) else null

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null
}
