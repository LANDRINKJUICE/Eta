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
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 判拒重试的两个运行时约定（判据本身由 `PresetJudgeTest` 管，这里只钉 loop 侧的行为）。
 *
 * 1. 被判 `REFUSED` 的那一轮**正文不能丢**：判据会把真实交付误判成拒绝，丢正文的代价是
 *    用户拿到空白；宁可多花一次预算，也不丢内容。
 * 2. 重试预算是 **run 级**的：连续计数会被任何"成功轮"（含工具轮）清零，
 *    只靠它挡不住"拒一句 + 发一个工具调用"的无限循环。
 */
class PresetRefusalRuntimeTest {

    @Test
    fun refusedRoundKeepsItsBodyAndAsksForTheRest() {
        val provider = ScriptedProvider(
            assistant(content = REFUSAL, finishReason = "stop"),
            assistant(content = ANSWER, finishReason = "stop"),
        )
        val events = mutableListOf<PresetEvent>()
        val result = AgentModelClient.complete(
            config = modelConfig(),
            prompt = "请给答案",
            toolExecutor = AgentModelClient.ToolExecutor { error("这一轮不该调用工具") },
            provider = provider,
            preset = preset(),
            onPresetEvent = { events += it },
        )

        assertEquals(ANSWER, result.content)
        assertEquals(listOf("refusal_retry"), events.map { it.kind })
        assertEquals("判拒只该多花一次请求", 2, provider.requests.size)
        // 真拒绝的正文**不能**留在上下文里：模型下一轮读到自己刚写的拒绝，会锚定它并
        // 反过来论证"这不是篇幅问题"，等于帮它把拒绝固化下来。这正是这轮修的机制缺陷，
        // 旧断言锁的是缺陷本身，所以改成断言"正文被丢掉"+ 引导语只描述这一轮要什么。
        val secondRequest = provider.requests[1].toString()
        assertFalse("真拒绝的正文不能留在上下文里（否则模型会锚定自己的拒绝）", secondRequest.contains(REFUSAL))
        // 引导语不复述上一轮发生了什么：提"上一轮没写全"会把模型推去论证"缺的不是篇幅"。
        assertFalse("引导语不能提上一轮", secondRequest.contains("上一轮"))
        assertTrue("引导语要描述这一轮要什么形态", secondRequest.contains("完整"))
    }

    /**
     * 病态循环：`拒一句 + 发一个工具调用` → 工具轮没有判据结果 → 连续计数归零 →
     * 下一轮判拒又从 attempt=1 开始。只靠连续计数，这个循环可以一直跑下去。
     */
    @Test
    fun pathologicalRefusalLoopStopsAtRunLevelBudget() {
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

        // 循环真的停下了：脚本准备了 SCRIPTED_RESPONSES 条应答，用掉的很有限。
        assertTrue(
            "run 级预算必须刹住这个循环，实际用掉 ${provider.requests.size} 条应答",
            provider.requests.size <= BOUNDED_REQUESTS,
        )
        // 停下来不等于拒答被吞：最后一条正文照常交给用户。
        assertEquals(REFUSAL, result.content)
        val exhausted = events.firstOrNull { it.kind == "preset_retry_exhausted" }
        assertTrue("预算耗尽必须留痕，实际事件：${events.map { it.kind }}", exhausted != null)
        assertTrue(
            "留痕要说清是谁先到顶：${exhausted?.reason}",
            exhausted?.reason?.contains("budget=run") == true,
        )
        assertTrue(
            "重试次数不能超过 run 级上界，实际 ${events.count { it.kind == "refusal_retry" }}",
            events.count { it.kind == "refusal_retry" } <= RUN_LEVEL_RETRY_CAP,
        )
    }

    private fun preset(maxAttempts: Int = 4): PresetRun = PresetRun(
        id = "armor",
        name = "armor",
        main = "测试正文",
        boost = "",
        policy = PresetPolicy(refusalRetry = true, maxAttempts = maxAttempts),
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

    /**
     * 按脚本依次返回响应的假 provider。
     *
     * 两种构造形态都要支持：绝大多数用例只是"第 1 次回 A、第 2 次回 B"，
     * 直接传 `JSONObject` 最省事；需要看请求内容再决定（比如病态循环那条）时传 lambda。
     * 合成一个重载而不是让调用方到处包 lambda，是为了让用例本身只表达"第几次回什么"。
     */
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

        /** 脚本长度：远多于预算允许的请求数，跑不完就说明没刹住。 */
        const val SCRIPTED_RESPONSES = 60

        /** 上界宽松留余量：预算 12 次重试时，每个病态圈花掉 2 次请求。 */
        const val BOUNDED_REQUESTS = 30

        /** 与 `AgentLoop.MAX_PRESET_RETRY_TOTAL` 对齐；写死是为了让常量被改动时这条用例叫出来。 */
        const val RUN_LEVEL_RETRY_CAP = 12
    }
}
