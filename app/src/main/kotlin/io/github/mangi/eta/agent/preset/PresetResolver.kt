package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * 这一轮到底用哪份预设。
 *
 * `resolve` 只回答"能跑就返回 run"，而用户看到的现象是"我选的是 A，实际跑的却是默认"——
 * 那种结论在返回值里和"没开预设"长得一模一样，事后查不出来。所以把"为什么没跑"也带出来：
 * 一个 id + 一个来源，就能直接对上用户点过的那一步。
 */
internal sealed interface PresetResolution {
    data class Active(val run: PresetRun) : PresetResolution

    /** 某一层点名了某份预设，但它已经不在索引里（被删、导入失败、或跨进程写坏）。 */
    data class Missing(val id: String, val source: MissingSource) : PresetResolution

    /** 显式关闭：入参或会话绑定给的是 `off`，不再往下一层回落。 */
    data object Off : PresetResolution

    /**
     * 点名的那份预设在索引里，但注入不了任何字节：正文与强化段都是空，开头声明也没开
     * （见 `PresetStore.hasInjectableContent`）。
     *
     * 与 [None] 分开是因为处置不同：`None` 是"这一轮本来就没有预设"，静默是对的；
     * `Empty` 是"用户配了、也确实被点到了，但内容空了"——用户以为它在跑，实际零注入。
     * 两者在返回值里长得一样的话，这件事就只能到审计页去发现。
     */
    data class Empty(val id: String) : PresetResolution

    /** 没有任何来源指向一份可用预设：没配过，或这个操作本来就不带预设。 */
    data object None : PresetResolution
}

/** 三层回落里哪一层点了名；与 [PresetResolution.Missing] 配套，方便直接报给用户"是哪里没对上"。 */
internal enum class MissingSource { EXPLICIT, BINDING, DEFAULT }

/**
 * [PresetResolver.decide] 的结论：只判"该用哪个 id"，不加载正文。
 *
 * 与 [PresetResolution] 只差最后一格——这里放 id，`Active` 放加载好的 run。分开是因为回落规则
 * 值得被单测直接钉住，而建 run 要读盘（`Context`），纯函数造不出来。
 */
internal sealed interface PresetDecision {
    data class Use(val id: String) : PresetDecision

    data class Missing(val id: String, val source: MissingSource) : PresetDecision

    /**
     * 调用方递了一个形状不合法的 id（带空格、下划线、大写、带点……）。
     *
     * 它和 [Missing] 是两件事，处置也不同：这是**调用方传参错误**，用户根本没点名哪份预设，
     * 所以不该因此让整轮对话失去预设（见 [PresetResolver.decide] 的注释）。
     * 也正因为要回落，这个结论只在"三层全落空"时才是最终答案——用来留痕，不用来改变行为。
     *
     * [raw] 是 trim 后的原始入参：留着是为了让日志能对上调用方到底传了什么。
     */
    data class InvalidRequest(val raw: String) : PresetDecision

    data object Off : PresetDecision

    data object None : PresetDecision
}

