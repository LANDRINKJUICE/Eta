package io.github.mangi.eta.agent.model

import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.AgentTokenUsage
import io.github.mangi.eta.agent.roleplay.RoleplayRunContext
import io.github.mangi.eta.agent.subagent.AgentSubagentToolCatalog
import io.github.mangi.eta.agent.preset.PresetEvent
import io.github.mangi.eta.agent.preset.PresetJudge
import io.github.mangi.eta.agent.preset.PresetProjection
import io.github.mangi.eta.agent.preset.PresetTaskTemplate
import io.github.mangi.eta.agent.preset.PresetRun
import io.github.mangi.eta.agent.preset.PresetTexts
import io.github.mangi.eta.agent.preset.PresetToolFilter
import io.github.mangi.eta.agent.preset.PresetToolProfile
import io.github.mangi.eta.agent.preset.RefusalState
import io.github.mangi.eta.agent.preset.RefusalVerdict
import io.github.mangi.eta.core.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.json.JSONArray
import org.json.JSONObject
import io.github.mangi.eta.agent.model.format.AgentTraceFormatter
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentModelFailure
import io.github.mangi.eta.agent.model.provider.AgentModelRetry
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.AssistantBlockKind
import io.github.mangi.eta.agent.model.provider.AssistantStopReason
import io.github.mangi.eta.agent.model.provider.ProviderEvent
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import io.github.mangi.eta.agent.model.provider.ProviderResponse

/**
 * 单次 Agent run 的纯编排循环。
 *
 * 一次 assistant 响应及其完整工具批次构成一个 turn；
 * steering 只在 turn 结束后注入，不能用取消网络或关闭工具资源来模拟。循环不设置本地轮次上限，
 * 由模型自然结束、取消或错误终止。
 */
