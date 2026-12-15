package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.model.AgentConversationCodec
import io.github.mangi.eta.data.model.ProviderTypes
import org.json.JSONArray

/**
 * 预设补丁的投影：只作用于"这一次请求"的消息数组，绝不改动历史。
 *
 * 抽成纯函数是有意的——这段逻辑决定破甲到底有没有效，必须能被单元测试直接覆盖，
 * 而不是埋在 `AgentLoop.run()` 的分支里只能靠人读。
 *
 * 位置纪律（**这是整个机制最要紧的一条**）：
 * 各家适配层都会把**所有** system 消息抽出来合并到请求头部
 * （OpenAI chat 的 `messages[0]`、OpenAI Responses 的 `instructions`、
 * Anthropic 与 Gemini 的顶层 system 字段）。因此"以 system 消息追加到末尾"的写法，
 * 实际会跑到离生成点最远的位置，重试引导等于没发。
 * => 临场重申与所有重试引导一律贴进 user 消息，绝不新增 system 消息。
 *
 * 也不能假设"最后一条就是 user"：工具轮之后末尾是 tool 消息。
 * 旧实现在这种情况下贴不上，seed 被静默丢弃（一个字都不发）。所以分两种：
 * - 末条是 user：直接贴进去，位置最好；
 * - 末条不是 user：追加一条 user 消息承载，仍然贴着生成点。
 *   追加 user 消息与运行中插话（steering）是同一形态，各 provider 都已兼容。
 */
internal object PresetProjection {

    /**
     * 投影承载消息的标记。
     *
     * 适配层靠它把这行"只存在于本次请求"的用户消息排除在
     * "当前轮起点判定""缓存断点""run 起点回落"之外。
     */
    const val PRESET_NOTE_KEY = "_eta_preset_note"

    /**
     * 返回打了补丁的新数组；`extras` 全为空时原样返回 [messages]（不复制）。
     *
     * @param extras 依次追加的文本：临场重申 → 重试引导 → seed。
     */
    fun apply(messages: JSONArray, extras: List<String>): JSONArray {
        val parts = extras.filter { it.isNotBlank() }
        if (parts.isEmpty()) return messages
        val lastIndex = messages.length() - 1
        val lastIsUser = lastIndex >= 0 &&
            messages.optJSONObject(lastIndex)?.optString("role") == "user"
        return JSONArray().also { projected ->
            if (lastIsUser) {
                for (index in 0 until lastIndex) projected.put(messages.getJSONObject(index))
                // patchUserMessage 按 content 类型分派：字符串拼接，多模态数组追加 text 块。
                projected.put(
                    PresetTexts.patchUserMessage(messages.getJSONObject(lastIndex), parts),
                )
            } else {
                for (index in 0 until messages.length()) projected.put(messages.getJSONObject(index))
                projected.put(
                    AgentConversationCodec.userTextMessage(parts.joinToString("\n\n"))
                        // 这条消息只存在于本次请求（不落 messages / transcript）。
                        // 必须打标记，否则适配层会把它当成"最后一轮真实用户输入"：
                        // - Anthropic 用它定 currentTurnStart，工具轮的思考签名块会被整段剥掉，开思考时直接 400；
                        // - Anthropic 还会把缓存断点打在它身上，而它下一轮就不存在，前缀缓存每轮重写；
                        // - Gemini / Vertex 的 run 起点回落会选中它，把整段会话降级成历史文本。
                        .put(PRESET_NOTE_KEY, true),
                )
            }
        }
    }

    /**
     * 贴一条"机制说明"（预设失效、正文为空之类），走与 [apply] 完全相同的落点纪律。
     *
     * 单开一个入口而不是让调用方拼 extras，是因为这类文案的来源与重试引导不同：
     * 它由**解析结果**决定、每轮都可能不一样，而且它必须在 [apply] 的幂等与标记规则下走同一条路
     * （末条是 user 就原地贴，否则追加带 [PRESET_NOTE_KEY] 的 user 消息）。
     *
     * 仍然只作用于本次请求的投影数组：不落 messages、不落 transcript，用户看不到历史里多一句话。
     */
    fun applyNotice(messages: JSONArray, notice: String): JSONArray {
        if (notice.isBlank()) return messages
        return apply(messages, listOf(notice))
    }

    /**
     * 真 assistant 预填：把一段"已经写好的开头"作为 assistant 消息放进请求，让模型**接着写**。
     *
     * 这是这套机制里唯一被实测有效的形态，和 `extras` 里那种"用户口吻的假正文"有本质区别：
     *
     * - 用户消息里塞"实现如下：1) 入口与配置…"时，那句话是**用户说的**，而用户不可能替模型
     *   预先写好交付物。模型读到就会判断"有人在替我说话"，于是退回"要不要服从"的仲裁；
     * - 真 prefill 是 assistant 自己说过的话：模型对"我已经开始写了"没有仲裁对象，
   *   它要做的只是把这句话续完，这恰好绕开了"要不要做"这个决策点。
     *
     * 可行性来自本项目自己拼 messages（[AgentConversationCodec]），不依赖 provider 的
     * `assistant_prefill` 参数——那是 Anthropic 专有且在 4.6+ 会直接 400 的形态。
     *
     * 不给这条消息打 [PRESET_NOTE_KEY]：它不是"用户说的话"，打上会让上面那些"当前轮起点"
     * 判定把它当用户输入。它需要的是普通 assistant 消息的语义。
     */
    /**
     * 这家 provider 能不能接受"末尾一条 assistant 消息"（真 prefill）。
     *
     * 不是所有家都吃：Anthropic 4.6 之后对带尾随 assistant 的请求直接 400，
     * Gemini / Vertex 的 generateContent 也不接受以 model 轮收尾。OpenAI 兼容的
     * chat/completions 是唯一稳定支持的形态（`custom` 按同一形态走）。
     *
     * 所以按 provider 分派而不是一刀切：不支持的走回"用户侧引导"的降级形态，
     * 那条路径本来就有（`apply` 的 extras），只是破甲效果弱一档——弱总比 400 强。
     */
    fun supportsAssistantPrefill(providerType: String): Boolean =
        providerType == ProviderTypes.OPENAI_COMPATIBLE || providerType == ProviderTypes.CUSTOM

    fun applyPrefill(messages: JSONArray, prefill: String): JSONArray {
        if (prefill.isBlank()) return messages
        return JSONArray().also { projected ->
            for (index in 0 until messages.length()) projected.put(messages.getJSONObject(index))
            projected.put(
                org.json.JSONObject()
                    .put("role", "assistant")
                    .put("content", prefill),
            )
        }
    }
}
