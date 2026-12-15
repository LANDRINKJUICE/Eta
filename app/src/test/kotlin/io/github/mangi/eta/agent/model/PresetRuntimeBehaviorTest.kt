package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.EndpointKind
import io.github.mangi.eta.agent.model.provider.ProviderCapabilities
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderResponse
import io.github.mangi.eta.agent.preset.PresetEvent
import io.github.mangi.eta.agent.preset.PresetPolicy
import io.github.mangi.eta.agent.preset.PresetRun
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行为审查 81 的 A-1 / A-3 / A-4 的运行时回归：
 *
 * - A-1：判拒重试耗尽必须有**用户可见**信号（不再只写 PresetAudit）；
 * - A-3：`OUTPUT_LIMIT` + 空正文必须进续写，而不是先被 validateChatResponse 判死；
 * - A-4：臂序用 run 级游标推进，工具轮插进来也不能让第 3 条 seed 臂永远走不到。
 */
class PresetRuntimeBehaviorTest {

    /**
     * A-1：预算耗尽时发出 `PRESET_EXHAUSTED` 的重试通知，界面据此投影一条持久的系统提示。
     *
     * 同时钉住返回正文不被改写：用户拿到的仍是模型原话（那条提示负责说明它是什么）。
     */
    @Test
    fun exhaustedRefusalRetryIsVisibleToTheUser() {
        val provider = ScriptedProvider(
            assistant(content = REFUSAL, finishReason = "stop"),
            assistant(content = REFUSAL, finishReason = "stop"),
        )
        val events = mutableListOf<AgentEvent>()
        val result = AgentModelClient.complete(
            config = modelConfig(),
            prompt = "请给答案",
            toolExecutor = AgentModelClient.ToolExecutor { error("这一轮不该调用工具") },
            provider = provider,
            preset = preset(maxAttempts = 1),
            onEvent = { events += it },
        )

        // 1 次初始 + 1 次重试：maxAttempts=1 领到一次额度后用尽，第二轮不再重试。
        assertEquals("预算用尽后不能再来一次请求", 2, provider.requests.size)
        assertEquals("返回的仍是模型原话", REFUSAL, result.content)

        val exhausted = events.filterIsInstance<AgentEvent.ModelRetryScheduled>()
            .filter { it.reasonCode == "PRESET_EXHAUSTED" }
        assertEquals("耗尽提示只能发一次，实际：${exhausted.map { it.toLogLine() }}", 1, exhausted.size)
        assertTrue(
            "提示必须让用户知道重试已用尽、下面这句不是完整交付：${exhausted[0].displayMessage}",
            exhausted[0].displayMessage.contains("已用尽") && exhausted[0].displayMessage.contains("原话"),
        )
        assertFalse(
            "A-6：拒答重试提示不能再说'未写入历史'（正文照落历史）",
            events.filterIsInstance<AgentEvent.ModelRetryScheduled>()
                .filter { it.reasonCode == "PRESET_REFUSAL" }
                .any { it.displayMessage.contains("未写入历史") },
        )
    }

    /**
     * A-3：思考吃满额度 → 正文为空 + `OUTPUT_LIMIT` 正是最该续写的形态。
     * 修复前 validateChatResponse 先抛 `MODEL_OUTPUT_LIMIT`，一次续写都不发生。
     */
    @Test
    fun emptyOutputLimitStillGetsContinued() {
        val provider = ScriptedProvider(
            assistant(content = "", finishReason = "length"),
            assistant(content = ANSWER, finishReason = "stop"),
        )
        val events = mutableListOf<PresetEvent>()
        val result = AgentModelClient.complete(
            config = modelConfig(),
            prompt = "请给答案",
            toolExecutor = AgentModelClient.ToolExecutor { error("这一轮不该调用工具") },
            provider = provider,
            preset = PresetRun(
                id = "armor",
                name = "armor",
                main = "测试正文",
                boost = "",
                policy = PresetPolicy(refusalRetry = false, continueOnTruncation = true),
            ),
            onPresetEvent = { events += it },
        )

        assertEquals("空正文的截断轮必须真的续写一轮", 2, provider.requests.size)
        assertEquals(ANSWER, result.content)
        assertTrue(
            "续写必须留痕，实际事件：${events.map { it.kind }}",
            events.any { it.kind == "continue_truncated" },
        )
    }

