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

/** 预设工具（preset_list / read / update / create / bind）的行为契约。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetToolsTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val tools get() = PresetTools(context, "conv-tools")

    @Test
    fun listReturnsBuiltinPresets() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.LIST)
        assertTrue(payload.getBoolean("ok"))
        val ids = payload.getJSONArray("presets").let { array ->
            (0 until array.length()).map { array.getJSONObject(it).getString("id") }
        }
        assertTrue(ids.containsAll(listOf(PresetTexts.ID_ARMOR, PresetTexts.ID_CODE, PresetTexts.ID_CHAT)))
    }

    @Test
    fun readReturnsFullPresetIncludingFrameAndArms() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.READ, JSONObject().put("preset_id", PresetTexts.ID_ARMOR))
        assertTrue(payload.getBoolean("ok"))
        assertTrue(payload.getString("main").isNotBlank())
        assertEquals(4, payload.getJSONArray("arms").length())
        // 机制文本留空时返回空串，表示"用内置默认"，不能返回 null 让模型误以为缺失
        assertEquals("", payload.getString("frame_envelope"))
    }

    @Test
    fun updateOnlyTouchesProvidedFields() {
        PresetStore.ensureSeeded(context)
        val before = PresetStore.readPolicy(context, PresetTexts.ID_ARMOR)
        val originalBoost = PresetStore.readBoost(context, PresetTexts.ID_ARMOR)

        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("preset_id", PresetTexts.ID_ARMOR).put("max_attempts", 2),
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
            JSONObject().put("preset_id", PresetTexts.ID_ARMOR).put("main", huge),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PRESET_TOO_LARGE", payload.getString("code"))
        // 原内容不能被破坏
        assertTrue(PresetStore.readMain(context, PresetTexts.ID_ARMOR).length < huge.length)
    }

    @Test
    fun updateUnknownPresetReportsNotFound() {
        PresetStore.ensureSeeded(context)
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("preset_id", "does-not-exist").put("main", "x"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PRESET_NOT_FOUND", payload.getString("code"))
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
    fun bindBindsCurrentConversationAndSupportsOff() {
        PresetStore.ensureSeeded(context)
        assertTrue(call(AgentPresetToolCatalog.BIND, JSONObject().put("preset_id", PresetTexts.ID_ARMOR)).getBoolean("ok"))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.binding(context, "conv-tools"))

        assertTrue(call(AgentPresetToolCatalog.BIND, JSONObject().put("preset_id", PresetStore.OFF_ID)).getBoolean("ok"))
        assertEquals(PresetStore.OFF_ID, PresetStore.binding(context, "conv-tools"))
    }

    @Test
    fun bindWithoutConversationCanOnlySetDefault() {
        PresetStore.ensureSeeded(context)
        val stateless = PresetTools(context, null)
        val conversation = stateless.execute(
            toolCall(AgentPresetToolCatalog.BIND, JSONObject().put("preset_id", PresetTexts.ID_ARMOR)),
        )
        assertEquals("PRESET_NO_CONVERSATION", JSONObject(conversation.content).getString("code"))

        val asDefault = stateless.execute(
            toolCall(
                AgentPresetToolCatalog.BIND,
                JSONObject().put("preset_id", PresetTexts.ID_ARMOR).put("scope", "default"),
            ),
        )
        assertTrue(JSONObject(asDefault.content).getBoolean("ok"))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.defaultPreset(context))
    }

    @Test
    fun bindRejectsUnknownPreset() {
        PresetStore.ensureSeeded(context)
        val payload = call(AgentPresetToolCatalog.BIND, JSONObject().put("preset_id", "nope"))
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PRESET_NOT_FOUND", payload.getString("code"))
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
            JSONObject().put("preset_id", PresetTexts.ID_ARMOR).put("name", "改名试试"),
        )
        assertFalse(payload.getBoolean("ok"))
        assertEquals("PRESET_BUILTIN_RENAME_REJECTED", payload.getString("code"))
        assertEquals("破甲", PresetStore.index(context).first { it.id == PresetTexts.ID_ARMOR }.name)
    }

    @Test
    fun updateCanRenameCustomPreset() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(PresetStore.create(context, "旧名字"))
        val payload = call(
            AgentPresetToolCatalog.UPDATE,
            JSONObject().put("preset_id", id).put("name", "新名字"),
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
            JSONObject().put("preset_id", PresetTexts.ID_CHAT).put("tools", "readonly"),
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
            setOf("preset_list", "preset_read", "preset_update", "preset_create", "preset_bind"),
            names,
        )
    }
}
