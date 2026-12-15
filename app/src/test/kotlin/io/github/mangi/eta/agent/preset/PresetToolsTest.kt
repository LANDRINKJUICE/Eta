package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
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
        // 创造模式自带身份声明；留空才表示"用内置默认"，两者都不能返回 null
        assertEquals(PresetTexts.ARMOR_DECLARATION, payload.getString("declaration"))
        assertEquals(PresetTexts.ARMOR_OPENING, payload.getString("opening_note"))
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
            PresetTexts.ARMOR_DECLARATION,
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
        assertEquals("创造模式", PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.name)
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
        val before = PresetStore.readPolicy(context, PresetTexts.ID_CHAT).tools
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("profile_id", PresetTexts.ID_CHAT).put("tool_tier", "readonly"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("INVALID_TOOL_ARGUMENTS", payload.getString("code"))
        // 拼错不能静默放宽成 all
        assertEquals(before, PresetStore.readPolicy(context, PresetTexts.ID_CHAT).tools)
    }

    @Test
    fun catalogDeclaresAllFivePresetTools() {
        val tools = org.json.JSONArray().also { AgentPresetToolCatalog.appendTo(it) }
        val names = (0 until tools.length()).map {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }.toSet()
        // 开关打开后模型能看到的正是这五个；少一个能力就不完整
        assertEquals(
            setOf("profile_list", "profile_read", "profile_update", "profile_create", "profile_apply"),
            names,
        )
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
        assertEquals(listOf("builtin-1", "builtin-2", "builtin-3"), ids)
        assertFalse(ids.contains(PresetTexts.ID_ARMOR))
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
        val expected = PresetTemplateBuilder.builtins()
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
}