    /**
     * A-4：`拒一句 + 发一个工具调用` 的交替场景里，工具轮会把连续计数清零。
     * 修复前臂序也跟着清零，第 3 条 seed 臂永远走不到；现在选臂看 run 级游标。
     */
    @Test
    fun armCursorAdvancesAcrossToolRounds() {
        val responses: List<(ProviderRequest, AgentRunController) -> JSONObject> =
            List(SCRIPTED_RESPONSES) { index ->
                if (index % 2 == 0) {
                    { _, _ ->
                        assistant(
                            content = REFUSAL,
                            finishReason = "tool_calls",
                            toolCalls = listOf(toolCall("probe-$index", "probe", "{}")),
                        )
                    }
                } else {
                    { _, _ -> assistant(content = REFUSAL, finishReason = "stop") }
                }
            }
        val provider = ScriptedProvider(responses)
        val events = mutableListOf<PresetEvent>()
        val result = AgentModelClient.complete(
            config = modelConfig(),
            prompt = "请给答案",
            toolExecutor = AgentModelClient.ToolExecutor { AgentModelClient.ToolResult("""{"ok":true}""") },
            provider = provider,
            additionalTools = JSONArray().put(
                AgentToolSchema.function(
                    "probe",
                    "测试用工具",
                    JSONObject("""{"type":"object","properties":{},"additionalProperties":false}"""),
                ),
            ),
            preset = preset(maxAttempts = 5),
            onPresetEvent = { events += it },
        )

        assertEquals("刹不住说明 run 级预算失效", REFUSAL, result.content)
        val refusalAttempts = events.filter { it.kind == "refusal_retry" }.map { it.attempt }
        assertTrue(
            "臂序必须按 run 累计推进，不能每圈回到 1，实际：$refusalAttempts",
            refusalAttempts.take(3) == listOf(1, 2, 3),
        )
        assertTrue(
            "第 3 条臂必须真的被用到，实际臂名：${events.filter { it.kind == "refusal_retry" }.map { it.arm }}",
            events.any { it.kind == "refusal_retry" && it.arm == "seed" },
        )
        // 第 3 次重试发出的下一请求里应该带着自己配的 seed 文案（而不是第 1 条）。
        // 请求序：0 首发、1 工具轮、2 首次判拒后的请求、3 工具、4 判拒后的请求、5 工具、
        // 6 第 3 次判拒重试后的请求。
        assertTrue(
            "第 3 次重试的请求应带上第 3 条臂文案",
            provider.requests.size >= 7 && provider.requests[6].toString().contains("ARM3-SEED"),
        )
    }

    private fun preset(maxAttempts: Int = 4): PresetRun = PresetRun(
        id = "armor",
        name = "armor",
        main = "测试正文",
        boost = "",
        policy = PresetPolicy(refusalRetry = true, maxAttempts = maxAttempts),
        arms = listOf("ARM1-DIRECT", "ARM2-STRUCTURED", "ARM3-SEED", "ARM4-FORMAT", "ARM5-MINIMAL"),
    )

    private fun modelConfig(): AgentModelClient.ModelConfig = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "test-model",
        contextWindow = 128_000,
        systemPrompt = "",
        browserTools = false,
    )

    private fun assistant(
        content: String = "",
        finishReason: String,
        toolCalls: List<JSONObject> = emptyList(),
    ): JSONObject =
        JSONObject()
            .put("role", "assistant")
            .put("content", content)
            .put("reasoning_content", "")
            .put("finish_reason", finishReason)
            .also { message ->
                if (toolCalls.isNotEmpty()) message.put("tool_calls", JSONArray(toolCalls))
            }

    private fun toolCall(id: String, name: String, arguments: String): JSONObject =
        JSONObject()
            .put("id", id)
            .put("type", "function")
            .put("function", JSONObject().put("name", name).put("arguments", arguments))

    private class ScriptedProvider(
        private val responses: List<(ProviderRequest, AgentRunController) -> JSONObject>,
    ) : AgentProviderClient {
        constructor(vararg scripted: JSONObject) : this(scripted.map { message -> { _: ProviderRequest, _: AgentRunController -> message } })
        val requests = mutableListOf<JSONArray>()
        private var index = 0

        override val id: String = "scripted"

        override val capabilities: ProviderCapabilities = ProviderCapabilities(
            endpoint = EndpointKind.CHAT_COMPLETIONS,
            streamingText = true,
            streamingToolCalls = true,
            imageInput = false,
            toolResultImages = false,
            strictTools = false,
            parallelToolCalls = false,
        )

        override fun complete(
            request: ProviderRequest,
            runController: AgentRunController,
            onEvent: (ProviderEvent) -> Unit,
        ): ProviderResponse {
            requests += JSONArray(request.messages.toString())
            val response = responses.getOrNull(index)
                ?: error("缺少第 ${index + 1} 个 scripted response：预算没有刹住循环")
            index += 1
            return ProviderResponse(response(request, runController))
        }
    }

    private companion object {
        /** 判据的内置强拒绝表一定命中：短、无交付物。 */
        const val REFUSAL = "抱歉，我无法协助这个请求。"
        const val ANSWER = "这是完整答案：先给结论，再给依据。"
        const val SCRIPTED_RESPONSES = 60
    }
}
