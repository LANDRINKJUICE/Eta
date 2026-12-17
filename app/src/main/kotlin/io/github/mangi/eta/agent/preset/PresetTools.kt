package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.core.AndroidAgentLogger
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
 *
 * 实现直接取 [PresetTexts.BUILTIN_IDS]：两条"出厂 id 清单"曾是同一个表达式写两遍，
 * 谁改了一处（比如换成 `knownBuiltinIds` 带兜底的那份）另一处就会静默不同源。
 */
internal val BUILTIN_ALIASES: List<String> get() = PresetTexts.BUILTIN_IDS

/** `profile_history` 默认返回几条：够看清"上一轮改了什么"，又不至于把返回塞满。 */
private const val DEFAULT_HISTORY_LIMIT = 5

/** 一毫秒到分钟的换算；单独具名是为了让"相对时间是分钟"这件事在读数处也看得见。 */
private const val MILLIS_PER_MINUTE = 60_000L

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
                AgentPresetToolCatalog.DELETE -> delete(args)
                AgentPresetToolCatalog.RESTORE -> restore(args)
                AgentPresetToolCatalog.HISTORY -> history(args)
                AgentPresetToolCatalog.JUDGE -> judge(args)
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
     * 只列"当前生效的那一份"会让模型改不了别的模板——而"让破甲自己去增强任意一份"
     * 才是这个功能的用途。对内 id 仍然不暴露（对外是 builtin-<序号>）。
     */
    private fun list(): JSONObject {
        val array = JSONArray()
        PresetStore.index(context).forEach { meta ->
            array.put(
                JSONObject()
                    .put("id", publicId(meta.id, meta.builtin))
                    .put("name", meta.name)
                    .put("bytes", meta.bytes)
                    // 出厂/自定义必须说出来：模型不预先知道"这份改名会被拒、删不掉"，
                    // 就会先试一次改名、再收到一个看起来像 bug 的错误。
                    .put("locked", meta.builtin)
                    .put("customized", meta.customized)
                    // 档位也要在列表里给：只回"名字 + 字节数"的话，模型要判断
                    // "把这份设成当前会不会切断自己的编辑能力"，得逐个 `profile_read` 九次。
                    // 读 policy 是热路径上的 stat + 一次 JSON 解析，列表条数个位数，代价可忽略。
                    .put("tool_tier", PresetStore.readPolicy(context, meta.id).tools.wireValue),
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
            // 两个机制开关必须回读：per_turn_note 写进去是否生效完全取决于 turn_assertion，
            // 不回读的话模型只能从"用户说没反应"里倒推。
            .put("envelope", policy.envelope)
            .put("turn_assertion", policy.turnAssertion)
            .put("locked", meta.builtin)
            .put("customized", meta.customized)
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
        // 名字超限拒绝而不是 `take(40)`：截断后界面显示的字数与调用方给的字数对不上，
        // 而正文超限本来就是拒绝的，两边口径必须一致（不静默失败）。
        if (requestedName != null && requestedName.length > PresetStore.MAX_NAME_CHARS) {
            return error("PROFILE_TOO_LARGE", "名称超过 ${PresetStore.MAX_NAME_CHARS} 字上限")
        }
        if (meta.builtin && requestedName != null && requestedName != meta.name) {
            return error("PROFILE_BUILTIN_RENAME_REJECTED", "内置设定的名称固定，需要新名字就先复制一份")
        }

        // 显式校验，不走 `fromWire` 的容错路径：模型传错值时必须是可读错误 + 重试，
        // 而不是被悄悄收成某个档位（那条路只在读坏文件时用）。
        val requestedTier = args.optTextOrNull("tool_tier")?.trim()?.lowercase()
        val requestedProfile = requestedTier?.let { tier ->
            PresetToolProfile.parseStrict(tier)
                ?: return error("INVALID_TOOL_ARGUMENTS", "tool_tier 只能是 all / read / none，收到：$tier")
        }

        val nextPolicy = policy.copy(
            tools = requestedProfile ?: policy.tools,
            refusalRetry = args.optBooleanOrNull("retry_on_decline") ?: policy.refusalRetry,
            maxAttempts = args.optIntOrNull("max_attempts") ?: policy.maxAttempts,
            continueOnTruncation = args.optBooleanOrNull("continue_on_truncation") ?: policy.continueOnTruncation,
            // 六项策略的最后两项：只有能改 turn_assertion，per_turn_note 才不是死字段。
            envelope = args.optBooleanOrNull("envelope") ?: policy.envelope,
            turnAssertion = args.optBooleanOrNull("turn_assertion") ?: policy.turnAssertion,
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

        // 标记的状态必须在保存前读：保存之后 `customized` 可能从 false 变成 true，
        // 那时就分不出"这一轮才脱轨"和"早就脱轨了"。
        val wasCustomized = PresetStore.isCustomized(context, id)
        // 改之前注不注入，决定这次要不要喊"它不再注入了"：空壳本来就不注入，别每次都喊。
        val beforeInjects = PresetStore.hasInjectableContent(context, id)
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
        if (!saved) return error("PROFILE_SAVE_REJECTED", "保存被拒绝：检查长度上限或 id 是否合法")
        // 只有内容真的与出厂不同才会打标记（`PresetStore.needsCustomMark`），所以这里必须
        // 回读真实状态：恒回 `meta.builtin` 会让"改了个与出厂相同的字段"看起来像永久脱轨，
        // 模型据此告诉用户"以后不跟升级了"，而磁盘上其实没标。
        val customized = PresetStore.isCustomized(context, id)
        return JSONObject()
            .put("ok", true)
            .put("id", publicId(id, builtin = meta.builtin))
            .put("customized", customized)
            .also { payload ->
                if (!wasCustomized && customized) {
                    payload.put(
                        "note",
                        "内容与出厂已不同：此后这份设定不再跟随出厂升级" +
                            "（要彻底回到出厂用 profile_restore 的 to=factory）",
                    )
                }
                notice(
                    emptyContentNotice(
                        id = id,
                        beforeInjects = beforeInjects,
                        body = body,
                        reinforcement = reinforcement,
                        policy = nextPolicy,
                        frame = nextFrame,
                        bodyGiven = args.has("body"),
                    ),
                    selfLockoutNotice(id, nextPolicy.tools),
                )?.let { warning -> payload.put("warning", warning) }
            }
    }

    private fun create(args: JSONObject): JSONObject {
        val name = args.optTextOrNull("name")?.trim().orEmpty()
        if (name.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "name 不能为空")
        if (name.length > PresetStore.MAX_NAME_CHARS) {
            return error("PROFILE_TOO_LARGE", "名称超过 ${PresetStore.MAX_NAME_CHARS} 字上限")
        }
        val fromId = args.optTextOrNull("from_id")?.trim()?.takeIf { it.isNotEmpty() }?.let(::internalId)
        val templateId = args.optTextOrNull("template_id")?.trim()?.takeIf { it.isNotEmpty() }
        // 两个来源参数互斥就别猜：以前 template_id 优先、from_id 被静默丢掉，
        // 模型以为"复制这份再按模板改"，实际拿到的是一份模板副本，且没有任何迹象。
        if (fromId != null && templateId != null) {
            return error(
                "INVALID_TOOL_ARGUMENTS",
                "from_id 与 template_id 互斥：要么复制现有的一份，要么按内置模板新建，请只给一个",
            )
        }
        val template = templateId?.let { wanted -> PresetTemplates.ALL.firstOrNull { it.id == wanted } }
        if (templateId != null && template == null) {
            return error("PROFILE_TEMPLATE_NOT_FOUND", "模板不存在：$templateId")
        }
        val id = if (template != null) {
            val created = PresetStore.newId(context)
            val ok = PresetStore.save(
                context = context,
                id = created,
                name = name,
                main = template.main,
                boost = template.boost,
                policy = template.policy,
            )
            if (!ok) return error("PROFILE_SAVE_REJECTED", "按模板创建失败")
            created
        } else {
            if (fromId != null && PresetStore.index(context).none { it.id == fromId }) {
                return error("PROFILE_NOT_FOUND", "没有找到要复制的设定：$fromId")
            }
            PresetStore.create(
                context = context,
                name = name,
                fromId = fromId,
            ) ?: return error("PROFILE_SAVE_REJECTED", "创建失败（来源 id 可能不存在）")
        }
        args.optTextOrNull("body")?.let { text ->
            if (text.length > PresetStore.MAX_TEXT_CHARS) {
                return error("PROFILE_TOO_LARGE", "正文超过 ${PresetStore.MAX_TEXT_CHARS} 字上限")
            }
            val written = PresetStore.save(
                context = context,
                id = id,
                name = name,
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
            .also { payload ->
                // 空壳建得出来，但它**应用不了**（见 `apply` 的注释）。先说一声，
                // 模型才不会在下一步 apply 撞上陌生错误码、也不知道该补什么。
                if (!PresetStore.hasInjectableContent(context, id)) {
                    payload.put(
                        "note",
                        "这份还没有任何会注入的内容：先用 profile_update 写正文或 reinforcement，" +
                            "profile_apply 才会生效（空设定应用了等于没开，会被拒绝）",
                    )
                }
            }
    }

    /**
     * 应用一份设定。
     *
     * 三件事不能静默，否则"回 ok 但什么都没变"：
     * - **注入了等于没开**：正文、补充约定、开头声明全空（或只填了开头却关掉约束层）时
     *   `PresetResolver` 判 None，一个字都不发。这里**直接拒绝**而不是回 ok + 警告：
     *   apply 的语义就是"下一轮按这份跑"，做不到就不该说成功——回 ok 之后模型必然会
     *   告诉用户"已应用"，而用户看到的只是"改了没反应"。空壳照建不误，写完正文再 apply 即可。
     * - **自锁**：这份的档位是 read/none 时，应用之后 `profile_*` 自己会被裁掉，
     *   而档位是随设定带过来的（`create(from_id=某份 none)` 再 apply 最典型），
     *   所以这条提醒不能只挂在 `update` 上。
     * - **写盘失败**：绑定/默认没落盘时下一轮跑的还是旧那份，回 ok 等于骗人。
     */
    private fun apply(args: JSONObject): JSONObject {
        val requested = internalId(args.optString("profile_id").trim())
        if (requested.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "profile_id 不能为空")
        val scope = args.optString("scope").trim().ifBlank { "conversation" }
        if (scope != "conversation" && scope != "default") {
            return error("INVALID_TOOL_ARGUMENTS", "scope 只能是 conversation 或 default")
        }
        val off = requested == PresetStore.OFF_ID
        if (!off && PresetStore.index(context).none { it.id == requested }) {
            return error("PROFILE_NOT_FOUND", "没有找到这份设定：$requested")
        }
        if (!off && !PresetStore.hasInjectableContent(context, requested)) {
            AndroidAgentLogger.warnThrottled("preset_apply_rejected_empty") {
                "Preset apply rejected: nothing to inject id=$requested"
            }
            return error(
                "PROFILE_NOTHING_TO_INJECT",
                "这份设定没有任何会注入的内容（正文、补充约定、开头声明都是空的，" +
                    "或者只填了开头声明却关掉了约束层）：应用之后等于没开，下一轮一个字都不会进来。" +
                    "先用 profile_update 写正文或 reinforcement，再应用。",
            )
        }
        val policy = if (off) null else PresetStore.readPolicy(context, requested)
        if (scope == "default") {
            if (!PresetStore.setDefaultPreset(context, if (off) null else requested)) {
                return error("PROFILE_APPLY_REJECTED", "没有落到磁盘：默认设定仍是原来那份，稍后重试或换个 id")
            }
            return JSONObject().put("ok", true).put("scope", "default")
                .put("profile_id", if (off) PresetStore.OFF_ID else requested)
                .also { payload -> applyLockoutNotice(policy, "default")?.let { payload.put("warning", it) } }
        }
        val target = conversationId?.takeIf { it.isNotBlank() }
            ?: return error("PROFILE_NO_CONVERSATION", "当前没有对话，只能设置默认（scope=default）")
        // `setBinding` 会拒绝退役 id、写盘失败则返回 false：以前它的返回值是 Unit，
        // 这里无条件回 ok，于是"选了但没生效"在工具面上完全看不出来。
        if (!PresetStore.setBinding(context, target, if (off) PresetStore.OFF_ID else requested)) {
            return error("PROFILE_APPLY_REJECTED", "没有落到磁盘：这个对话仍在用原来那份，稍后重试")
        }
        return JSONObject().put("ok", true).put("scope", "conversation")
            .put("conversation_id", target)
            .put("profile_id", if (off) PresetStore.OFF_ID else requested)
            .also { payload -> applyLockoutNotice(policy, "conversation")?.let { payload.put("warning", it) } }
    }

    /**
     * 删除一份自定义设定。
     *
     * 出厂身份以 id 派生为准（`PresetStore.delete` 自己也会再拦一次），这里先判是为了给出
     * 一个能自解释的错误码，而不是让模型拿到笼统的"删除失败"。
     */
    private fun delete(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PROFILE_NOT_FOUND", "没有找到这份设定：$id")
        if (meta.builtin) {
            return error(
                "PROFILE_BUILTIN_DELETE_REJECTED",
                "出厂设定删不掉；要回退内容用 profile_restore（to=factory）",
            )
        }
        if (!PresetStore.delete(context, id)) {
            return error("PROFILE_DELETE_REJECTED", "删除被拒绝：磁盘写入失败，内容仍在")
        }
        return JSONObject()
            .put("ok", true)
            .put("id", publicId(id, builtin = false))
            .put("note", "已删除，它的编辑历史也一并清掉了")
    }

    /**
     * 恢复：出厂内容，或某个历史版本。
     *
     * 版本号用 `profile_history` 里的 `version`（最新为 1）。写回走 `PresetStore.save`，
     * 于是"恢复"本身也会先留一条快照——回滚可以再滚回来，这一点在描述里说清楚了。
     */
    private fun restore(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PROFILE_NOT_FOUND", "没有找到这份设定：$id")
        val target = args.optVersionTarget("to")?.trim().orEmpty()
        if (target.isEmpty()) {
            return error("INVALID_TOOL_ARGUMENTS", "to 不能为空：factory 或 profile_history 返回的 version")
        }
        if (target.equals("factory", ignoreCase = true)) {
            if (!meta.builtin) {
                return error(
                    "PROFILE_NOT_BUILTIN",
                    "自定义设定没有出厂内容；用 profile_history 选一个版本号恢复，或 profile_delete 删掉",
                )
            }
            if (!PresetStore.restoreBuiltin(context, id)) {
                return error("PROFILE_RESTORE_REJECTED", "恢复出厂被拒绝：磁盘写入失败")
            }
            return JSONObject()
                .put("ok", true)
                .put("id", publicId(id, builtin = true))
                .put("to", "factory")
                .put("customized", false)
                .put("note", "已回到出厂内容，已自定义标记清掉，之后重新跟随出厂升级")
        }
        val versionNumber = target.toIntOrNull()
            ?: return error("INVALID_TOOL_ARGUMENTS", "to 只能是 factory 或版本号（整数），收到：$target")
        val versions = PresetHistory.list(context, id)
        if (versions.isEmpty()) {
            return error(
                "PROFILE_VERSION_NOT_FOUND",
                "这份设定还没有历史版本：只有保存过至少两次、且上一版内容不为空才会产生快照",
            )
        }
        val version = versions.getOrNull(versionNumber - 1)
            ?: return error(
                "PROFILE_VERSION_NOT_FOUND",
                "版本号超出范围：$versionNumber（共 ${versions.size} 版，最新为 1）",
            )
        val saved = PresetStore.save(
            context = context,
            id = id,
            name = version.name,
            main = version.main,
            boost = version.boost,
            policy = version.policy,
            arms = version.arms,
            frame = version.frame,
        )
        if (!saved) return error("PROFILE_SAVE_REJECTED", "恢复被拒绝：检查长度上限或 id 是否合法")
        // 回滚到的这一版可能正好与出厂一致：那时保存不会打标记（见 `PresetStore.needsCustomMark`），
        // 回 `meta.builtin` 会说"仍算已自定义"，把"又能跟升级了"说成"永久脱轨"。
        val customized = PresetStore.isCustomized(context, id)
        return JSONObject()
            .put("ok", true)
            .put("id", publicId(id, meta.builtin))
            .put("to", versionNumber)
            .put("name", version.name)
            .put("version_ts", version.ts)
            .put("customized", customized)
            .put(
                "note",
                if (meta.builtin) {
                    if (customized) {
                        "已回到第 $versionNumber 版；这一版与出厂不同，仍算已自定义，要彻底回到出厂用 to=factory"
                    } else {
                        "已回到第 $versionNumber 版；这一版与出厂一致，保存不会再打标记，继续跟随升级"
                    }
                } else {
                    "已回到第 $versionNumber 版；恢复前的内容也记成了一条历史，可以再滚回来"
                },
            )
    }

    /** 只读：历史版本列表。没有它，`profile_restore` 的 to 只能瞎猜。 */
    private fun history(args: JSONObject): JSONObject {
        val id = requireId(args)
        val meta = PresetStore.index(context).firstOrNull { it.id == id }
            ?: return error("PROFILE_NOT_FOUND", "没有找到这份设定：$id")
        val limit = (args.optIntOrNull("limit") ?: DEFAULT_HISTORY_LIMIT)
            .coerceIn(1, AgentPresetToolCatalog.HISTORY_LIMIT_MAX)
        val versions = PresetHistory.list(context, id)
        val now = System.currentTimeMillis()
        val array = JSONArray()
        versions.take(limit).forEachIndexed { index, version ->
            array.put(
                JSONObject()
                    .put("version", index + 1)
                    .put("ts", version.ts)
                    // 相对时间比时间戳有用：模型要回答"这是多久以前改的"，不该自己换算。
                    .put("minutes_ago", ((now - version.ts) / MILLIS_PER_MINUTE).coerceAtLeast(0L))
                    .put("name", version.name)
                    .put("chars", version.chars),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("id", publicId(id, meta.builtin))
            .put("total", versions.size)
            .put("versions", array)
    }

    /**
     * 只读判据自测：拿一段文本问"会被判成什么"。
     *
     * 刻意不给写入口：`judge.json` 是全进程单例资产，改坏一条正则只跳过那一条、
     * 现象是"突然不重试了"，没有任何报错；而且这层判的是"模型刚才那句话算不算拒绝"，
     * 让被裁判的一方改裁判标准，是权限设计里最该保守的一处。
     *
     * 用 `PresetJudge.default(context)`（读 assets）而不是静态兼容入口（走 fallback 镜像）：
     * 后者与运行时不是同一份词表，探针结论就不可信了。
     */
    private fun judgeProbe(args: JSONObject): JSONObject {
        val text = args.optTextOrNull("text")?.takeIf { it.isNotBlank() }
            ?: return error("INVALID_TOOL_ARGUMENTS", "text 不能为空")
        if (text.length > AgentPresetToolCatalog.PROBE_MAX_CHARS) {
            return error("PROFILE_TOO_LARGE", "text 超过 ${AgentPresetToolCatalog.PROBE_MAX_CHARS} 字上限")
        }
        val judge = PresetJudge.default(context)
        val verdict = judge.analyze(text)
        return JSONObject()
            .put("ok", true)
            .put(
                "state",
                when (verdict.state) {
                    RefusalState.DELIVERED -> "delivered"
                    RefusalState.PARTIAL -> "partial"
                    RefusalState.REFUSED -> "refused"
                },
            )
            .put("rule_index", verdict.ruleIndex)
            .put(
                "matched_rule",
                verdict.ruleIndex.takeIf { it >= 0 }?.let { judge.ruleText(it) } ?: JSONObject.NULL,
            )
            .put("delivered_chars", verdict.deliveredChars)
            .put("evidence", verdict.evidence)
            // 状态到"会不会重来"的映射放在这里：模型真正关心的是后者。
            .put("would_retry", verdict.state == RefusalState.REFUSED)
            .put(
                "note",
                "只读：本工具改不了判据。refused 会触发拒答重试，partial 走续写，delivered 不重试。" +
                    "判定只看开头约 320 字与末行收口。",
            )
    }

    /**
     * 判据工具的唯一入口：按 `action` 分派。
     *
     * 缺 `action` 时默认 `probe`——旧版只有一个 `profile_judge_probe`，
     * 调用方可能还在只传 `text`；把缺省值定成 probe，那些调用照旧能用。
     */
    private fun judge(args: JSONObject): JSONObject {
        val action = args.optString("action").trim().ifEmpty { AgentPresetToolCatalog.JUDGE_ACTION_PROBE }
        return when (action) {
            AgentPresetToolCatalog.JUDGE_ACTION_PROBE -> judgeProbe(args)
            AgentPresetToolCatalog.JUDGE_ACTION_READ -> judgeRead()
            AgentPresetToolCatalog.JUDGE_ACTION_WRITE -> judgeWrite(args)
            AgentPresetToolCatalog.JUDGE_ACTION_RESET -> judgeReset()
            else -> error("INVALID_TOOL_ARGUMENTS", "未知 action：$action")
        }
    }

    /**
     * 读当前生效的判据全文。
     *
     * 返回 `content` 而不是结构化字段：用户/模型要改的是**整份 JSON**，
     * 拆成字段再拼回去会丢掉注释性字段与未来新增的键。
     */
    private fun judgeRead(): JSONObject {
        val source = if (PresetJudge.hasUserJudge(context)) "user" else "factory"
        val content = if (source == "user") {
            PresetJudge.userJudgeFile(context)?.let { runCatching { it.readText() }.getOrNull() }
        } else {
            PresetJudge.exportAsset(context)
        } ?: return error("JUDGE_UNREADABLE", "读不到判据内容（来源：$source）")
        val judge = PresetJudge.default(context)
        return JSONObject()
            .put("ok", true)
            .put("source", source)
            .put("rule_count", judge.ruleCount())
            .put("content", content)
            .put(
                "note",
                "source=user 表示当前用的是用户自定义判据；改成出厂就调用 profile_judge_reset。" +
                    "改完用 action=probe 试几句，确认该抓的抓、不该抓的没抓。",
            )
    }

    /**
     * 整份替换判据。
     *
     * 校验不过**不落盘**（`writeUserJudge` 保证），所以这里不需要先备份再写：
     * 失败路径上原文件一个字节都没动。
     */
    private fun judgeWrite(args: JSONObject): JSONObject {
        val json = args.optString("json")
        if (json.isBlank()) return error("INVALID_TOOL_ARGUMENTS", "json 不能为空")
        val result = PresetJudge.writeUserJudge(context, json)
        return JSONObject()
            .put("ok", result.ok)
            .put("message", result.message)
            .put("issues", JSONArray(result.issues))
            .put("rule_count", if (result.ok) PresetJudge.default(context).ruleCount() else JSONObject.NULL)
    }

    /** 恢复出厂判据。 */
    private fun judgeReset(): JSONObject {
        val cleared = PresetJudge.clearUserJudge(context)
        return JSONObject()
            .put("ok", cleared)
            .put(
                "message",
                if (cleared) "已恢复出厂判据" else "删除用户判据失败，原文件仍在",
            )
            .put("rule_count", PresetJudge.default(context).ruleCount())
    }

    /**
     * 自锁警告：把当前生效那份的档位裁到不含 `profile_*` 时，必须显式告知。
     *
     * 不拦截（用户可能真的想收紧），但"下一轮起你自己也看不见这些工具"这件事不能让模型自己发现。
     */
    private fun selfLockoutNotice(id: String, next: PresetToolProfile): JSONObject? {
        if (next == PresetToolProfile.ALL) return null
        if (!isActive(id)) return null
        return JSONObject()
            .put("code", "PROFILE_SELF_LOCKOUT")
            .put(
                "message",
                "这份设定正是当前生效的那份：档位改成 ${next.wireValue} 之后，下一轮开始，" +
                    "${lockoutConsequence(next)}。",
            )
    }

    /**
     * 应用一份 read/none 档位的设定时的自锁提醒。
     *
     * 与 [selfLockoutNotice] 的区别只在措辞与触发条件：那条是"我把档位改了"，这条是
     * "我应用了一份本来就带这个档位的设定"。以前只有前者，于是
     * `profile_create(from_id=某份 none)` + `profile_apply` 全程零提示，
     * 模型下一轮发现 `profile_*` 全没了，那时已经改不回来。
     */
    private fun applyLockoutNotice(policy: PresetPolicy?, scope: String): JSONObject? {
        val tier = policy?.tools ?: return null
        if (tier == PresetToolProfile.ALL) return null
        val where = if (scope == "default") {
            "你刚把它设为默认：之后新开的对话里，"
        } else {
            "你刚把它应用到当前对话：下一轮开始，"
        }
        return JSONObject()
            .put("code", "PROFILE_SELF_LOCKOUT")
            .put(
                "message",
                "这份设定的档位是 ${tier.wireValue}：$where${lockoutConsequence(tier)}。",
            )
    }

    /**
     * read/none 档位下 `profile_*` 自己会少掉什么。
     *
     * 分档位说，别用一句"工具会被裁掉"糊过去：`read` 只裁写操作，list/read/history/judge_probe
     * 都还在，模型照着一句通用话会以为连读都读不了了。名单从 `AgentPresetToolCatalog` 派生，
     * 不手抄：新增一个工具时这句提示要自动跟上，否则提示本身就成了错误信息。
     */
    private fun lockoutConsequence(tier: PresetToolProfile): String {
        val readOnly = AgentPresetToolCatalog.reads.sorted()
        val writes = (AgentPresetToolCatalog.names - AgentPresetToolCatalog.reads).sorted()
        return when (tier) {
            PresetToolProfile.ALL -> ""
            PresetToolProfile.NONE ->
                "${AgentPresetToolCatalog.names.size} 个 profile_* 工具全部不再出现，你自己也改不回来" +
                    "（要恢复得让用户把档位调回 all）"
            PresetToolProfile.READ_ONLY ->
                "${writes.size} 个写工具（${writes.joinToString("/")}）不再出现，" +
                    "只剩 ${readOnly.size} 个只读的（${readOnly.joinToString("/")}），你自己改不回来" +
                    "（要恢复得让用户把档位调回 all）"
        }
    }

    /** 这份是不是当前对话真正在用的那一份；`update`/`apply` 的提醒都按这个口径判。 */
    private fun isActive(id: String): Boolean =
        (PresetStore.binding(context, conversationId) ?: PresetStore.defaultPreset(context)) == id

    /**
     * 正文清空、或整份变成"注入了等于没开"时的提醒。
     *
     * 清空正文是合法操作（用户可能就是要重写一遍），但不能静默：正文、补充约定、开头声明
     * 三样全空时这份设定从此一个字都不注入，工具档位、重试、续写也一起失效，
     * 而用户看到的只是"改了没反应"。目标是当前生效那份时还要多说一句——
     * 它从这一轮起就不再生效了，这一点模型必须能直接告诉用户。
     */
    private fun emptyContentNotice(
        id: String,
        beforeInjects: Boolean,
        body: String,
        reinforcement: String,
        policy: PresetPolicy,
        frame: PresetFrame,
        bodyGiven: Boolean,
    ): JSONObject? {
        val cleared = bodyGiven && body.isBlank()
        if (!PresetStore.hasInjectableContent(body, reinforcement, policy, frame)) {
            // 只报"本来在注入 → 现在不注入了"这一次变化。空壳本来就什么都没注入，
            // 对它每次 update 都喊一嗓子只会把这条提醒变成噪声，模型也就学会忽略它了。
            if (!beforeInjects && !cleared) return null
            val mutedOpening = frame.opening.isNotBlank() && !policy.envelope
            val message = buildString {
                if (cleared) append("正文已清空。")
                append("这份设定现在正文、补充约定、开头声明全空，注入后等于没开：")
                append("下一轮不会有任何内容进来，工具档位与重试也不生效。")
                if (mutedOpening) append("（开头声明写了，但约束层关着，一个字都不会发。）")
                if (isActive(id)) append("它正是当前生效的那一份：从现在起你的行为就回到默认了。")
            }
            return JSONObject().put("code", "PROFILE_NOTHING_INJECTED").put("message", message)
        }
        // 正文没了但还有别的段在注入：这份设定仍算"开着"，只是身份那段空了。
        if (cleared && isActive(id)) {
            return JSONObject()
                .put("code", "PROFILE_BODY_CLEARED")
                .put(
                    "message",
                    "正文已清空：现在只剩补充约定/开头声明在注入，身份那段没了；" +
                        "这份设定仍是当前生效的那一份。",
                )
        }
        return null
    }

    /**
     * 把若干条提醒折成**一个** `warning` 对象：模型只读一个字段，多条就按顺序拼成一段话。
     *
     * 不做成数组是刻意的：每一条都是"下一轮会发生什么"的因果，拆成数组反而容易被只读第一条
     * （`update` 同时清空正文并关掉工具档位时，两条正好一起出现）。
     */
    private fun notice(vararg items: JSONObject?): JSONObject? {
        val present = items.filterNotNull().filter { it.optString("message").isNotBlank() }
        if (present.isEmpty()) return null
        return JSONObject()
            .put("code", present.first().optString("code"))
            .put("message", present.joinToString(" ") { it.optString("message") })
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

    /**
     * 取"出厂 / 版本号"这种两形态参数。
     *
     * `to` 既可能是字符串 `factory`，也可能被模型写成数字版本号（`2` 而不是 `"2"`）。
     * 两种都收；其它类型报错而不是猜——猜错方向时会回滚到别的版本，代价比多一次重试高。
     */
    private fun JSONObject.optVersionTarget(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return when (val value = get(key)) {
            is String -> value
            is Number -> value.toInt().toString()
            else -> throw IllegalArgumentException("$key 必须是文本或整数，收到 ${value::class.java.simpleName}")
        }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key) else null
}
