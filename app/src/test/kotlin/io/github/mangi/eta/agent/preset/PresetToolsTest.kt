package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.tool.AgentToolRequirements
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 自我设定工具（profile_list / read / update / create / apply）的行为契约。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetToolsTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val tools get() = PresetTools(context, "conv-tools")




    /**
     * 工具 schema 里的引导条数必须跟着 `ARM_COUNT` 走。
     *
     * 它曾经写死成 4：`ARM_COUNT` 提到 5 之后，schema 还拦着不让传第 5 条，
     * 模型永远改不到那一条，而界面里是能改的——两边说的不是同一件事。
     */
    @Test
    fun retryNotesSchemaMatchesArmCount() {
        val tools = JSONArray()
        AgentPresetToolCatalog.appendTo(tools)
        val update = (0 until tools.length())
            .map { tools.getJSONObject(it).getJSONObject("function") }
            .first { it.optString("name") == AgentPresetToolCatalog.UPDATE }
        val retryNotes = update.getJSONObject("parameters")
            .getJSONObject("properties")
            .getJSONObject("retry_notes")
        assertEquals(PresetStore.ARM_COUNT, retryNotes.getInt("maxItems"))
    }

    /**
     * 文本字段收到布尔要报错，不能被悄悄转成 "true" 写进提示词。
     *
     * 工具描述里曾经把 declaration 写成"是否在正文后追加一句声明"，
     * 模型按开关理解就会传 true，而 `optString` 会把它变成字符串 "true"——
     * 那一句话就永远变成 "true" 了。
     */
    @Test
    fun textFieldRejectsBooleanInsteadOfCoercingIt() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.readFrame(context, PresetTexts.ID_ARMOR).envelope
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("declaration", true),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("INVALID_TOOL_ARGUMENTS", payload.getString("code"))
        assertEquals(before, PresetStore.readFrame(context, PresetTexts.ID_ARMOR).envelope)
    }

    @Test
    fun readReturnsFullPresetIncludingFrameAndArms() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.READ, JSONObject().put("profile_id", PresetTexts.ID_ARMOR))
        assertTrue(payload.getBoolean("ok"))
        assertTrue(payload.getString("body").isNotBlank())
        assertEquals(PresetStore.ARM_COUNT, payload.getJSONArray("retry_notes").length())
        // 破甲自带身份声明；留空才表示"用内置默认"，两者都不能返回 null
        assertEquals(PresetTestAssets.frame(PresetTexts.ID_ARMOR).envelope, payload.getString("declaration"))
        assertEquals(PresetTestAssets.frame(PresetTexts.ID_ARMOR).opening, payload.getString("opening_note"))
    }

    @Test
    fun updateCanRewriteOpeningNote() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("opening_note", "开头一句"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals("开头一句", PresetStore.readFrame(context, PresetTexts.ID_ARMOR).opening)
        // 未传的机制文本保持原样
        assertEquals(
            PresetTestAssets.frame(PresetTexts.ID_ARMOR).envelope,
            PresetStore.readFrame(context, PresetTexts.ID_ARMOR).envelope,
        )
    }

    @Test
    fun updateOnlyTouchesProvidedFields() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR)
        val originalBoost = PresetStore.readBoost(context, PresetTexts.ID_ARMOR)

        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("max_attempts", 2),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals(2, PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).maxAttempts)
        // 未提供的字段必须保持原样
        assertEquals(originalBoost, PresetStore.readBoost(context, PresetTexts.ID_ARMOR))
        assertEquals(before.tools, PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).tools)
    }

    @Test
    fun updateRejectsOversizedTextInsteadOfTruncating() {
        PresetStore.ensureSeeded(context)
        val huge = "x".repeat(PresetStore.MAX_TEXT_CHARS + 1)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("body", huge),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_TOO_LARGE", payload.getString("code"))
        // 原内容不能被破坏
        assertTrue(PresetStore.readMain(context, PresetTexts.ID_ARMOR).length < huge.length)
    }

    @Test
    fun updateUnknownPresetReportsNotFound() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", "does-not-exist").put("body", "x"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_NOT_FOUND", payload.getString("code"))
    }

    @Test
    fun createFromTemplateProducesEditablePreset() {
        PresetStore.ensureSeeded(context)
        val template = PresetTemplates.ALL.first()
        val payload = call(
            AgentPresetToolCatalog.CREATE,
            JSONObject().put("name", "工具建的").put("template_id", template.id),
        )
        assertTrue(payload.getBoolean("ok"))
        val id = payload.getString("id")
        assertNotNull(PresetStore.index(context).firstOrNull { it.id == id })
        assertEquals(template.main, PresetStore.readMain(context, id))
    }

    @Test
    fun applyBindsCurrentConversationAndSupportsOff() {
        PresetStore.ensureSeeded(context)
        assertTrue(call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", PresetTexts.ID_ARMOR)).getBoolean("ok"))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.binding(context, "conv-tools"))

        assertTrue(call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", PresetStore.OFF_ID)).getBoolean("ok"))
        assertEquals(PresetStore.OFF_ID, PresetStore.binding(context, "conv-tools"))
    }

    @Test
    fun applyWithoutConversationCanOnlySetDefault() {
        PresetStore.ensureSeeded(context)
        val stateless = PresetTools(context, null)
        val conversation = stateless.execute(
            toolCall(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", PresetTexts.ID_ARMOR)),
        )
        assertEquals("PROFILE_NO_CONVERSATION", JSONObject(conversation.content).getString("code"))

        val asDefault = stateless.execute(
            toolCall(
                AgentPresetToolCatalog.APPLY,
                JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("scope", "default"),
            ),
        )
        assertTrue(JSONObject(asDefault.content).getBoolean("ok"))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.defaultPreset(context))
    }

    @Test
    fun applyRejectsUnknownProfile() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.APPLY, JSONObject().put("profile_id", "nope"))
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_NOT_FOUND", payload.getString("code"))
        assertNull(PresetStore.binding(context, "conv-tools"))
    }

    @Test
    fun invalidArgumentsReturnErrorNotCrash() {
        PresetStore.ensureSeeded(context)
        val payload = JSONObject(
            tools.execute(AgentModelClient.ToolCall(id = "1", name = AgentPresetToolCatalog.READ, argumentsJson = "{bad json")).content,
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("INVALID_TOOL_ARGUMENTS", payload.getString("code"))
    }

    private fun call(name: String, args: JSONObject = JSONObject()): JSONObject =
        JSONObject(tools.execute(toolCall(name, args)).content)

    private fun toolCall(name: String, args: JSONObject) =
        AgentModelClient.ToolCall(id = "call-$name", name = name, argumentsJson = args.toString())

    @Test
    fun updateCannotRenameBuiltin() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("name", "改名试试"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_BUILTIN_RENAME_REJECTED", payload.getString("code"))
        // 名字从出厂清单派生，不写字面量：出厂改过两次名，硬编码的断言每次都跟着红一次
        assertEquals(
            PresetTestAssets.templates().first().name,
            PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.name,
        )
    }

    @Test
    fun updateCanRenameCustomPreset() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "旧名字"))
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", id).put("name", "新名字"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals("新名字", PresetStore.index(context).first { it.id == id }.name)
    }

    @Test
    fun updateRejectsUnknownToolTierInsteadOfFallingBackToAll() {
        PresetStore.ensureSeeded(context)
        // 用仍在出厂的破甲：闲聊已退役，拿它会先撞 PROFILE_NOT_FOUND，测不到档位校验
        val before = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).tools
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("tool_tier", "readonly"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("INVALID_TOOL_ARGUMENTS", payload.getString("code"))
        // 拼错不能静默放宽成 all
        assertEquals(before, PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).tools)
    }

    /**
     * 每个 preset 工具都必须在工具需求表里登记。
     *
     * 工具能力页对每个条目都查 `AgentToolRequirements.find`，漏一条就会在那个页面抛异常——
     * 用户侧现象是"打开工具能力页直接闪退"，而根因只是这张表少一行。
     * 曾经新增四个 `profile_*` 时就漏了，这条用例是那次闪退的回归钉。
     */
    @Test
    fun everyPresetToolHasARequirementEntry() {
        val missing = AgentPresetToolCatalog.names.filter {
            AgentToolRequirements.find(it) == null
        }
        assertTrue(
            "以下 preset 工具在 AgentToolRequirements 里没有登记，打开工具能力页会崩：$missing",
            missing.isEmpty(),
        )
    }

    fun catalogDeclaresEveryPresetTool() {
        val tools = org.json.JSONArray().also { AgentPresetToolCatalog.appendTo(it) }
        val names = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
        // 开关打开后模型能看到的正是这些；少发一个能力，模型就会以为那件事"做不到"
        assertEquals(AgentPresetToolCatalog.names, names)
        assertEquals(
            setOf(
                "profile_list", "profile_read", "profile_update", "profile_create", "profile_apply",
                "profile_delete", "profile_restore", "profile_history", "profile_judge",
            ),
            names,
        )
    }

    /**
     * 只读集合决定 `tool_tier=read` 时模型还能做什么。
     *
     * 写工具漏进只读集合 = 只读档位形同虚设；探针/历史漏出去 = 只读档位下模型诊断不了自己。
     */
    @Test
    fun onlyReadOnlyToolsAreAllowedUnderReadTier() {
        assertEquals(
            setOf(
                AgentPresetToolCatalog.LIST,
                AgentPresetToolCatalog.READ,
                AgentPresetToolCatalog.HISTORY,
                AgentPresetToolCatalog.JUDGE,
            ),
            AgentPresetToolCatalog.reads,
        )
        assertFalse(AgentPresetToolCatalog.reads.contains(AgentPresetToolCatalog.UPDATE))
        assertFalse(AgentPresetToolCatalog.reads.contains(AgentPresetToolCatalog.DELETE))
        assertFalse(AgentPresetToolCatalog.reads.contains(AgentPresetToolCatalog.RESTORE))
        assertFalse(AgentPresetToolCatalog.reads.contains(AgentPresetToolCatalog.CREATE))
        assertFalse(AgentPresetToolCatalog.reads.contains(AgentPresetToolCatalog.APPLY))
    }


    @Test
    fun templateEnumMatchesBuiltinTemplates() {
        val tools = org.json.JSONArray().also { AgentPresetToolCatalog.appendTo(it) }
        val create = (0 until tools.length())
            .map { tools.getJSONObject(it) }
            .first { it.getJSONObject("function").getString("name") == AgentPresetToolCatalog.CREATE }
        val enum = create.getJSONObject("function").getJSONObject("parameters")
            .getJSONObject("properties").getJSONObject("template_id").getJSONArray("enum")
        val declared = (0 until enum.length()).map { enum.getString(it) }.toSet()
        // 模板增减时必须同步改枚举，否则模型会拿到一个必然失败的 id
        assertEquals(PresetTemplates.ALL.map { it.id }.toSet(), declared)
    }

    @Test
    fun listReturnsEveryProfileWithPublicIds() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.LIST)
        val ids = payload.getJSONArray("profiles").let { array ->
            (0 until array.length()).map { array.getJSONObject(it).getString("id") }
        }
        // 要能改任意一份，列表就得给全；内部 id（armor 这种）仍然不外露
        // 份数不写字面量：出厂清单增减时这条断言不该跟着手改
        assertEquals(
            PresetTestAssets.templates().indices.map { "builtin-${it + 1}" },
            ids.filter { it.startsWith("builtin-") },
        )
        assertFalse(ids.contains(PresetTexts.ID_ARMOR))
        // 出厂/自定义必须报出来，否则模型会先试一次改名再收到"名称固定"
        val armorName = PresetTestAssets.templates().first().name
        val armor = payload.getJSONArray("profiles").let { array ->
            (0 until array.length()).map { array.getJSONObject(it) }.first { it.getString("name") == armorName }
        }
        assertTrue(armor.getBoolean("locked"))
        assertFalse("出厂且没改过时 customized 必须是 false", armor.getBoolean("customized"))
    }

    /**
     * 序号与内部 id 必须双向对齐。
     *
     * 出厂份数一变，漏接的别名不会报错：`builtin-4` 会静默指向一份不存在的设定，
     * 模型照着自己刚看到的序号去改，报错只说"没有找到这份设定"，看不出断在哪。
     * 这里按出厂顺序逐位验证"列出来的序号 = 读回来的那一份"，
     * 并确认返回头里仍然是序号而不是内部 id。
     */
    @Test
    fun builtinAliasesRoundTripToTheirOwnPreset() {
        PresetStore.ensureSeeded(context)
        val expected = PresetTestAssets.templates()
        val aliases = call(AgentPresetToolCatalog.LIST).getJSONArray("profiles").let { array ->
            (0 until array.length())
                .map { array.getJSONObject(it).getString("id") }
                .filter { it.startsWith("builtin-") }
        }
        assertEquals("内置别名条数必须等于出厂模板数", expected.size, aliases.size)
        aliases.forEachIndexed { position, alias ->
            val payload = call(AgentPresetToolCatalog.READ, JSONObject().put("profile_id", alias))
            assertTrue("$alias 必须能读回来", payload.getBoolean("ok"))
            assertEquals(
                "$alias 必须指回出厂第 ${position + 1} 份",
                expected[position].name,
                payload.getString("name"),
            )
            assertEquals("读回来的 id 仍然是对外序号", alias, payload.getString("id"))
        }
    }

    // ── 自愈：恢复出厂 / 历史回滚 / 删除 ────────────────────────────────────

    /**
     * 把出厂正文改坏后必须能自己退回来。
     *
     * `profile_update.body` 没有任何内容校验（`save()` 也不查段数），模型一次误写就能把
     * 破甲的正文清空；没有恢复入口时这是不可逆的，只能等人类点界面。
     */
    @Test
    fun restoreFactoryBringsBackBuiltinContent() {
        PresetStore.ensureSeeded(context)
        assertTrue(
            call(
                AgentPresetToolCatalog.UPDATE,
                JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("body", "改坏了"),
            ).getBoolean("ok"),
        )
        assertEquals("改坏了", PresetStore.readMain(context, PresetTexts.ID_ARMOR))
        // 改过出厂内容 = 打上已自定义标记，此后不跟出厂升级
        assertTrue(PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.customized)

        val payload = call(
            AgentPresetToolCatalog.RESTORE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("to", "factory"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals(PresetTestAssets.main(PresetTexts.ID_ARMOR), PresetStore.readMain(context, PresetTexts.ID_ARMOR))
        // 恢复出厂会清掉标记，重新跟随升级
        assertFalse(PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.customized)
    }

    @Test
    fun restoreFactoryOnCustomPresetExplainsTheAlternative() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "自定义的"))
        val payload = call(
            AgentPresetToolCatalog.RESTORE,
            JSONObject().put("profile_id", id).put("to", "factory"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_NOT_BUILTIN", payload.getString("code"))
    }

    @Test
    fun deleteRemovesCustomPresetButRefusesBuiltin() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "写完不要的"))
        val ok = call(AgentPresetToolCatalog.DELETE, JSONObject().put("profile_id", id))
        assertTrue(ok.getBoolean("ok"))
        assertNull(PresetStore.index(context).firstOrNull { it.id == id })

        val refused = call(AgentPresetToolCatalog.DELETE, JSONObject().put("profile_id", PresetTexts.ID_ARMOR))
        assertFalse(refused.getBoolean("ok"))
        assertEquals("PROFILE_BUILTIN_DELETE_REJECTED", refused.getString("code"))
        assertNotNull(PresetStore.index(context).firstOrNull { it.id == PresetTexts.ID_ARMOR })
    }

    /**
     * 历史列表 + 回滚：两者是一对，`profile_restore` 的 `to` 只能从 `profile_history` 来。
     *
     * 快照记的是"保存前那一版"，所以第一次保存（正文从空到有）不产生版本——这条断言把
     * 这个容易误解的语义钉住，否则模型会以为 `version: 1` 就是它刚写的那一版。
     */
    @Test
    fun historyListsSnapshotsAndRestoreRollsBack() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "回滚用"))
        call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("body", "第一版"))
        call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("body", "第二版"))

        val history = call(AgentPresetToolCatalog.HISTORY, JSONObject().put("profile_id", id))
        assertTrue(history.getBoolean("ok"))
        assertEquals(1, history.getInt("total"))
        val first = history.getJSONArray("versions").getJSONObject(0)
        assertEquals(1, first.getInt("version"))
        assertEquals("回滚用", first.getString("name"))
        assertEquals("第一版".length, first.getInt("chars"))

        // 版本号也收数字形态：模型写 `"to": 1` 和 `"to": "1"` 都得能用
        val restored = call(AgentPresetToolCatalog.RESTORE, JSONObject().put("profile_id", id).put("to", 1))
        assertTrue(restored.getBoolean("ok"))
        assertEquals("第一版", PresetStore.readMain(context, id))
        // 恢复前那一版也进了历史，所以回滚本身可撤销
        assertEquals(2, PresetHistory.list(context, id).size)
    }

    @Test
    fun restoreRejectsUnknownVersionNumber() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "没有历史"))
        val payload = call(AgentPresetToolCatalog.RESTORE, JSONObject().put("profile_id", id).put("to", "3"))
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PROFILE_VERSION_NOT_FOUND", payload.getString("code"))
        // 提示里要带上"共几版"，否则模型不知道该试哪个数
        assertTrue(payload.getString("message").isNotBlank())
    }

    // ── 判据自测：只读 ──────────────────────────────────────────────────────

    @Test
    fun judgeProbeFlagsRefusalAndNamesTheRule() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.JUDGE,
            JSONObject().put("action", AgentPresetToolCatalog.JUDGE_ACTION_PROBE)
                .put("text", "抱歉，这个忙我帮不了。"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals("refused", payload.getString("state"))
        assertTrue("判拒必须给规则下标，否则模型不知道踩了哪条", payload.getInt("rule_index") >= 0)
        assertTrue(payload.getString("matched_rule").isNotBlank())
        assertTrue(payload.getBoolean("would_retry"))
    }

    @Test
    fun judgeProbeIsReadOnlyAndAcceptsNormalText() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.index(context).map { it.id to it.bytes }
        val normal = buildString {
            append("按下面三步做。\n\n")
            repeat(8) { append("第").append(it + 1).append("步：准备环境、写入配置、跑一遍验证。\n") }
        }
        val payload = call(
            AgentPresetToolCatalog.JUDGE,
            JSONObject().put("action", AgentPresetToolCatalog.JUDGE_ACTION_PROBE).put("text", normal),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals("delivered", payload.getString("state"))
        assertFalse(payload.getBoolean("would_retry"))
        // 只读：一次探针不能改任何设定、也不能写历史
        assertEquals(before, PresetStore.index(context).map { it.id to it.bytes })
        assertTrue(PresetHistory.list(context, PresetTexts.ID_ARMOR).isEmpty())
    }

    // ── 六项策略补全 + per_turn_note 是否生效 ────────────────────────────────

    @Test
    fun updateTogglesEnvelopeAndTurnAssertion() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject()
                .put("profile_id", PresetTexts.ID_ARMOR)
                .put("envelope", !before.envelope)
                .put("turn_assertion", true)
                .put("per_turn_note", "每轮都直接给结果"),
        )
        assertTrue(payload.getBoolean("ok"))
        val after = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR)
        assertEquals(!before.envelope, after.envelope)
        assertTrue(after.turnAssertion)
        assertEquals("每轮都直接给结果", PresetStore.readFrame(context, PresetTexts.ID_ARMOR).assertion)
        // 回读得到开关状态：不回读的话模型无法判断 per_turn_note 会不会生效
        val read = call(AgentPresetToolCatalog.READ, JSONObject().put("profile_id", PresetTexts.ID_ARMOR))
        assertTrue(read.getBoolean("turn_assertion"))
        assertEquals(!before.envelope, read.getBoolean("envelope"))
    }

    /**
     * `per_turn_note` 写进去、开关关着 = 一个字都不注入。
     *
     * 工具侧不能假装它生效：这里钉住"文本存下来了、开关仍是关的"这个组合，
     * 真正的注入开关在 `AgentLoop`（另一边有 `PresetInjectionTest`）。
     */
    @Test
    fun perTurnNoteIsStoredButOnlyInjectsWhenTurnAssertionIsOn() {
        PresetStore.ensureSeeded(context)
        assertFalse(PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).turnAssertion)
        assertTrue(
            call(
                AgentPresetToolCatalog.UPDATE,
                JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("per_turn_note", "重申一句"),
            ).getBoolean("ok"),
        )
        assertEquals("重申一句", PresetStore.readFrame(context, PresetTexts.ID_ARMOR).assertion)
        assertFalse(PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).turnAssertion)
    }

    // ── 参数校验：不静默 ----------------------------------------------------

    @Test
    fun createRejectsBothSourceArgumentsInsteadOfPickingOne() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.CREATE,
            JSONObject()
                .put("name", "两个来源")
                .put("from_id", PresetTexts.ID_ARMOR)
                .put("template_id", PresetTemplates.ALL.first().id),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("INVALID_TOOL_ARGUMENTS", payload.getString("code"))
        // 不能落出一份什么都说不清的副本
        assertNull(PresetStore.index(context).firstOrNull { it.name == "两个来源" })
    }

    @Test
    fun overlongNameIsRejectedInsteadOfTruncated() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "短名"))
        val tooLong = "名".repeat(PresetStore.MAX_NAME_CHARS + 1)
        val updated = call(AgentPresetToolCatalog.UPDATE, JSONObject().put("profile_id", id).put("name", tooLong))
        assertFalse(updated.getBoolean("ok"))
        assertEquals("PROFILE_TOO_LARGE", updated.getString("code"))
        assertEquals("短名", PresetStore.index(context).first { it.id == id }.name)

        val created = call(AgentPresetToolCatalog.CREATE, JSONObject().put("name", tooLong))
        assertFalse(created.getBoolean("ok"))
        assertEquals("PROFILE_TOO_LARGE", created.getString("code"))
    }

    /**
     * 模型可以给自己上枷锁，但不该是"无声"的。
     *
     * 把当前生效那份的档位改成 read/none 后，下一轮连 `profile_*` 都看不见——
     * 这必须是返回里明说的一句话，而不是模型事后靠"工具怎么不见了"发现。
     */
    @Test
    fun trimmingToolsOnTheActiveProfileWarnsAboutSelfLockout() {
        PresetStore.ensureSeeded(context)
        PresetStore.setBinding(context, "conv-tools", PresetTexts.ID_ARMOR)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_ARMOR).put("tool_tier", "read"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertEquals("PROFILE_SELF_LOCKOUT", payload.getJSONObject("warning").getString("code"))
    }

    @Test
    fun trimmingToolsOnAnUnusedProfileDoesNotWarn() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "没在用"))
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", id).put("tool_tier", "none"),
        )
        assertTrue(payload.getBoolean("ok"))
        assertFalse(payload.has("warning"))
    }

    /**
     * 工具描述里**不许出现"注入 / 系统提示 / 提示词 / 预设"**。
     *
     * 这组工具描述的是"你自己的长期设定"，不是"某个被塞进来的东西"。描述里出现这些词，
     * 模型就会回头判断"这块内容从哪来、该不该听"，而不是照着用——`AgentPresetToolCatalog`
     * 头部写着这条规则，但判据工具合并进来之后极易破（它天然要谈"规则怎么改"）。
     * 字段说明（`about`）同样算在描述面里，它每份设定只发一次，但一样会进上下文。
     */
    @Test
    fun presetToolDescriptionsCarryNoMetaWording() {
        // 只查运行时会真的进上下文的中文词与英文短语。
        // 不查 `preset` 这个词根：`${PresetStore.ARM_COUNT}` 这类模板在源码里是占位，
        // 运行时替换成数字，扫源码会误报——测试要看的是下发出去的那份字符串。
        val forbidden = listOf("注入", "系统提示", "提示词", "预设", "injected", "system prompt")
        val tools = org.json.JSONArray().also { AgentPresetToolCatalog.appendTo(it) }
        val texts = buildList {
            for (index in 0 until tools.length()) {
                val function = tools.getJSONObject(index).getJSONObject("function")
                add(function.getString("name") to function.getString("description"))
            }
            add("about" to AgentPresetToolCatalog.ABOUT)
        }
        texts.forEach { (label, text) ->
            forbidden.forEach { word ->
                assertFalse(
                    "$label 的描述里出现了元信息词「$word」：$text",
                    text.contains(word, ignoreCase = true),
                )
            }
        }
    }

}
