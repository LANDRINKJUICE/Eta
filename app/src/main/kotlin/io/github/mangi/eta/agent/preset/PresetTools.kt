package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 内置设定的对外序号，顺序固定；内部 id 不外露。
 *
 * 从 [PresetTemplateBuilder.builtins] 派生，不另抄一份字面量：出厂份数一变，手抄清单就会
 * 静默错位——`builtin-2` 指到一份不存在的设定，`profile_read` 报 PROFILE_NOT_FOUND，
 * 而模型只是照着自己刚看到的序号改，从现象上完全看不出断在哪里。
 * 顺序仍由 `builtins()` 决定（`armor` 必须留在第一位），这里只按下标生成 `builtin-<序号>`。
 *
 * 用取值器而不是 `by lazy`：出厂清单现在读 `assets/presets/`，要已绑定的 Application Context
 * 才读得到；`by lazy` 会在第一次读不到时把空表冻住，之后序号表永远是空的。
 */
internal val BUILTIN_ALIASES: List<String> get() = PresetTemplateBuilder.builtins().map { it.id }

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
     * 这里换成 `builtin-<序号>`，输入侧再映射回去；自定义 id 是随机串，不受影响。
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
     * 列出全部设定。
     *
     * 只列"当前生效的那一份"会让模型改不了别的模板——而"让创造模式自己去增强任意一份"
     * 才是这个功能的用途。对内 id 仍然不暴露（对外是 builtin-<序号>）。
     */
    private fun list(): JSONObject {
        val array = JSONArray()
        PresetStore.index(context).forEach { meta ->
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
            .put("opening_note", frame.opening)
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

        val body = args.optTextOrNull("body") ?: PresetStore.readMain(context, id)
        val reinforcement = args.optTextOrNull("reinforcement") ?: PresetStore.readBoost(context, id)
        if (body.length > PresetStore.MAX_TEXT_CHARS || reinforcement.length > PresetStore.MAX_TEXT_CHARS) {
            return error("PROFILE_TOO_LARGE", "正文或补充约定超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
        }

        val requestedName = args.optTextOrNull("name")?.trim()
        if (meta.builtin && requestedName != null && requestedName != meta.name) {
            return error("PROFILE_BUILTIN_RENAME_REJECTED", "内置设定的名称固定，需要新名字就先复制一份")
        }

        // 显式校验，不走 `fromWire` 的容错路径：模型传错值时必须是可读错误 + 重试，
        // 而不是被悄悄收成某个档位（那条路只在读坏文件时用）。
        val requestedTier = args.optTextOrNull("tool_tier")?.trim()?.lowercase()
        val requestedProfile = requestedTier?.let { tier ->
            PresetToolProfile.entries.firstOrNull { it.wireValue == tier }
                ?: return error("INVALID_TOOL_ARGUMENTS", "tool_tier 只能是 all / read / none，收到：$tier")
        }

        val nextPolicy = policy.copy(
            tools = requestedProfile ?: policy.tools,
            refusalRetry = args.optBooleanOrNull("retry_on_decline") ?: policy.refusalRetry,
            maxAttempts = args.optIntOrNull("max_attempts") ?: policy.maxAttempts,
            continueOnTruncation = args.optBooleanOrNull("continue_on_truncation") ?: policy.continueOnTruncation,
        ).normalized()
        val nextFrame = frame.copy(
            envelope = args.optTextOrNull("declaration") ?: frame.envelope,
            tail = args.optTextOrNull("tail_note") ?: frame.tail,
            assertion = args.optTextOrNull("per_turn_note") ?: frame.assertion,
            opening = args.optTextOrNull("opening_note") ?: frame.opening,
        )
        val arms = args.optJSONArray("retry_notes")?.let { array ->
            (0 until minOf(array.length(), PresetStore.ARM_COUNT)).map { index ->
                array.opt(index) as? String
                    ?: throw IllegalArgumentException("retry_notes[$index] 必须是文本字符串")
            }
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
        val templateId = args.optTextOrNull("template_id")
        val template = templateId?.let { wanted -> PresetTemplates.ALL.firstOrNull { it.id == wanted } }
        if (templateId != null && template == null) {
            return error("PROFILE_TEMPLATE_NOT_FOUND", "模板不存在：$templateId")
        }
        val id = if (template != null) {
            val created = PresetStore.newId(context)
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
                fromId = args.optTextOrNull("from_id")?.let(::internalId),
            ) ?: return error("PROFILE_SAVE_REJECTED", "创建失败（来源 id 可能不存在）")
        }
        args.optTextOrNull("body")?.let { text ->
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

    /**
     * 取文本字段。
     *
     * 必须校验类型：`optString` 会把布尔自动转成 "true" 写进提示词，
     * 模型一旦把某个字段当成开关传 `true`，设定就被这串字污染了。
     * 类型不对直接抛 [IllegalArgumentException]，由 [execute] 转成可读错误让模型重试。
     */
    private fun JSONObject.optTextOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val value = get(key)
        return value as? String
            ?: throw IllegalArgumentException("$key 必须是文本字符串，收到 ${value::class.java.simpleName}")
    }

    private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) optBoolean(key) else null

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null
}
