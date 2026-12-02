package io.github.mangi.eta.agent.preset

import android.content.Context

/**
 * 把"会话绑定 / 入参"解析成一次 run 的预设。
 *
 * 规则，任一条不满足就返回 null（= 完全按原生行为跑）：
 * 1. 显式传入的 id 优先，其次读会话绑定；都没有就是没开；
 * 2. 绑定值为 `off` 表示"这个会话显式关闭"，不再回落到默认预设；
 * 3. id 必须存在于索引里，删了文件自动失效；
 * 4. 正文全空视为没开。
 *
 * 角色会话同样参与：预设只追加一条系统提示，不触碰角色卡的世界书投影与记忆隔离。
 */
internal object PresetResolver {

    /**
     * 上下文压缩不继承会话预设：压缩要的是中性摘要，
     * 带上用户人格既会污染摘要，也白付一份固定开销。
     */
    fun resolveForOperation(
        context: Context,
        conversationId: String?,
        presetId: String?,
        operation: String,
    ): PresetRun? =
        if (operation == PresetStore.OP_COMPACT) null else resolve(context, conversationId, presetId)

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
        val id = explicit ?: boundRaw?.takeIf { PresetStore.isValidId(it) } ?: return null
        val meta = PresetStore.index(context).firstOrNull { it.id == id } ?: return null
        val main = PresetStore.readMain(context, id)
        val boost = PresetStore.readBoost(context, id)
        if (main.isBlank() && boost.isBlank()) return null
        return PresetRun(
            id = id,
            name = meta.name,
            main = main,
            boost = boost,
            policy = PresetStore.readPolicy(context, id),
            arms = PresetStore.readArms(context, id),
            frame = PresetStore.readFrame(context, id),
        )
    }
}