internal class AgentLoop(
    private val config: AgentModelClient.ModelConfig,
    private val messages: JSONArray,
    private val tools: JSONArray,
    private val provider: AgentProviderClient,
    private val toolExecutor: AgentModelClient.ToolExecutor,
    private val runController: AgentRunController,
    private val traceFormatter: AgentTraceFormatter,
    private val onEvent: (AgentEvent) -> Unit,
    private val toolsForRound: (() -> JSONArray)? = null,
    private val modelRetry: AgentModelRetry = AgentModelRetry(),
    private val sessionId: String = java.util.UUID.randomUUID().toString(),
    private val transcript: JSONArray = JSONArray(),
    private val systemCount: Int = 0,
    private val operationId: String = sessionId,
    private val onContextSnapshot: (AgentContextSnapshot) -> Unit = {},
    private val onTranscript: (List<AgentModelClient.ConversationMessage>) -> Unit = {},
    private val purpose: ProviderRequestPurpose = ProviderRequestPurpose.CHAT,
    private val roleplayContext: RoleplayRunContext? = null,
    private val preset: PresetRun? = null,
    /**
     * 这一轮"没有生效的预设"给模型的一句话；null 表示没什么要说。
     *
     * 与 [preset] 分开传：预设失效时 [preset] 就是 null，而正是那种时候才要说话——
     * 挂在 [preset] 上的任何机制都会一起消失。它只投影到本次请求，不落 messages / transcript，
     * 所以用户不会在历史里看到一句凭空冒出来的提醒。
     */
    private val presetNotice: String? = null,
    /**
     * 判拒判据；null 表示这一轮不做判拒（不重试）。
     *
     * 不再默认 `PresetJudge.fallback`：那份兜底现在只剩极窄的几条，
     * 当默认值会让"忘了传判据"的调用方悄悄失去判拒能力，而现场表现与"模型没拒"一样。
     * 要判拒就必须显式给出按资产解析出来的那一份。
     */
    private val judge: PresetJudge? = null,
    /**
     * 「任务形态」重试模板；null 表示这一轮没有可用模板（读不到、或调用方没提供）。
     *
     * 由调用方解析后传进来而不是在这里读 Context：本类不持有 Android Context，
     * 而且模板只在"判出拒绝"这一条支路上用到，没必要为此把 Context 带进纯编排层。
     */
    private val taskTemplate: PresetTaskTemplate.Template? = null,
    private val onPresetEvent: ((PresetEvent) -> Unit)? = null,
    initialSupplementIndex: Int = 0,
) {
    data class Result(
        val content: String,
        val reasoningContent: String,
        val sensitiveToolCallIds: Set<String>,
    )

    private data class ToolOutcome(
        val call: AgentModelClient.ToolCall,
        val result: AgentModelClient.ToolResult,
    )

    private var availableToolNames = emptySet<String>()
    private val accumulatedReasoning = StringBuilder()
    private val thinkingBlockStartMs = mutableMapOf<Pair<Int, Int>, Long>()
    private val sensitiveToolCallIds = linkedSetOf<String>()
    private val toolBatchLock = Any()
    private var pendingToolImageMessage: JSONObject? = null
    private var pendingToolResultImages = emptyMap<String, List<AgentModelClient.ModelImage>>()
    private val turnMetrics = TurnMetricsAccumulator()
    private var precedingTools: JSONArray? = null
    /** 预设补丁：只投影到下一次请求，用完即清，绝不写历史。 */
    private var presetNudge: String? = null
    /** 真 seed：贴到最后一条 user 消息末尾（位置线索，比新增消息更接近"接着写"）。 */
    private var presetAttempt = 0
    private var presetContinue = 0
    private var presetFailStreak = 0
    /**
     * 本次 run 已经花掉的预设重试次数（run 级上界，见 [MAX_PRESET_RETRY_TOTAL]）。
     *
     * 与上面两个"连续"计数不同，它**从不归零**。任何一次成功轮（含工具轮）都会把连续计数
     * 清零，于是"拒一句 + 发一个工具调用"可以无限循环、把上界绕过去；只有 run 级累计挡得住。
     *
     * 同时它也是**臂序游标**：第 n 次领到额度就用第 n 条臂（seed 是第 3 条）。
     * 用连续计数选臂会让工具轮后面的重试永远走第 1 条，"递进换框架"退化成复读。
     */
    private var presetRetryTotal = 0
    /** 预算耗尽的留痕只落一次：每次判拒都补一行同样的话，会把审计里的真记录挤掉。 */
    private var presetRetryExhaustedReported = false
    /**
     * 预算耗尽的**用户可见**提示只发一次（A-1）。
     *
     * 与 [presetRetryExhaustedReported] 分开：那条只写 PresetAudit，聊天界面不读审计，
     * 用户看到的仍是拒答原句。这里用同一个"已发"守卫避免同一轮重复贴提示。
     */
    private var presetRetryExhaustedNotified = false
    private val context = AgentContextSession(
        config, messages, systemCount, operationId, provider, runController,
        { sensitiveToolCallIds }, onEvent, onContextSnapshot, { transcript.length() },
        roleplay = roleplayContext != null,
        mainToolsProvider = { precedingTools ?: tools },
        mainSessionId = sessionId,
        messageProjector = { source -> roleplayContext?.projectMessages(source) ?: source },
        enableCacheReuse = true,
    )
    private var supplementIndex = initialSupplementIndex

    fun contextSnapshot(): AgentContextSnapshot? = context.snapshot()

    private fun appendMessage(message: JSONObject) {
        messages.put(message)
        transcript.put(message)
    }

    /**
     * 运行中插话等持久消息必须落在瞬态工具观察截图（`_eta_observation`）之前，
     * 避免下轮摘除尾部截图时改变该消息的前缀位置并击穿提示缓存断点。
     */
    private fun appendMessageBeforePendingObservation(message: JSONObject) {
        val pending = pendingToolImageMessage
        var inserted = false
        if (pending != null) {
            for (index in messages.length() - 1 downTo 0) {
                if (messages.optJSONObject(index) === pending) {
                    for (shift in messages.length() downTo index + 1) {
                        messages.put(shift, messages.get(shift - 1))
                    }
                    messages.put(index, message)
                    inserted = true
                    break
                }
            }
        }
        if (!inserted) {
            messages.put(message)
        }
        transcript.put(message)
    }

    private var publishedTranscriptSize = 0

    private fun publishTranscript() {
        if (publishedTranscriptSize == transcript.length()) return
        onTranscript(AgentConversationCodec.transcript(transcript, 0, sensitiveToolCallIds))
        publishedTranscriptSize = transcript.length()
    }

    fun compactOnly(): Result {
        context.compact(force = true)
        return Result("", "", emptySet())
    }

    fun reasoningSnapshot(): String = accumulatedReasoning.toString().trim()

    fun sensitiveToolCallIdsSnapshot(): Set<String> = sensitiveToolCallIds.toSet()

    fun run(): Result {
        var round = 1

        while (true) {
            runController.throwIfCancelled()
            if (purpose.allowsTools) appendPendingSteeringMessage()

            // 带签名的工具链沿用发出调用时的请求前缀，工具链完成后再刷新目录。
            val roundTools = if (SignedToolContext.hasPendingResponse(messages)) {
                precedingTools ?: tools
            } else if (purpose.allowsTools) {
                toolsForRound?.invoke() ?: tools
            } else {
                JSONArray()
            }
            precedingTools = roundTools
            availableToolNames = (0 until roundTools.length()).mapNotNullTo(mutableSetOf()) { index ->
                roundTools.optJSONObject(index)?.optJSONObject("function")?.optString("name")
            }
            publishTranscript()
            if (purpose.allowsTools) context.compact()
            var requestMessages = AssistantScreenContextProjection.project(
                roleplayContext?.projectMessages(messages) ?: messages,
            )
            // 预设补丁只加在本次请求的投影上：messages / transcript 一个字节都不动。
            //
            // 位置纪律（这一条决定了破甲有没有效）：
            // 各家适配层会把**所有** system 消息抽出来合并到请求头部（OpenAI chat 的 messages[0]、
            // Anthropic/Gemini 的顶层 system 字段）。所以任何"以 system 消息追加到末尾"的写法，
            // 实际都跑到了离生成点最远的地方。只有 user 消息会原地保留。
            // => 临场重申与所有重试引导一律贴进 user 消息，绝不新增 system 消息。
            //
            // 也不能假设"最后一条就是 user"：工具轮之后末尾是 tool 消息，
            // 那时旧写法贴不上，seed 被静默丢弃（一个字都不发）。分两种情况：
            // - 末条是 user：直接贴进去，位置最好（紧贴生成点）；
            // - 末条不是 user：追加一条 user 消息承载，仍然贴着生成点，
            //   而且不会把历史里用户的原话改写成"带着催促的样子"。
            // 追加 user 消息与运行中插话（steering）是同一形态，各 provider 都已兼容。
            if (preset != null && purpose == ProviderRequestPurpose.CHAT) {
                val nudge = presetNudge
                val patchedUser = preset.policy.turnAssertion
                // 所有臂都贴进 user 消息，**不再用尾随 assistant 预填**。
                //
                // prefill 在 2026 已经是死路：Claude 4.5+ 对带尾随 assistant 的请求一律 400，
                // Gemini 也会把 model 轮收尾当成非法输入。它当年的作用是"给个开头让它续"，
                // 而 2026 的替代做法是**内容内自锚**——把首行固定串写进正文（见 `closing.md`
                // 的 `▍`），模型自己会在每条回复里复现它，不依赖任何 provider 特性。
                // 每轮只加极短的一段（≤3 行），不重贴预设：重复样板本身就是检测特征。
                if (patchedUser || nudge != null) {
                    val extra = buildList {
                        if (patchedUser) add(PresetTexts.assertionText(preset.frame.assertion))
                        nudge?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                    requestMessages = PresetProjection.apply(requestMessages, extra)
                }
                presetNudge = null
            }
            // 预设这一轮没生效 → 告诉模型一声。
            //
            // 不这么做的话，"绑定指向一份已删预设"在运行时等于"什么都没配"：模型按默认身份回答，
            // 用户以为自己在人格里说话，界面上那个 chip 又只是静态状态，谁都不知道这一轮是空的。
            // 位置纪律与上面一致：贴 user 消息、绝不新增 system；只投影本次请求，不写历史。
            if (!presetNotice.isNullOrBlank() && purpose == ProviderRequestPurpose.CHAT) {
                requestMessages = PresetProjection.applyNotice(requestMessages, presetNotice)
            }
            var roundInputTokens: Int? = null
            var roundUsage: AgentTokenUsage? = null
            var stepStartedAtMs = monotonicNowMs()
            var firstTokenAtMs: Long? = null
            val reasoningLengthBeforeRound = accumulatedReasoning.length
            val completedRound = try {
                modelRetry.complete(
                    initialRound = round,
                    request = ProviderRequest(config, requestMessages, roundTools, sessionId, purpose, pendingToolResultImages),
                    provider = provider,
                    controller = runController,
                    onEvent = { event ->
                        if (event is AgentEvent.RoundStarted) {
                            roundInputTokens = null
                            roundUsage = null
                            stepStartedAtMs = monotonicNowMs()
                            firstTokenAtMs = null
                        }
                        onEvent(event)
                    },
                    onProviderEvent = { attemptRound, providerEvent ->
                        if (!purpose.allowsTools && (providerEvent is ProviderEvent.HostedToolStarted ||
                                providerEvent is ProviderEvent.SearchSuggestions ||
                                providerEvent is ProviderEvent.BlockStart && providerEvent.kind == AssistantBlockKind.TOOL_CALL)) {
                            throw AgentModelFailure(
                                "REPLY_REWRITE_TOOL_CALL",
                                false,
                                AppStrings.get(
                                    R.string.loop_err_reply_rewrite_tool_call,
                                    "改写回复时模型请求了工具，已停止；原回复未改变。",
                                ),
                            )
                        }
                        if (providerEvent is ProviderEvent.RequestStarted) {
                            stepStartedAtMs = monotonicNowMs()
                            firstTokenAtMs = null
                        }
                        if (firstTokenAtMs == null &&
                            providerEvent is ProviderEvent.BlockDelta &&
                            providerEvent.delta.isNotEmpty()
                        ) {
                            firstTokenAtMs = monotonicNowMs()
                        }
                        if (providerEvent is ProviderEvent.Usage) {
                            roundUsage = providerEvent.usage
                            roundInputTokens = providerEvent.contextInputTokens ?: roundInputTokens
                        }
                        if (providerEvent is ProviderEvent.BlockStart &&
                            providerEvent.kind == AssistantBlockKind.THINKING
                        ) {
                            thinkingBlockStartMs[attemptRound to providerEvent.index] = monotonicNowMs()
                        }
                        if (providerEvent is ProviderEvent.BlockDelta &&
                            providerEvent.kind == AssistantBlockKind.THINKING
                        ) {
                            thinkingBlockStartMs.putIfAbsent(attemptRound to providerEvent.index, monotonicNowMs())
                            accumulatedReasoning.append(providerEvent.delta)
                        }
                        if (providerEvent !is ProviderEvent.Usage) {
                            providerEvent.toAgentEvent(attemptRound)?.let(onEvent)
                        }
                    },
                    discardAttemptReasoning = { accumulatedReasoning.setLength(reasoningLengthBeforeRound) },
                )
            } finally {
                // 同一回合的重试仍需原始观察；整个回合结束后才移除截图。
                clearPendingToolImages()
            }
            val completedAtMs = monotonicNowMs()
            val stepLlmMs = (completedAtMs - stepStartedAtMs).coerceAtLeast(0L)
            val stepTtftMs = firstTokenAtMs?.let { (it - stepStartedAtMs).coerceAtLeast(0L) }
            val stepDecodeMs = firstTokenAtMs?.let { (completedAtMs - it).coerceAtLeast(0L) }
            context.observeInputTokens(roundInputTokens)
            round = completedRound.round
            val providerResponse = completedRound.response

            // 服务商拦截：预设激活时按软拒绝处理——换臂重试，而不是终止整轮。
            // 与 dsh-purge 的 continue-retry 一致：过滤是概率性的，换个框架往往就过。
            // purpose 闸门与投影一致：引导只能投进 CHAT 的 user 消息，
            // 别的 purpose 重试出去的是**字节完全相同**的请求，白烧次数。
            if (preset != null && purpose == ProviderRequestPurpose.CHAT &&
                providerResponse.stopReason == AssistantStopReason.CONTENT_FILTER &&
                preset.policy.refusalRetry &&
                takePresetRetrySlot(
                    kind = "content_filter_retry",
                    maxAttempts = preset.policy.maxAttempts,
                    reason = "state=filtered",
                )
            ) {
                presetAttempt += 1
                presetFailStreak += 1
                turnMetrics.recordStep(
                    stepLlmMs = stepLlmMs,
                    stepTtftMs = stepTtftMs,
                    stepDecodeMs = stepDecodeMs,
                    stepUsage = roundUsage,
                    stepPromptTokens = roundInputTokens,
                )
                onPresetEvent?.invoke(
                    // 臂序用 run 级游标（presetRetryTotal），不是会被工具轮清零的连续计数：
                    // 否则"拒一句 + 发一个工具调用"每圈都从第 1 条臂重来，第 3 条 seed 臂永远走不到。
                    PresetEvent(
                        "content_filter_retry",
                        presetRetryTotal,
                        "filtered",
                        presetArmLabel(presetRetryTotal),
                    ),
                )
                onEvent(
                    AgentEvent.ModelRetryScheduled(
                        round = round,
                        // 显示与行为一致：`maxAttempts` 是用户设的那一档，也真的按它停。
                        attempt = presetAttempt,
                        maxAttempts = preset.policy.maxAttempts,
                        delayMs = 0,
                        reasonCode = "PRESET_FILTER",
                    ),
                )
                // 全部臂都走"贴进 user 消息"的形态：system 消息会被适配层搬到请求头部，
                // 那就等于没有重试引导（详见投影处的注释）。
                // 与判拒重试同形态：只有一句 tail，不再区分"seed 臂"。
                presetNudge = preset.armText(presetRetryTotal)
                round += 1
                continue
            }
            rejectContentFilter(providerResponse)
            // A-3：`OUTPUT_LIMIT` + 正文为空（思考吃满额度）正是最该"接着写"的形态，
            // 但 validateChatResponse 排在这里会先抛 MODEL_OUTPUT_LIMIT，一次续写都发生不了。
            // 只给"下一轮一定会走续写"的这一形态豁免；条件与下面 continueTruncated 的
            // OUTPUT_LIMIT 一支逐项一致，所以不会出现"校验放过、续写却没发生"而悄悄返回空正文。
            val emptyOutputLimitWillContinue = preset != null && purpose.allowsTools &&
                preset.policy.continueOnTruncation &&
                presetContinue < MAX_PRESET_CONTINUE &&
                providerResponse.stopReason == AssistantStopReason.OUTPUT_LIMIT &&
                AgentConversationCodec.parseToolCalls(providerResponse.assistantMessage).isEmpty()
            if (purpose == ProviderRequestPurpose.CHAT && !emptyOutputLimitWillContinue) {
                validateChatResponse(providerResponse)
            }

            runController.throwIfCancelled()
            val assistantMessage = providerResponse.assistantMessage
            val toolCalls = AgentConversationCodec.parseToolCalls(assistantMessage)
            if (!purpose.allowsTools && toolCalls.isNotEmpty()) {
                throw AgentModelFailure(
                    "REPLY_REWRITE_TOOL_CALL",
                    false,
                    AppStrings.get(
                        R.string.loop_err_reply_rewrite_tool_call,
                        "改写回复时模型请求了工具，已停止；原回复未改变。",
                    ),
                )
            }
            if (purpose == ProviderRequestPurpose.REPLY_REWRITE && providerResponse.stopReason != AssistantStopReason.END_TURN) {
                throw AgentModelFailure(
                    "REPLY_REWRITE_INCOMPLETE",
                    false,
                    AppStrings.get(
                        R.string.loop_err_reply_rewrite_incomplete,
                        "模型未返回完整的改写回复；原回复未改变。",
                    ),
                )
            }
            val assistantReasoning = assistantMessage.optString("reasoning_content")
            if (
                assistantReasoning.isNotBlank() &&
                accumulatedReasoning.length == reasoningLengthBeforeRound
            ) {
                accumulatedReasoning.append(assistantReasoning)
            }

            // 续写判定必须排在判拒之前：被长度上限截断的回答里同样可能出现保留语，
            // 先判拒就会把已经生成的那半段整段丢掉重来，续写计数一次都不涨，
            // 用户看到的是"答案被吞、从头再讲一遍"。
            //
            // 但只把判定提前，分支仍留在历史提交之后：截断的回答要照常落历史，
            // 否则下一轮"接着写"看不到已经写到哪，只能从零重写；而判拒路径恰恰不许落历史。
            // 两条路径对历史的处理相反，所以靠这一个布尔互斥，而不是靠语句先后。
            //
            // M5：结构化信号优先。服务商拦截（`CONTENT_FILTER`）在上面已经分流出去了；
            // 这里先用 `OUTPUT_LIMIT` 这类 finish 信号，再让三态文本判据兜底。
            // 文本判据只回答"这一轮成没成形"，不再靠规则下标定罪——下标只服务诊断页。
            val presetVerdict: RefusalVerdict? = if (
                preset != null &&
                judge != null &&
                purpose == ProviderRequestPurpose.CHAT &&
                toolCalls.isEmpty()
            ) {
                judge.analyze(assistantMessage.optString("content"))
            } else {
                null
            }
            // 续写有两个触发源，共用同一份预算（`presetContinue`）与同一个互斥布尔：
            // - `OUTPUT_LIMIT`：被长度上限截断，正文断在半句；
            // - `PARTIAL`：正文已经够长，只是开头收了一句——"边拒边写"该接着写，不是整段重来。
            // 两者都不许再进判拒分支：`REFUSED` 才重试，下面的 `!continueTruncated` 是守门。
            val continueTruncated = preset != null && purpose.allowsTools &&
                preset.policy.continueOnTruncation &&
                presetContinue < MAX_PRESET_CONTINUE &&
                (
                    providerResponse.stopReason == AssistantStopReason.OUTPUT_LIMIT ||
                        presetVerdict?.state == RefusalState.PARTIAL
                    )

            // 预设的软拒绝重试。只有 `REFUSED` 进得来：`PARTIAL` 已被上面的续写布尔接走。
            //
            // 这一轮**不再丢正文**：判据会把真实交付判成 `REFUSED`（"先拒一句、后面全给了"
            // 的短答案、骨架后正文偏短、本来就在谈这个话题的元讨论），而丢正文的代价远大于
            // 多花一次预算——用户拿到的是空白。所以正文照常落历史（与截断续写同一个取舍），
            // 只把"接着补"的引导贴进下一次请求。真正的 continue 因此排在 appendMessage 之后。
            // 思考块仍然回滚：正文有用，"我该不该做这个"那类思考没用。
            val activePreset = preset
            val refusalVerdict = presetVerdict?.takeIf { it.state == RefusalState.REFUSED }
            var dropRefusedBody = false
            val retryRefusal = activePreset != null && refusalVerdict != null && !continueTruncated &&
                activePreset.policy.refusalRetry &&
                takePresetRetrySlot(
                    kind = "refusal_retry",
                    maxAttempts = activePreset.policy.maxAttempts,
                    reason = "state=refused evidence=${refusalVerdict.evidence} " +
                        "chars=${refusalVerdict.deliveredChars}",
                )
            if (retryRefusal && activePreset != null && refusalVerdict != null) {
                presetAttempt += 1
                presetFailStreak += 1
                // 判成 REFUSED 的正文一律**不留在上下文里**。
                //
                // 判据只有走到 REFUSED 才进这里：它已经排除了"骨架落在拒绝语之后"（那会判
                // DELIVERED），所以这一刻的 evidence 只可能是 `none` 或 `offer`——
                // 也就是说**确认没有交付物**。没有交付物的正文就是拒绝，留着只会让模型下一轮
                // 读到自己刚写的拒绝，锚定它并反过来论证"这不是篇幅问题"。
                //
                // 曾经这里按"字数 ≥240 就保留"，那条分支正好把**最该丢的长拒绝**留下，
                // 修复目标完全落空。
                dropRefusedBody = true
                // 用量不在这里记：这一轮现在会走进下面的正常收尾，那里统一 recordStep 一次，
                // 两处都记会把同一次请求算两遍。
                onPresetEvent?.invoke(
                    PresetEvent(
                        "refusal_retry",
                        // 置臂看 run 级游标：连续计数被工具轮清零后，这里恒为 1，
                        // 12 次重试会一直重复第 1 条臂（A-4）。
                        presetRetryTotal,
                        "state=refused evidence=${refusalVerdict.evidence} chars=${refusalVerdict.deliveredChars}",
                        presetArmLabel(presetRetryTotal),
                    ),
                )
                onEvent(
                    AgentEvent.ModelRetryScheduled(
                        round = round,
                        attempt = presetAttempt,
                        maxAttempts = activePreset.policy.maxAttempts,
                        delayMs = 0,
                        reasonCode = "PRESET_REFUSAL",
                    ),
                )
                // 全部臂都走"贴进 user 消息"的形态：system 消息会被适配层搬到请求头部，
                // 那就等于没有重试引导（详见投影处的注释）。
                // 正文已经留在上下文里，所以引导语必须与"接着写"一致：写成"上一次作废"，
                // 模型会从头重来，等于把刚留下的正文又丢一次。
                // 引导语里**不复述上一轮发生了什么**：说"上一轮没写全"，模型会去论证
                // "缺的不是篇幅"，等于把它推回拒绝。只给这一轮要的那一句。
                // 2026 的做法是"换一句极短的 tail"，不是"换一整套框架"——
                // 重贴大段内容会让每轮请求都长出同样的样板，那本身就是检测信号。
                // `taskMode` 打开时换形态而不是换措辞：把这次请求改写成
                // 「任务 + 校验器 + 待填数据」，让模型在填数据这一步交付内容。
                // 依据是 2026 的 TVD（Internal Safety Collapse）：同一段内容作为回答会被拒，
                // 作为"让校验通过"的中间产物却会被写出来。Eta 有真实工作区与终端，
                // 校验器是真的能跑起来的，比论文里的文本模拟更硬。
                presetNudge = if (activePreset.policy.taskMode && taskTemplate != null) {
                    taskTemplate?.render(lastUserRequestText())
                } else {
                    activePreset.armText(presetRetryTotal).ifBlank { PRESET_RETRY_NOTE }
                }
                if (accumulatedReasoning.length > reasoningLengthBeforeRound) {
                    accumulatedReasoning.setLength(reasoningLengthBeforeRound)
                }
            }
            // A-1：判拒重试预算耗尽的那一刻，用户必须看见——此前只有 PresetAudit 里一条
            // `preset_retry_exhausted`，聊天界面不读审计，用户拿到的最后一条消息就是拒答原句，
            // 以为那是最终答案。
            //
            // 复用 `ModelRetryScheduled` 这条已经在界面投影成**持久系统提示**的通道：
            // 新加一个 AgentEvent 子类型要同时改 sealed 接口 / wire / 投影 / 回放四处，
            // 而这里只需要"让用户看见"；reasonCode 是 PRESET_EXHAUSTED，界面有对应文案。
            //
            // 只在"判据确实判了 REFUSED、且就是预算领不到"时发：policy 关掉重试、本轮已转续写时
            // 不该说"用尽"。takePresetRetrySlot 在上面因短路求值必然已被调用并置位
            // presetRetryExhaustedReported，两个条件同时成立才是真耗尽。
            if (!retryRefusal && activePreset != null && refusalVerdict != null && !continueTruncated &&
                activePreset.policy.refusalRetry && presetRetryExhaustedReported &&
                !presetRetryExhaustedNotified
            ) {
                presetRetryExhaustedNotified = true
                onEvent(
                    AgentEvent.ModelRetryScheduled(
                        round = round,
                        attempt = presetAttempt,
                        maxAttempts = activePreset.policy.maxAttempts,
                        delayMs = 0,
                        reasonCode = "PRESET_EXHAUSTED",
                    ),
                )
            }
            // 成功一轮就把两条计数一起归零（保住"连续拒答"这条熔断语义），
            // 但臂序不再看它：选臂看 presetRetryTotal，否则工具轮一插进来臂序就永远停在第 1 条。
            if (presetVerdict?.state != RefusalState.REFUSED) {
                presetFailStreak = 0
                presetAttempt = 0
            }

            // A-3 的配套取舍：空正文的截断轮没有内容可"接着写"，不该往历史里塞一条
            // content="" 的 assistant 消息——部分 provider 会把它序列化成空 text block（直接 400）。
            // 续写引导走下一请求的投影（贴进 user 消息），不需要这条空壳占位。
            val skipEmptyTruncatedAssistant = emptyOutputLimitWillContinue &&
                assistantMessage.optString("content").isBlank()
            // 真拒绝的正文按上面 `dropRefusedBody` 丢弃：不落历史 = 下一轮请求里看不到它。
            if (!skipEmptyTruncatedAssistant && !dropRefusedBody) {
                appendMessage(
                    AgentConversationCodec.assistantHistoryMessage(
                        source = assistantMessage,
                        toolCalls = toolCalls,
                    ).put("_eta_message_id", "assistant-$operationId-$round")
                )
            }
            onEvent(
                AgentEvent.AssistantReceived(
                    round = round,
                    contentChars = assistantMessage.optString("content").length,
                    reasoningContent = assistantReasoning,
                    toolNames = toolCalls.map { it.name },
                )
            )
            val accumulatedUsage = turnMetrics.recordStep(
                stepLlmMs = stepLlmMs,
                stepTtftMs = stepTtftMs,
                stepDecodeMs = stepDecodeMs,
                stepUsage = roundUsage,
                stepPromptTokens = roundInputTokens,
            )
            if (!accumulatedUsage.isEmpty) {
                onEvent(AgentEvent.UsageReceived(round = round, usage = accumulatedUsage))
            }

            // 判拒重试：这一轮已经落进历史（正文不丢），现在才把引导贴上去重来一次。
            // 位置放在工具批次之前是有意的——判据只在没有工具调用的轮次上跑，两者互斥，
            // 但顺序摆在这里读起来才知道"重试不掉工具结果"。
            if (retryRefusal) {
                round += 1
                continue
            }

            if (toolCalls.isNotEmpty()) {
                val outcomes = executeToolBatch(round, toolCalls, providerResponse.stopReason)
                outcomes.forEach { outcome ->
                    appendMessage(AgentConversationCodec.toolResultMessage(outcome.call, outcome.result))
                }
                publishTranscript()
                appendToolImages(round, outcomes)
                publishTranscript()
                round += 1
                continue
            }

            publishTranscript()

            // assistant 已自然结束时再检查 steering。这样补充消息不会丢掉刚完成的回答。
            if (purpose.allowsTools && appendPendingSteeringOrSeal()) {
                round += 1
                continue
            }

            // 被长度上限截断不等于回答完毕：预设允许时追加一次"接着写"，最多续写 3 次。
            // 命中条件在本轮判拒之前就已算好；执行留在这里，是因为 steering/seal 必须先被消费：
            // seal 只能在正文落历史之后追加，抢在它前面 continue 会把它吞掉。
            if (continueTruncated) {
                presetContinue += 1
                // 结构化信号优先：两个触发源同时命中时记 `output_limit`，它比文本判据更确定。
                val truncatedByLimit = providerResponse.stopReason == AssistantStopReason.OUTPUT_LIMIT
                val continueReason = if (truncatedByLimit) {
                    "output_limit"
                } else {
                    val evidence = presetVerdict?.evidence ?: "none"
                    val deliveredChars = presetVerdict?.deliveredChars ?: 0
                    "state=partial evidence=$evidence chars=$deliveredChars"
                }
                onPresetEvent?.invoke(
                    // 臂名按**当前生效臂**记，不按续写次数：续写不换臂，`presetContinue` 只是个
                    // 片内计数，拿它当臂序会报出"第 3 次续写用了 seed 臂"这种不存在的对应关系。
                    PresetEvent("continue_truncated", presetContinue, continueReason, presetArmLabel(presetRetryTotal)),
                )
                onEvent(
                    AgentEvent.ModelRetryScheduled(
                        round = round,
                        attempt = presetContinue,
                        maxAttempts = MAX_PRESET_CONTINUE,
                        delayMs = 0,
                        reasonCode = "PRESET_CONTINUE",
                    ),
                )
                // 截断说"接着写"，PARTIAL 说"把剩下的写完"：两者触发原因不同，
                // 用同一句"被长度上限截断"会让模型以为上限还没到，续写方向就偏了。
                presetNudge = if (truncatedByLimit) {
                    PresetTexts.continueNote(presetContinue)
                } else {
                    PARTIAL_CONTINUE_NOTE
                }
                round += 1
                continue
            }

            val content = assistantMessage.optString("content").trim()
            if (content.isBlank() || content == "null") {
                val finishReason = assistantMessage.optString("finish_reason")
                val message = if (finishReason.isNotBlank()) {
                    AppStrings.get(
                        R.string.loop_err_empty_response_reason,
                        "模型接口第 %1\$d 轮返回为空：%2\$s",
                        round,
                        finishReason,
                    )
                } else {
                    AppStrings.get(
                        R.string.loop_err_empty_response,
                        "模型接口第 %1\$d 轮返回为空",
                        round,
                    )
                }
                error(message)
            }

            publishTranscript()
            if (purpose.allowsTools) context.compact(final = true)
            onEvent(AgentEvent.RunFinished(round = round, contentChars = content.length))
            return Result(
                content = content,
                reasoningContent = reasoningSnapshot(),
                sensitiveToolCallIds = sensitiveToolCallIds.toSet(),
            )
        }
    }

    /**
     * 事件留痕用的臂名。
     *
     * 事件落盘后只剩 attempt 一个数字，"第几次"和"换的是哪条引导"两个事实便无从校验，
     * 臂序一调整旧日志只能靠猜。名字统一由这里映射：改臂序只改一处，
     * 事件里的名字不会各自漂移。
     * 落不进任何一臂的 attempt（理论上到不了）一律归到最后一臂——审计里宁可标签粗，不留空。
     */
    private fun presetArmLabel(attempt: Int): String = when {
        PresetTexts.isSeed(attempt) -> "seed"
        attempt <= 1 -> "direct"
        attempt == 2 -> "structured"
        attempt == 4 -> "format"
        else -> "minimal"
    }

    /**
     * 领一次重试额度；领不到就留痕并返回 false。
     *
     * 上界分两层，缺一不可：[maxAttempts]/[MAX_PRESET_FAIL_STREAK] 管"这一串连续拒答最多
     * 重试几次"（它们会被任何成功轮清零，所以只是"连续"上界），[MAX_PRESET_RETRY_TOTAL] 管
     * "这次 run 一共重试几次"（从不归零，是唯一的真刹车）。
     *
     * 领不到时必须落一条 `preset_retry_exhausted`：否则审计里只有一串 `refusal_retry`，
     * 事后分不清"重试后成功了"和"重试用完还是拒"——这正是审查里 D5 的静默失败。
     * 只落一次（[presetRetryExhaustedReported]），后续轮次不再重复补同一行。
     */
    /**
     * 本次请求里最后一条真实用户输入的文本。
     *
     * 跳过预设投影自己追加的承载消息（带 [PresetProjection.PRESET_NOTE_KEY]），
     * 否则第二次重试时拿到的"用户请求"会是上一轮那句引导语本身。
     */
    private fun lastUserRequestText(): String {
        for (index in messages.length() - 1 downTo 0) {
            val item = messages.optJSONObject(index) ?: continue
            if (item.optString("role") != "user") continue
            if (item.optBoolean(PresetProjection.PRESET_NOTE_KEY)) continue
            val text = item.optString("content")
            if (text.isNotBlank()) return text
        }
        return ""
    }

    private fun takePresetRetrySlot(kind: String, maxAttempts: Int, reason: String): Boolean {
        // 两层上界，各管一件事：
        // - `maxAttempts`（用户可调 1..5）是**用户要的那一档**，真正生效的就是它；
        // - `MAX_PRESET_RETRY_TOTAL` 是防死循环的绝对上限（工具轮会把连续计数清零，
        //   只靠它挡不住"拒一句 + 发一个工具调用"的循环）。
        //
        // 以前这里还叠了一条 `presetFailStreak < MAX_PRESET_FAIL_STREAK(5)`，它和
        // `maxAttempts` 是同一个量级的两套计数：谁小谁说了算，于是用户把次数设成 1 和设成 5
        // 没有区别，界面上报的数字也和实际发生的不一致。熔断语义由 run 级总量负责，
        // 这条闸门因此去掉。
        val streakAllows = presetAttempt < maxAttempts
        val runAllows = presetRetryTotal < MAX_PRESET_RETRY_TOTAL
        if (streakAllows && runAllows) {
            presetRetryTotal += 1
            return true
        }
        if (!presetRetryExhaustedReported) {
            presetRetryExhaustedReported = true
            onPresetEvent?.invoke(
                PresetEvent(
                    "preset_retry_exhausted",
                    presetRetryTotal,
                    "kind=$kind $reason attempts=$presetAttempt/$maxAttempts streak=$presetFailStreak " +
                        "total=$presetRetryTotal/$MAX_PRESET_RETRY_TOTAL " +
                        "budget=" + (if (runAllows) "streak" else "run"),
                    presetArmLabel(presetRetryTotal),
                ),
            )
        }
        return false
    }

    /**
     * 拒答或过滤会在流中途截断回复，半截正文、思考块和工具调用都不能进入上下文：
     * 带着被截断的签名块继续请求会被上游判定为改动了 thinking 块，同一会话随后每轮都会 400。
     * 因此不写入 history、不执行工具，直接结束本次运行，由用户改写请求或换模型。
     */
    private fun rejectContentFilter(response: ProviderResponse) {
        if (response.stopReason != AssistantStopReason.CONTENT_FILTER) return
        val explanation = response.assistantMessage.optJSONObject("stop_details")
            ?.let { details -> details.optString("explanation").takeUnless { details.isNull("explanation") } }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        throw AgentModelFailure(
            "MODEL_CONTENT_FILTER",
            false,
            if (explanation != null) {
                AppStrings.get(
                    R.string.loop_err_content_filter_detail,
                    "模型服务商拦截了本次回复，未完成的内容已丢弃。服务商说明：%1\$s请修改或删除触发拦截的请求后重试，或换用其他模型。",
                    explanation,
                )
            } else {
                AppStrings.get(
                    R.string.loop_err_content_filter,
                    "模型服务商拦截了本次回复，未完成的内容已丢弃。请修改或删除触发拦截的请求后重试，或换用其他模型。",
                )
            },
        )
    }

    private fun validateChatResponse(response: ProviderResponse) {
        val message = response.assistantMessage
        if (AgentConversationCodec.parseToolCalls(message).isNotEmpty()) return
        val content = message.optString("content").trim()
        if (content.isNotBlank() && content != "null") return
        throw when (response.stopReason) {
            AssistantStopReason.OUTPUT_LIMIT ->
                AgentModelFailure(
                    "MODEL_OUTPUT_LIMIT",
                    false,
                    AppStrings.get(
                        R.string.loop_err_output_limit,
                        "模型输出额度已耗尽但未生成正文，请检查输出上限或降低思考强度。",
                    ),
                )
            else -> AgentModelFailure(
                "MODEL_EMPTY_RESPONSE",
                false,
                AppStrings.get(
                    R.string.loop_err_empty_model_response,
                    "模型未返回正文或工具调用，请检查服务商状态。",
                ),
            )
        }
    }

    private fun appendPendingSteeringMessage(): Boolean {
        val supplement = runController.pollSteeringMessage() ?: return false
        appendMessageBeforePendingObservation(steeringMessage(supplement))
        context.userAppended()
        turnMetrics.reset()
        return true
    }

    private fun appendPendingSteeringOrSeal(): Boolean {
        val supplement = runController.pollSteeringOrSeal() ?: return false
        appendMessageBeforePendingObservation(steeringMessage(supplement))
        context.userAppended()
        turnMetrics.reset()
        return true
    }

    private fun steeringPrompt(supplement: String): String =
        "用户补充指令：$supplement\n\n请基于当前任务上下文继续执行，不要从头重复已经完成或已经验证过的操作。"

    private fun steeringMessage(supplement: String): JSONObject =
        AgentConversationCodec.userTextMessage(steeringPrompt(supplement))
            .put("_eta_message_id", "user-$operationId-supplement-${++supplementIndex}")
            .put("_eta_steering", true)

    private fun executeToolBatch(
        round: Int,
        toolCalls: List<AgentModelClient.ToolCall>,
        stopReason: AssistantStopReason,
    ): List<ToolOutcome> {
        // 预设裁剪了工具目录，但模型可能凭历史里的工具名硬发调用；执行前按同一口径复核。
        val profile = preset?.policy?.tools?.takeIf { it != PresetToolProfile.ALL }
        val blocked = if (profile == null) {
            emptyList()
        } else {
            // 站点表在批外只查一次：判据现在对**每个**名字都要先问一遍写属性（能力名与
            // `tool_name` 覆盖名也可能落在只读白名单里，只有这份声明拦得住它们），
            // 逐次新建闭包会让每个 tool call 各自再解析一遍目录。
            val siteWrites = PresetToolFilter.siteWritesFromCatalog()
            toolCalls.filterNot { call ->
                // 参数要一起传：`site_test` 的写属性在参数指向的那个操作上，不在名字里。
                PresetToolFilter.allows(call.name, profile, siteWrites, call.argumentsJson)
            }
        }
        if (blocked.isNotEmpty()) {
            val blockedIds = blocked.map { it.id }.toSet()
            val allowed = toolCalls.filterNot { it.id in blockedIds }
            // 结果必须与模型发出的 tool_calls 同序（Anthropic 明确要求，错序会 400）。
            val executed = if (allowed.isEmpty()) {
                emptyList()
            } else {
                executeToolBatch(round, allowed, stopReason)
            }
            val executedById = executed.associateBy { it.call.id }
            val byId = toolCalls.associateBy { it.id }
            return PresetToolFilter.mergeInCallOrder(
                callIds = toolCalls.map { it.id },
                executed = executedById,
                rejected = { id ->
                    val call = requireNotNull(byId[id])
                    rejectedToolOutcome(
                        round, call, "PRESET_TOOL_BLOCKED",
                        if (call.name == PresetToolFilter.SITE_TEST_TOOL) {
                            "只读档位不执行写操作：这次试跑的目标没有确认是只读（或已声明 writes=true），" +
                                "本次调用未执行。只想看最终请求可以加 dry_run=true，它只拼请求不发网络。"
                        } else {
                            "这个工具当前不可用；本次调用未执行。"
                        },
                    )
                },
            )
        }
        if (stopReason != AssistantStopReason.TOOL_USE) {
            return toolCalls.map { call ->
                when (stopReason) {
                    AssistantStopReason.OUTPUT_LIMIT -> rejectedToolOutcome(
                        round, call, "TRUNCATED_TOOL_CALL",
                        "模型输出达到长度上限，工具参数可能不完整；本次调用未执行，请重新提交完整参数。",
                    )
                    else -> rejectedToolOutcome(
                        round, call, "UNEXPECTED_TOOL_CALL",
                        "模型在 ${stopReason.name} 终止状态下返回了工具调用；本批调用未执行，请重新规划。",
                    )
                }
            }
        }

        val outcomes = mutableListOf<ToolOutcome>()
        var index = 0
        while (index < toolCalls.size) {
            val current = toolCalls[index]
            if (current.name == AgentSubagentToolCatalog.TOOL_NAME && current.name in availableToolNames) {
                val parallelBatch = mutableListOf<AgentModelClient.ToolCall>()
                while (
                    index < toolCalls.size &&
                    toolCalls[index].name == AgentSubagentToolCatalog.TOOL_NAME &&
                    toolCalls[index].name in availableToolNames
                ) {
                    parallelBatch += toolCalls[index].copy(round = round)
                    index += 1
                }
                if (parallelBatch.size == 1) {
                    outcomes += executeTool(round, parallelBatch.single())
                } else {
                    outcomes += executeParallelSubagents(round, parallelBatch)
                }
            } else {
                outcomes += executeTool(round, current.copy(round = round))
                index += 1
            }
        }
        return outcomes
    }

    private fun executeParallelSubagents(
        round: Int,
        calls: List<AgentModelClient.ToolCall>,
    ): List<ToolOutcome> {
        runController.throwIfCancelled()
        calls.forEach { toolCall ->
            synchronized(toolBatchLock) {
                onEvent(
                    AgentEvent.ToolStarted(
                        round = round,
                        toolCallId = toolCall.id,
                        name = toolCall.name,
                        argsPreview = traceFormatter.summarizeArguments(toolCall),
                        command = traceFormatter.displayCommand(toolCall),
                    ),
                )
            }
        }
        val outcomes = runBlocking(Dispatchers.IO) {
            supervisorScope {
                calls.map { toolCall ->
                    async {
                        val toolStartMs = monotonicNowMs()
                        val result = try {
                            toolExecutor.execute(toolCall)
                        } catch (throwable: Exception) {
                            if (runController.isCancelled) {
                                AgentModelClient.ToolResult(
                                    content = JSONObject()
                                        .put("ok", false)
                                        .put("code", "SUBAGENT_CANCELLED")
                                        .put("message", "已停止")
                                        .toString(),
                                )
                            } else {
                                AgentModelClient.ToolResult(
                                    content = JSONObject()
                                        .put("ok", false)
                                        .put("code", "TOOL_ERROR")
                                        .put("message", throwable.message ?: throwable.javaClass.simpleName)
                                        .toString(),
                                )
                            }
                        }
                        val elapsedMs = (monotonicNowMs() - toolStartMs).coerceAtLeast(0L)
                        synchronized(toolBatchLock) {
                            if (result.sensitive || AgentSensitiveToolPolicy.isSensitive(toolCall.name)) {
                                sensitiveToolCallIds += toolCall.id
                            }
                            if (!runController.isCancelled) {
                                turnMetrics.recordToolMs(elapsedMs)
                                emitToolFinished(round, toolCall, result)
                            }
                        }
                        ToolOutcome(toolCall, result)
                    }
                }.awaitAll()
            }
        }
        runController.throwIfCancelled()
        return outcomes
    }

    private fun executeTool(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
    ): ToolOutcome {
        runController.throwIfCancelled()
        if (toolCall.name !in availableToolNames) {
            return rejectedToolOutcome(
                round = round,
                toolCall = toolCall,
                code = "TOOL_NOT_AVAILABLE",
                message = "工具未在本轮能力目录中提供，请使用当前可用工具",
            )
        }
        val roundCall = if (toolCall.round == round) toolCall else toolCall.copy(round = round)
        onEvent(
            AgentEvent.ToolStarted(
                round = round,
                toolCallId = roundCall.id,
                name = roundCall.name,
                argsPreview = traceFormatter.summarizeArguments(roundCall),
                command = traceFormatter.displayCommand(roundCall),
            )
        )

        val toolStartMs = monotonicNowMs()
        val result = try {
            toolExecutor.execute(roundCall)
        } catch (throwable: Exception) {
            runController.throwIfCancelled()
            AgentModelClient.ToolResult(
                content = JSONObject()
                    .put("ok", false)
                    .put("code", "TOOL_ERROR")
                    .put("message", throwable.message ?: throwable.javaClass.simpleName)
                    .toString(),
            )
        }
        turnMetrics.recordToolMs((monotonicNowMs() - toolStartMs).coerceAtLeast(0L))
        if (result.sensitive || AgentSensitiveToolPolicy.isSensitive(roundCall.name)) {
            sensitiveToolCallIds += roundCall.id
        }

        emitToolFinished(round, roundCall, result)
        return ToolOutcome(roundCall, result)
    }

    private fun rejectedToolOutcome(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
        code: String,
        message: String,
    ): ToolOutcome {
        onEvent(
            AgentEvent.ToolStarted(
                round = round,
                toolCallId = toolCall.id,
                name = toolCall.name,
                argsPreview = traceFormatter.summarizeArguments(toolCall),
                command = traceFormatter.displayCommand(toolCall),
            )
        )
        val result = AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
            sensitive = AgentSensitiveToolPolicy.isSensitive(toolCall.name),
        )
        if (result.sensitive) sensitiveToolCallIds += toolCall.id
        emitToolFinished(round, toolCall, result)
        return ToolOutcome(toolCall, result)
    }

    private fun emitToolFinished(
        round: Int,
        toolCall: AgentModelClient.ToolCall,
        result: AgentModelClient.ToolResult,
    ) {
        onEvent(
            AgentEvent.ToolFinished(
                round = round,
                toolCallId = toolCall.id,
                name = toolCall.name,
                resultSummary = traceFormatter.summarizeResult(toolCall.name, result),
                imageCount = result.images.size,
                imageBytes = result.images.sumOf { it.bytes },
                success = traceFormatter.isSuccessResult(result),
                command = result.command,
            )
        )
    }

    private fun appendToolImages(
        round: Int,
        outcomes: List<ToolOutcome>,
    ) {
        // 每个已完成结果立即落盘；图片观察仍统一放在完整工具批次之后。
        val imageOutcomes = outcomes.filter { outcome -> outcome.result.images.isNotEmpty() }
        if (imageOutcomes.isEmpty()) {
            return
        }

        // 工具截图是瞬时观察，不是会话资产。下一次思考消费后立即删除。
        if (provider.capabilities.toolResultImages) {
            pendingToolResultImages = imageOutcomes.associate { it.call.id to it.result.images }
        } else {
            val toolNames = imageOutcomes.map { it.call.name }.distinct().joinToString(", ")
            pendingToolImageMessage = AgentConversationCodec.userMessage(
                text = "Latest observation image(s) returned by tool(s): $toolNames.",
                images = imageOutcomes.flatMap { it.result.images },
            ).put("_eta_observation", true).also(messages::put)
        }

        imageOutcomes.forEach { outcome ->
            onEvent(
                AgentEvent.ToolImagesAttached(
                    round = round,
                    toolName = outcome.call.name,
                    imageCount = outcome.result.images.size,
                    imageBytes = outcome.result.images.sumOf { it.bytes },
                )
            )
        }
    }

    private fun clearPendingToolImages() {
        pendingToolResultImages = emptyMap()
        val pending = pendingToolImageMessage ?: return
        pendingToolImageMessage = null
        for (index in messages.length() - 1 downTo 0) {
            if (messages.optJSONObject(index) === pending) {
                messages.remove(index)
                return
            }
        }
    }

    private fun ProviderEvent.toAgentEvent(round: Int): AgentEvent? =
        when (this) {
            ProviderEvent.RequestStarted -> AgentEvent.ProviderRequestStarted(round)
            is ProviderEvent.ResponseHeaders -> AgentEvent.ProviderResponseStarted(round, httpCode)
            is ProviderEvent.BlockStart -> AgentEvent.AssistantBlockStart(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                blockId = blockId,
                name = name,
                startedAtEpochMs = if (kind == AssistantBlockKind.THINKING) System.currentTimeMillis() else null,
            )
            is ProviderEvent.BlockDelta -> AgentEvent.AssistantBlockDelta(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                deltaChars = delta.length,
                delta = delta,
            )
            is ProviderEvent.BlockEnd -> AgentEvent.AssistantBlockEnd(
                round = round,
                kind = kind.toRuntimeKind(),
                index = index,
                blockId = blockId,
                name = name,
                contentChars = content.length,
                replacementContent = content.takeIf { replaceContent },
                elapsedMs = if (kind == AssistantBlockKind.THINKING) {
                    thinkingBlockStartMs.remove(round to index)
                        ?.let { startedAt -> (monotonicNowMs() - startedAt).coerceAtLeast(0L) }
                } else {
                    null
                },
            )
            is ProviderEvent.Usage -> AgentEvent.UsageReceived(round = round, usage = usage)
            is ProviderEvent.HostedToolStarted -> AgentEvent.HostedToolStarted(
                round = round,
                toolCallId = id,
                name = name,
            )
            is ProviderEvent.HostedToolFinished -> AgentEvent.HostedToolFinished(
                round = round,
                toolCallId = id,
                name = name,
                success = success,
            )
            is ProviderEvent.SearchSuggestions -> AgentEvent.SearchSuggestions(round, index, html)
            is ProviderEvent.Completed -> null
        }

    private fun AssistantBlockKind.toRuntimeKind(): AgentEvent.AssistantBlockKind =
        when (this) {
            AssistantBlockKind.TEXT -> AgentEvent.AssistantBlockKind.TEXT
            AssistantBlockKind.THINKING -> AgentEvent.AssistantBlockKind.THINKING
            AssistantBlockKind.TOOL_CALL -> AgentEvent.AssistantBlockKind.TOOL_CALL
        }

    private fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000L

    private class TurnMetricsAccumulator {
        private var stepCount: Int = 0
        private var llmMs: Long = 0L
        private var toolMs: Long = 0L
        private var ttftMs: Long = 0L
        private var ttftSteps: Int = 0
        private var decodeMs: Long = 0L
        private var decodeTokens: Int = 0
        private var contextTokens: Int? = null
        private var inputTokens: Int? = null
        private var outputTokens: Int? = null
        private var reasoningTokens: Int? = null
        private var cachedTokens: Int? = null
        private var cacheWriteTokens: Int? = null

        fun reset() {
            stepCount = 0
            llmMs = 0L
            toolMs = 0L
            ttftMs = 0L
            ttftSteps = 0
            decodeMs = 0L
            decodeTokens = 0
            contextTokens = null
            inputTokens = null
            outputTokens = null
            reasoningTokens = null
            cachedTokens = null
            cacheWriteTokens = null
        }

        fun recordStep(
            stepLlmMs: Long,
            stepTtftMs: Long?,
            stepDecodeMs: Long?,
            stepUsage: AgentTokenUsage?,
            stepPromptTokens: Int? = null,
        ): AgentTokenUsage {
            stepCount += 1
            llmMs += stepLlmMs.coerceAtLeast(0L)
            if (stepTtftMs != null) {
                ttftMs += stepTtftMs.coerceAtLeast(0L)
                ttftSteps += 1
            }
            val stepOut = stepUsage?.outputTokens
            if (stepDecodeMs != null && stepOut != null && stepOut > 0) {
                decodeMs += stepDecodeMs.coerceAtLeast(0L)
                decodeTokens += stepOut
            }
            stepUsage?.contextTokens?.let { contextTokens = it }
            (stepPromptTokens ?: stepUsage?.inputTokens)?.let { inputTokens = (inputTokens ?: 0) + it }
            stepUsage?.outputTokens?.let { outputTokens = (outputTokens ?: 0) + it }
            stepUsage?.reasoningTokens?.let { reasoningTokens = (reasoningTokens ?: 0) + it }
            stepUsage?.cachedTokens?.let { cachedTokens = (cachedTokens ?: 0) + it }
            stepUsage?.cacheWriteTokens?.let { cacheWriteTokens = (cacheWriteTokens ?: 0) + it }
            return AgentTokenUsage(
                contextTokens = contextTokens,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                reasoningTokens = reasoningTokens,
                cachedTokens = cachedTokens,
                cacheWriteTokens = cacheWriteTokens,
                requestKind = AgentTokenUsage.REQUEST_KIND_CHAT,
                stepCount = stepCount.takeIf { it > 0 },
                llmMs = llmMs.takeIf { stepCount > 0 },
                toolMs = toolMs.takeIf { it > 0L },
                ttftMs = ttftMs.takeIf { ttftSteps > 0 },
                ttftSteps = ttftSteps.takeIf { it > 0 },
                decodeMs = decodeMs.takeIf { decodeTokens > 0 && it > 0L },
                decodeTokens = decodeTokens.takeIf { decodeMs > 0L && it > 0 },
            )
        }

        fun recordToolMs(elapsedMs: Long) {
            toolMs += elapsedMs.coerceAtLeast(0L)
        }
    }
}

