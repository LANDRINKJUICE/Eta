package io.github.mangi.eta.agent.preset

import android.content.Context

/**
 * 把"会话绑定 / 入参"解析成一次 run 的预设。
 *
 * 四条规则，任一条不满足就返回 null（= 完全按原生行为跑）：
 * 1. 角色会话不参与；
 * 2. 显式传入的 id 优先，其次读会话绑定；都没有就是没开；
 * 3. id 必须存在于索引里，删了文件自动失效；
 * 4. 正文全空视为没开。
 */
internal object PresetResolver {

    fun resolve(
        context: Context,
        conversationId: String?,
        presetId: String? = null,
        roleplay: Boolean = false,
    ): PresetRun? {
        if (roleplay) return null
        val explicit = presetId?.trim()?.takeIf { PresetStore.isValidId(it) }
        val bound = explicit ?: PresetStore.binding(context, conversationId)?.takeIf { PresetStore.isValidId(it) }
        if (bound == PresetStore.OFF_ID) return null
        val id = bound ?: return null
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
