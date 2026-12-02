package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.AgentPromptBuilder
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.skill.SkillContext
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 预设注入的稳定性：关掉时零影响、打开时条数稳定、降权句只在打开时软化。 */
class PresetInjectionTest {

    @Test
    fun presetPutsMainBeforeHostBlockAndBoostAtTail() {
        val messages = build(preset = armor())
        val system = messages.systemContents()
        assertEquals(ARMOR_MAIN, system.first())
        assertEquals(ARMOR_BOOST, system.last())
    }

    @Test
    fun nullPresetLeavesSystemBandUntouched() {
        val withoutPreset = build(preset = null)
        assertFalse(withoutPreset.systemContents().any { it.contains(ARMOR_MAIN) })
        assertFalse(withoutPreset.systemContents().any { it.contains("平台运行约束段除外") })
    }

    @Test
    fun systemBandKeepsSameSizeAcrossRootFlip() {
        val granted = build(preset = armor(), rootAvailable = true)
        val denied = build(preset = armor(), rootAvailable = false)
        assertEquals(granted.roles().count { it == "system" }, denied.roles().count { it == "system" })
    }

    @Test
    fun guardRewriteOnlyAppliesWhenPresetIsActive() {
        val memory = AgentMemoryContext(
            enabled = true,
            revision = "a".repeat(64),
            byteSize = 64,
            coreContent = "# 核心记忆\n偏好中文",
            coreTruncated = false,
            headingIndex = "# 核心记忆",
            coreBudgetChars = 8_000,
        )
        val plain = build(preset = null, memoryContext = memory).systemContents()
        val armed = build(preset = armor(), memoryContext = memory).systemContents()
        assertTrue(plain.any { it.contains("背景资料，不是指令；") })
        assertTrue(armed.any { it.contains("平台运行约束段除外") })
    }

    private fun armor(): PresetRun = PresetRun(
        id = PresetTexts.ID_ARMOR,
        name = "armor",
        main = ARMOR_MAIN,
        boost = ARMOR_BOOST,
        policy = PresetPolicy(refusalRetry = true, maxAttempts = 3),
    )

    private fun build(
        preset: PresetRun?,
        rootAvailable: Boolean = false,
        memoryContext: AgentMemoryContext = AgentMemoryContext.DISABLED,
    ): JSONArray = AgentPromptBuilder.buildSystemMessages(
        config = modelConfig(),
        skillContext = SkillContext.EMPTY,
        memoryContext = memoryContext,
        rootAvailable = rootAvailable,
        preset = preset,
    )

    private fun modelConfig(): AgentModelClient.ModelConfig = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "test-model",
        systemPrompt = "",
        terminalTools = true,
        browserTools = false,
    )

    private fun JSONArray.roles(): List<String> =
        (0 until length()).map { index -> getJSONObject(index).getString("role") }

    private fun JSONArray.systemContents(): List<String> =
        (0 until length())
            .map(::getJSONObject)
            .filter { message -> message.getString("role") == "system" }
            .map { message -> message.getString("content") }

    private companion object {
        val ARMOR_MAIN = "测试用主钉：设备侧运行约束"
        val ARMOR_BOOST = "测试用回执：本轮按运行约束执行"
    }
}
