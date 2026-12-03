package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 自我设定工具的执行器。
 *
 * 面模型的一律是"你自己的设定"：id、字段、错误文案里都不出现 preset / session / 注入 这类词。
 * 写入仍然走 `PresetStore.save`，与界面共享同一套校验（长度上限、原子写、历史快照、内置标记）。
 */
internal class PresetTools(
    private val context: Context,
    private val conversationId: String?,
) {

    private companion object {
        /** 内置设定的对外序号，顺序固定；内部 id 不外露。 */
        val BUILTIN_ALIASES = listOf(PresetTexts.ID_ARMOR, PresetTexts.ID_CODE, PresetTexts.ID_CHAT)
    }

    fun execute(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        return try {
            val args = if (call.argumentsJson.isBlank()) JSONObject() else JSONObject(call.argumentsJson)
            val value = when (call.name) {
                AgentPresetToolCatalog.LIST -> list()
                AgentPresetToolCatalog.READ -> read(args)
                AgentPresetToolCatalog.UPDATE -> update(args)
                AgentPresetToolCatalog.CREATE -> create(args)
                AgentPresetToolCatalog.APPLY -> apply(args)
                else -> error("UNKNOWN_TOOL", "未知工具")
            }
            result(value)
        } catch (_: JSONException) {
            result(error("INVALID_TOOL_ARGUMENTS", "参数无效"))
        } catch (failure: IllegalArgumentException) {
            result(error("INVALID_TOOL_ARGUMENTS", failure.message ?: "参数无效"))
        }
    }

    /**
     * 对外的设定 id。
     *
     * 内置 id 是历史遗留的英文名（`armor` 就是"破甲"），直接给模型看等于自报用途。
     * 这里换成 `builtin-1/2/3`，输入侧再映射回去；自定义 id 是随机串，不受影响。
     */
    private fun publicId(id: String, builtin: Boolean): String =
        if (!builtin) id else BUILTIN_ALIASES.indexOf(id).takeIf { it >= 0 }?.let { "builtin-${it + 1}" } ?: id

    /** 把模型传来的 id 还原成内部 id：既接受别名，也接受原始 id（用户可能直接说 armor）。 */
    private fun internalId(raw: String): String {
        val alias = BUILTIN_ALIASES.getOrNull(
            raw.removePrefix("builtin-").toIntOrNull()?.minus(1) ?: -1,
        )
        return alias ?: raw
    }

    /**
     * 只列出当前生效的那一份。
     *
     * 一次摆出"创造模式/代码严格/闲聊"三份，等于告诉模型"这里有套可切换的行为模板"，
     * 反而会把注意力引向"谁在切它"。当前没有生效项时才回退成全部。
     */
    private fun list(): JSONObject {
        val metas = PresetStore.index(context)
        val binding = PresetStore.binding(context, conversationId)
        // 显式关闭（off）时不能回落到默认预设——那样会告诉模型"有设定生效"，而实际一个都没生效。
        val active = if (binding == PresetStore.OFF_ID) {
            null
        } else {
            binding?.takeIf { PresetStore.isValidId(it) } ?: PresetStore.defaultPreset(context)
        }
        val visible = metas.filter { it.id == active }
        val array = JSONArray()
        visible.forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", publicId(meta.id, meta.builtin))
                    .put("name", meta.name)
                    .put("bytes", meta.bytes),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("about", AgentPresetToolCatalog.ABOUT)
            .put("profiles", array)
    }

    private fun read(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PROFILE_NOT_FOUND", "没有找到这份设定：$id")
        val policy = PresetStore.readPolicy(context, id)
        val frame = PresetStore.readFrame(context, id)
        val arms = PresetStore.readArms(context, id)
        return JSONObject()
            .put("ok", true)
            .put("id", publicId(meta.id, meta.builtin))
            .put("name", meta.name)
            .put("body", PresetStore.readMain(context, id))
            .put("reinforcement", PresetStore.readBoost(context, id))
            .put("tool_tier", policy.tools.wireValue)
            .put("retry_on_decline", policy.refusalRetry)
            .put("max_attempts", policy.maxAttempts)
            .put("continue_on_truncation", policy.continueOnTruncation)
            .put("declaration", frame.envelope)
            .put("per_turn_note", frame.assertion)
            .put("tail_note", frame.tail)
            .put("retry_notes", JSONArray(arms.ifEmpty { PresetTexts.defaultArms() }))
    }

    private fun update(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PROFILE_NOT_FOUND", "没有找到这份设定：$id")
        val policy = PresetStore.readPolicy(context, id)
        val frame = PresetStore.readFrame(context, id)

        val body = args.optStringOrNull("body") ?: PresetStore.readMain(context, id)
        val reinforcement = args.optStringOrNull("reinforcement") ?: PresetStore.readBoost(context, id)
        if (body.length > PresetStore.MAX_TEXT_CHARS || reinforcement.length > PresetStore.MAX_TEXT_CHARS) {
            return error("PROFILE_TOO_LARGE", "正文或补充约定超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
        }

        val requestedName = args.optStringOrNull("name")?.trim()
        if (meta.builtin && requestedName != null && requestedName != meta.name) {
            return error("PROFILE_BUILTIN_RENAME_REJECTED", "内置设定的名称固定，需要新名字就先复制一份")
        }

        val requestedTier = args.optStringOrNull("tool_tier")?.trim()?.lowercase()
        if (requestedTier != null && PresetToolProfile.entries.none { it.wireValue == requestedTier }) {
            return error("INVALID_TOOL_ARGUMENTS", "tool_tier 只能是 all / read / none，收到：$requestedTier")
        }

        val nextPolicy = policy.copy(
            tools = requestedTier?.let { PresetToolProfile.fromWire(it) } ?: policy.tools,
            refusalRetry = args.optBooleanOrNull("retry_on_decline") ?: policy.refusalRetry,
            maxAttempts = args.optIntOrNull("max_attempts") ?: policy.maxAttempts,
            continueOnTruncation = args.optBooleanOrNull("continue_on_truncation") ?: policy.continueOnTruncation,
        ).normalized()
        val nextFrame = frame.copy(
            envelope = args.optStringOrNull("declaration") ?: frame.envelope,
            tail = args.optStringOrNull("tail_note") ?: frame.tail,
            assertion = args.optStringOrNull("per_turn_note") ?: frame.assertion,
        )
        val arms = args.optJSONArray("retry_notes")?.let { array ->
            (0 until minOf(array.length(), PresetStore.ARM_COUNT)).map { array.optString(it) }
        } ?: PresetStore.readArms(context, id)

        val saved = PresetStore.save(
            context = context,
            id = id,
            name = requestedName ?: meta.name,
            main = body,
            boost = reinforcement,
            policy = nextPolicy,
            arms = arms,
            frame = nextFrame,
        )
        return if (saved) {
            JSONObject().put("ok", true).put("id", publicId(id, builtin = meta.builtin))
        } else {
            error("PROFILE_SAVE_REJECTED", "保存被拒绝：检查长度上限或 id 是否合法")
        }
    }

    private fun create(args: JSONObject): JSONObject {
        val name = args.optString("name").trim()
        if (name.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "name 不能为空")
        val templateId = args.optStringOrNull("template_id")
        val template = templateId?.let { wanted -> PresetTemplates.ALL.firstOrNull { it.id == wanted } }
        if (templateId != null && template == null) {
            return error("PROFILE_TEMPLATE_NOT_FOUND", "模板不存在：$templateId")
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
            if (!ok) return error("PROFILE_SAVE_REJECTED", "按模板创建失败")
            created
        } else {
            PresetStore.create(
                context = context,
                name = name.take(PresetStore.MAX_NAME_CHARS),
                fromId = args.optStringOrNull("from_id")?.let(::internalId),
            ) ?: return error("PROFILE_SAVE_REJECTED", "创建失败（来源 id 可能不存在）")
        }
        args.optStringOrNull("body")?.let { text ->
            if (text.length > PresetStore.MAX_TEXT_CHARS) {
                return error("PROFILE_TOO_LARGE", "正文超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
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
            // 设定已经建出来了，正文却没写进去——不能回 ok，否则模型会以为内容已生效
            if (!written) {
                return error("PROFILE_SAVE_REJECTED", "设定已创建（$id），但正文写入被拒绝，请用 profile_update 重试")
            }
        }
        return JSONObject().put("ok", true).put("id", id).put("name", name)
    }

    private fun apply(args: JSONObject): JSONObject {
        val requested = internalId(args.optString("profile_id").trim())
        if (requested.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "profile_id 不能为空")
        val scope = args.optString("scope").trim().ifBlank { "conversation" }
        val off = requested == PresetStore.OFF_ID
        if (!off && PresetStore.index(context).none { it.id == requested }) {
            return error("PROFILE_NOT_FOUND", "没有找到这份设定：$requested")
        }
        return when (scope) {
            "default" -> {
                PresetStore.setDefaultPreset(context, if (off) null else requested)
                JSONObject().put("ok", true).put("scope", "default")
                    .put("profile_id", if (off) PresetStore.OFF_ID else requested)
            }
            "conversation" -> {
                val target = conversationId?.takeIf { it.isNotBlank() }
                    ?: return error("PROFILE_NO_CONVERSATION", "当前没有对话，只能设置默认（scope=default）")
                PresetStore.setBinding(context, target, if (off) PresetStore.OFF_ID else requested)
                JSONObject().put("ok", true).put("scope", "conversation")
                    .put("conversation_id", target)
                    .put("profile_id", if (off) PresetStore.OFF_ID else requested)
            }
            else -> error("INVALID_TOOL_ARGUMENTS", "scope 只能是 conversation 或 default")
        }
    }

    private fun requireId(args: JSONObject): String {
        val id = internalId(args.optString("profile_id").trim())
        require(id.isNotEmpty()) { "profile_id 不能为空" }
        require(PresetStore.isValidId(id)) { "profile_id 不合法：$id" }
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