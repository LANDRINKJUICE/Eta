package io.github.mangi.eta.agent.preset

import android.content.Context

/**
 * 把"会话绑定 / 入参"解析成一次 run 的预设。
 *
 * 规则，任一条不满足就返回 null（= 完全按原生行为跑）：
 * 1. 显式传入的 id 优先，其次是会话绑定，最后是"默认预设"；
 * 2. 绑定值为 `off` 表示"这个会话显式关闭"，不再回落到默认预设；
 * 3. id 必须存在于索引里，删了文件自动失效；
 * 4. 正文、强化段、开头声明全为空视为没开。
 *
 * 默认预设在这里兜底而不是交给调用方：只要多一个入口忘了带，默认就会静默失效。
 *
 * 角色会话同样参与：预设只追加一条系统提示，不触碰角色卡的世界书投影与记忆隔离。
 */
internal object PresetResolver {

    /**
     * 只有"生成新内容"的 run 才继承会话预设。
     *
     * 两类**转换既有文本**的操作要排除，理由是同一个：它们的目标是忠实处理已有内容，
     * 而不是"以某个身份说话"。
     * - `compact`：压缩要中性摘要，带上人格会污染摘要，还白付一份固定开销；
     * - `rewrite_reply`：只发生在角色会话，指令写的是"以当前角色设定改善表达"，
     *   而预设正文第一句是"我是 Eta…"——两个身份直接冲突，改出来的角色台词会走味。
     *
     * 注意：改动这里要同步 `AgentRuntimeRunExecutor` 的审计闸门，
     * 否则每次重写都会误记一条 `preset_missing`。
     */
    fun resolveForOperation(
        context: Context,
        conversationId: String?,
        presetId: String?,
        operation: String,
    ): PresetRun? =
        if (operation == PresetStore.OP_COMPACT || operation == PresetStore.OP_REWRITE) {
            null
        } else {
            resolve(context, conversationId, presetId)
        }

    fun resolve(
        context: Context,
        conversationId: String?,
        presetId: String? = null,
    ): PresetRun? {
        val requested = presetId?.trim()
        if (requested == PresetStore.OFF_ID) return null
        val explicit = requested?.takeIf { PresetStore.isValidId(it) }
        val boundRaw = PresetStore.binding(context, conversationId)
        if (explicit == null && boundRaw == PresetStore.OFF_ID) return null
        val id = explicit
            ?: boundRaw?.takeIf { PresetStore.isValidId(it) }
            ?: PresetStore.defaultPreset(context)?.takeIf { PresetStore.isValidId(it) }
            ?: return null
        val meta = PresetStore.index(context).firstOrNull { it.id == id } ?: return null
        val main = PresetStore.readMain(context, id)
        val boost = PresetStore.readBoost(context, id)
        val frame = PresetStore.readFrame(context, id)
        val policy = PresetStore.readPolicy(context, id)
        // 闸门必须与"实际会注入什么"同口径，否则会出现"已启用但一个字节都没发"：
        // - 开头声明也是用户写下的字，只填它也算开了；
        // - 但**只在信封开启时才真的发得出去**（`injectedMain` 在 envelope=false 时只发正文）。
        //   旧闸门不看信封开关，于是"只填开头 + 关掉信封"的预设会被判为已启用，
        //   实际只把策略（工具档位等）偷偷生效，用户完全看不出为什么行为变了。
        val openingActive = policy.envelope && frame.opening.isNotBlank()
        if (main.isBlank() && boost.isBlank() && !openingActive) return null
        return PresetRun(
            id = id,
            name = meta.name,
            main = main,
            boost = boost,
            policy = policy,
            arms = PresetStore.readArms(context, id),
            frame = frame,
        )
    }
}