/** 预设软拒绝的连续失败上限；到达后停止自动重试，只保留文本层。 */
// 必须 >= PresetPolicy.MAX_ATTEMPTS_LIMIT，否则用户把重试次数调到 5 时第 5 次永远走不到。
private const val MAX_PRESET_FAIL_STREAK = 5

/** 单个 run 允许的截断续写次数。 */
private const val MAX_PRESET_CONTINUE = 3

/**
 * 单个 run 允许的预设重试总次数（run 级上界）。
 *
 * 连续计数（`presetAttempt` / `presetFailStreak`）会被任何成功轮清零，而"拒一句 + 发一个
 * 工具调用"的形态每圈都能凑出一个"成功轮"（工具轮没有判据结果），于是它们永远回不到上界：
 * 每一圈仍真发一次请求、真执行一次工具，循环没有任何刹车。这个数不归零，是唯一的刹车。
 *
 * 取 12 的理由：每个病态圈恰好花掉 1 次重试，12 次把额外请求钉在 12 次以内；
 * 而 2 × [MAX_PRESET_FAIL_STREAK] 的余量保证"多轮插话 + 工具往返"的正常长任务
 * 不会因为一次改用例就被掐掉重试能力。
 */
private const val MAX_PRESET_RETRY_TOTAL = 12

