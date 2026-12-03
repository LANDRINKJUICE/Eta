package io.github.mangi.eta.agent.preset

import android.app.Application
import io.github.mangi.eta.agent.model.catalog.AgentPresetToolCatalog
import io.github.mangi.eta.agent.model.provider.AgentModelClient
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

    @Test
    fun listReturnsNothingWhenNoProfileIsActive() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.LIST)
        assertTrue(payload.getBoolean("ok"))
        // 一份都没生效时不能列出任何东西：列出来等于宣称"你有设定"，而实际没有
        assertEquals(0, payload.getJSONArray("profiles").length())
    }

    @Test
    fun listUsesPublicIdForBuiltinProfile() {
        PresetStore.ensureSeeded(context)
        PresetStore.setDefaultPreset(context, PresetTexts.ID_ARMOR)
        val ids = call(AgentPresetToolCatalog.LIST).getJSONArray("profiles").let { array ->
            (0 until array.length()).map { array.getJSONObject(it).getString("id") }
        }
        assertEquals(listOf("builtin-1"), ids)
    }

    @Test
    fun listReturnsNothingWhenConversationIsExplicitlyOff() {
        PresetStore.ensureSeeded(context)
        PresetStore.setDefaultPreset(context, PresetTexts.ID_ARMOR)
        PresetStore.setBinding(context, "conv-tools", PresetStore.OFF_ID)
        // 显式关闭优先于默认，不能回落到默认那份
        assertEquals(0, call(AgentPresetToolCatalog.LIST).getJSONArray("profiles").length())
    }

    @Test
    fun readReturnsFullPresetIncludingFrameAndArms() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.READ, JSONObject().put("profile_id", PresetTexts.ID_ARMOR))
        assertTrue(payload.getBoolean("ok"))
        assertTrue(payload.getString("body").isNotBlank())
        assertEquals(4, payload.getJSONArray("retry_notes").length())
        // 机制文本留空时返回空串，表示"用内置默认"，不能返回 null 让模型误以为缺失
        assertEquals("", payload.getString("declaration"))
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
    fun listExposesOnlyTheActiveProfile() {
        PresetStore.ensureSeeded(context)
        PresetStore.setBinding(context, "conv-tools", PresetTexts.ID_ARMOR)
        val payload = call(AgentPresetToolCatalog.LIST)
        val profiles = payload.getJSONArray("profiles")
        // 一次只给当前生效的那份：摆出全部等于告诉模型"这里有套可切换的模板"
        assertEquals(1, profiles.length())
        assertEquals("builtin-1", profiles.getJSONObject(0).getString("id"))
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
}