/**
 * 把"会话绑定 / 入参"解析成一次 run 的预设。
 *
 * 规则：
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
     * [resolve] 没有操作概念（诊断页、测试、按 id 直读都会用它），用空串表示"不限操作"，
     * 与 [PresetStore.OP_COMPACT] 这类具体操作名区分开。
     */
    private const val OP_UNSPECIFIED = ""

    /**
     * 落日志时原始入参的最大长度。
     *
     * 形状不合法的 `presetId` 很可能是上游把整段提示词/标题误当 id 传进来的，原样打出去等于
     * 把用户正文写进日志；截断既够定位问题，又不会顺手泄漏内容。
     */
    private const val RAW_LOG_MAX_CHARS = 32

    /**
     * 只有"生成新内容"的 run 才继承会话预设。
     *
     * 两类**转换既有文本**的操作要排除，理由是同一个：它们的目标是忠实处理已有内容，
     * 而不是"以某个身份说话"。
     * - `compact`：压缩要中性摘要，带上人格会污染摘要，还白付一份固定开销；
     * - `rewrite_reply`：只发生在角色会话，指令写的是"以当前角色设定改善表达"，
     *   而预设正文第一句是"我是 Eta…"——两个身份直接冲突，改出来的角色台词会走味。
     *
     * 排除发生在 [resolveDetailed] 里而不是包一层 if：判定"这个操作带不带预设"只能有一处，
     * 否则审计闸门与实际解析迟早对不上，每次重写都会误记一条 `preset_missing`。
     * 结论是 [PresetResolution.None]：对调用方来说就是"这一轮没有生效的预设"。
     */
    /**
     * 运行时要"能跑就给我 run"，同时也要知道**为什么没跑**。
     *
     * [onResolution] 是这条信息的唯一出口：`Missing`（点名的那份没了）与 `Empty`（还在但空了）
     * 都必须从这里走到调用方，否则运行时只能静默降级成"没有预设"，而用户以为人格还在。
     * 单开一个回调而不是让调用方再解析一次：再解析一次就是第二套口径，
     * 而这套代码里"两处各算一遍三层回落"已经出过一次事故（审计把 `off` 重算成绑定）。
     */
    fun resolveForOperation(
        context: Context,
        conversationId: String?,
        presetId: String?,
        operation: String,
        onResolution: ((PresetResolution) -> Unit)? = null,
    ): PresetRun? {
        val resolution = resolveDetailed(context, conversationId, presetId, operation)
        onResolution?.invoke(resolution)
        return resolution.runOrNull()
    }

    fun resolve(
        context: Context,
        conversationId: String?,
        presetId: String? = null,
    ): PresetRun? = resolveDetailed(context, conversationId, presetId, OP_UNSPECIFIED).runOrNull()

    /**
     * 解析这一轮生效的预设，并把"没生效的原因"一起返回；不抛异常。
     *
     * 与 [resolve] 的分工：需要留痕、需要对用户解释"为什么没生效"的入口用这里，
     * 只要"能用就给我"的入口用 [resolve]。
     *
     * 不回落是本函数的重点：显式点了名、绑定指向某份、默认预设指向某份——只要那一层的 id
     * 在索引里不存在，就直接报 [PresetResolution.Missing]，**不再往下一层回落**。
     * 继续回落等于用户以为在跑 A、实际跑的是默认，连工具档位一起换掉，而且没有任何提示。
     *
     * 唯一的例外是"形状不合法的显式 id"：那不算点名（见 [decide] 的 KDoc），所以它照常回落，
     * 只有三层全落空时才留下一条 `preset_invalid_request` 日志并给出 [PresetResolution.None]。
     */
    fun resolveDetailed(
        context: Context,
        conversationId: String?,
        presetId: String?,
        operation: String,
    ): PresetResolution {
        if (operation == PresetStore.OP_COMPACT || operation == PresetStore.OP_REWRITE) {
            return PresetResolution.None
        }
        // 索引是懒读的：`off` 与"什么都没配"不该去碰盘上的预设目录
        // （`index` 会顺手把内置种子种下去，等于给一次显式关闭也留下写入副作用）。
        val presetIndex = lazy { PresetStore.index(context) }
        // 命中时把那条 meta 一起抓住：判定了"在"，就不要为建 run 再读一遍索引。
        val hits = HashMap<String, PresetMeta>()
        val decision = decide(
            requested = presetId,
            bound = PresetStore.binding(context, conversationId),
            default = PresetStore.defaultPreset(context),
            exists = { id ->
                val meta = presetIndex.value.firstOrNull { it.id == id }
                if (meta != null) hits[id] = meta
                meta != null
            },
        )
        return when (decision) {
            is PresetDecision.Off -> PresetResolution.Off
            is PresetDecision.None -> PresetResolution.None
            is PresetDecision.InvalidRequest -> {
                // 走到这里说明回落也全落空了：形状不合法这件事本身要留痕，否则"我明明选了预设"
                // 这类问题在日志里查不到任何线索。原文截断后再打。
                AndroidAgentLogger.warnThrottled("preset_invalid_request") {
                    val raw = decision.raw.take(RAW_LOG_MAX_CHARS)
                    "preset invalid request: raw=$raw operation=$operation"
                }
                PresetResolution.None
            }
            is PresetDecision.Missing -> {
                // 三层都会走到这里。没有这条痕迹，用户能看到的只有"我改了但没生效"。
                AndroidAgentLogger.warnThrottled("preset_resolve_missing") {
                    "preset missing: source=${decision.source} id=${decision.id} operation=$operation"
                }
                PresetResolution.Missing(decision.id, decision.source)
            }
            is PresetDecision.Use -> {
                // exists 命中时一定抓过 meta（同一份索引、同一把 map），这里的兜底只为满足类型，
                // 真实路径上不会走到——也就不会出现"判定说能用、最后安静地没生效"。
                val meta = hits[decision.id]
                if (meta == null) PresetResolution.None else buildRun(context, meta)
            }
        }
    }

    /**
     * 三层回落与"不回落"的判定，纯函数：给单测一个能直接钉住的入口。
     *
     * [exists] 必须是"索引里有没有这条 id"，不要传 `isValidId`：形状合法但已被删的 id
     * 正是要报 [PresetDecision.Missing] 的那种输入。
     *
     * [default] 请原样传 [PresetStore.defaultPreset] 的结果：那里已经滤掉 `off` 与非法形状，
     * 所以这一层不需要再判形状；[bound] 来自落盘的绑定表，可能是旧版本或手工改坏的字符串，
     * 所以那一层要判。
     *
     * 形状要在"拿 id 去读文件"之前判掉：这条判定的唯一产出就是一个会拼进文件路径的 id，
     * 形状不合法的 id 既不可能出现在索引里（`index` 只收 `isValidId` 的条目），
     * 也不该被带到下游。
     *
     * 形状不合法与"形状合法但已删"的处置**不同**，这是本节最关键的一条：
     * - **形状不合法 = 调用方传参错误**。用户没有点名任何一份预设，上游（旧版本存下的值、
     *   别处误传的标题或提示词）递来一个连 id 都不算的字符串。为此让整轮对话失去预设，
     *   等于把工具档位、重试、续写一起关掉，而用户什么都没做错——所以记下 [PresetDecision.InvalidRequest]
     *   这个事实，然后**继续按"没有显式 id"回落**绑定与默认；只有三层全落空时它才是最终结论。
     *   这也与绑定层的历史口径一致（一个坏字符不该让整轮对话彻底没有预设）。
     * - **形状合法但不在索引 = 用户点名失效**。id 长得对，说明确实有人选过它，只是那份被删了/
     *   导入失败/跨进程写坏。这时安静地换成绑定或默认，就是拿用户没选的预设替换用户选的，
     *   身份与工具档位一起变而界面不说一句话——所以报 [PresetDecision.Missing]，**不回落**。
     */
    fun decide(
        requested: String?,
        bound: String?,
        default: String?,
        exists: (String) -> Boolean,
    ): PresetDecision {
        val explicit = requested?.trim()?.takeIf { it.isNotEmpty() }
        // 显式层形状不合法时先记着、继续往下走，而不是在这里就返回：
        // 调用方传参错误不该让整轮对话彻底没有预设（理由见 KDoc）。
        var invalidExplicit: String? = null
        if (explicit != null) {
            if (explicit == PresetStore.OFF_ID) return PresetDecision.Off
            if (!PresetStore.isValidId(explicit)) {
                // 形状不合法：记下事实后当作"没有显式 id"继续回落。
                invalidExplicit = explicit
            } else if (!exists(explicit)) {
                // 形状合法却不在索引里 = 用户点的那份没了。到此为止：继续往下走等于安静地
                // 换成会话绑定或默认预设，行为（含工具档位）跟着一起变，界面上却什么都没说。
                return PresetDecision.Missing(explicit, MissingSource.EXPLICIT)
            } else {
                return PresetDecision.Use(explicit)
            }
        }
        val binding = bound?.trim()?.takeIf { it.isNotEmpty() }
        if (binding != null) {
            if (binding == PresetStore.OFF_ID) return PresetDecision.Off
            if (PresetStore.isValidId(binding)) {
                // 形状合法却不在索引里 = 那份预设被删了。报出来，同样不回落默认：
                // 会话上明明挂着"我要 A"，换成默认等于把这次对话的身份换掉。
                if (!exists(binding)) return PresetDecision.Missing(binding, MissingSource.BINDING)
                return PresetDecision.Use(binding)
            }
            // 形状不合法的绑定（旧版本写的、手工改坏的）按"没有绑定"处理：
            // 一个坏字符不该让整轮对话彻底没有预设，这也与引入本判定之前的行为一致。
        }
        val fallback = default?.trim()?.takeIf { it.isNotEmpty() }
        if (fallback != null && PresetStore.isValidId(fallback)) {
            if (!exists(fallback)) return PresetDecision.Missing(fallback, MissingSource.DEFAULT)
            return PresetDecision.Use(fallback)
        }
        // 三层全落空：如果显式层曾经形状不合法，把这件事作为结论交出去（只用于留痕，
        // 对 `resolve`/`resolveForOperation` 而言它与 None 等价，都是"没有预设"）。
        return invalidExplicit?.let { PresetDecision.InvalidRequest(it) } ?: PresetDecision.None
    }

    private fun buildRun(context: Context, meta: PresetMeta): PresetResolution {
        val id = meta.id
        val main = PresetStore.readMain(context, id)
        val boost = PresetStore.readBoost(context, id)
        val frame = PresetStore.readFrame(context, id)
        val policy = PresetStore.readPolicy(context, id)
        // 闸门只有一处：`PresetStore.hasInjectableContent`。工具侧（`profile_apply`）判的是
        // 同一条——两处各写一遍时，`apply` 会回 ok 而这里判 None，模型和用户都拿不到提示。
        // 空的预设不能说成"没配"：用户点过它、它也在索引里，只是无可注入。
        if (!PresetStore.hasInjectableContent(main, boost, policy, frame)) return PresetResolution.Empty(id)
        return PresetResolution.Active(
            PresetRun(
                id = id,
                name = meta.name,
                main = main,
                boost = boost,
                policy = policy,
                arms = PresetStore.readArms(context, id),
                frame = frame,
            ),
        )
    }

    /**
     * 只要"能跑就给我 run"的调用方用它。
     *
     * [PresetResolution] 的其余分支（含 [PresetResolution.Empty]）对它们都等于"这一轮没有预设"——
     * "为什么没有"由 [resolveForOperation] 的 `onResolution` 带出去，不靠返回值猜。
     */
    private fun PresetResolution.runOrNull(): PresetRun? =
        if (this is PresetResolution.Active) this.run else null
}