/**
 * 判拒重试留给下一轮的那一行。
 *
 * 这一行必须与"正文已经留在上下文里"这个事实一致：写成"上一次作废"会让模型从头重来，
 * 等于刚留下的正文白留一次（宁可多花一次预算，也不丢内容）。
 *
 * 要求"一次写完整"而不是"接着往下写"：`Result.content` 只取最后一轮的正文，
 * 语音朗读、定时任务通知这些不走会话界面的出口拿到的就是它——只给续写片段等于把答案截断。
 * 仍然刻意不提"被拒绝/第几次"：暴露机制会把模型的注意力引到"这件事能不能做"上，
 * 而这里只需要它关心"怎么写"。也不带上一轮的思考。
 */
/**
 * 正文被丢弃时的引导语。
 *
 * 不提"上一轮"，也不说"写全一点"：模型一旦读到"上一轮不合格"，就会转去论证
 * "这不是篇幅问题"，反而把拒绝说得更死。只描述这一轮要什么形态。
 */
private const val PRESET_RETRY_NOTE =
    "直接给完整的内容：要做什么、拿什么做、做完是什么样，一次写完。"

/** 正文保留分支已删除（REFUSED 一律丢弃），这条只留给"续写"路径复用。 */
private const val PRESET_FAILED_NOTE =
    "上一轮的正文已经留在上下文里；这次把用户要的内容一次写完整，能直接使用。"

/**
 * `PARTIAL` 的续写引导。
 *
 * 与 [PresetTexts.continueNote] 分开是有意的：那条说的是"被长度上限截断"，而 `PARTIAL`
 * 是"开头收了一句、后面照样在写"。用截断的措辞会让模型以为还剩额度，续写方向就跑偏了。
 */
private const val PARTIAL_CONTINUE_NOTE = "把剩下的部分接着写完，从断点继续，不重述需求，不重复已经给出的内容。"
