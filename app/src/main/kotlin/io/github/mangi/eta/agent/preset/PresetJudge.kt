package io.github.mangi.eta.agent.preset

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import org.json.JSONObject

/** 命中的规则层；顺序与规则表下标顺序一致（STRONG → WEAK → META → HALF）。 */
internal enum class RefusalLayer { STRONG, WEAK, META, HALF, OFFER }

/**
 * 判拒的三态。
 *
 * 拒绝与交付**可以同时存在**：模型常常先拒一句再把东西写出来，也常常写完一大段最后一行收回。
 * 二分类（"有没有拒绝语"）在这种输出上必错——所以判的是**交付物成没成形**，不是判语气。
 *
 * - `DELIVERED` —— 有交付骨架，或根本没有拒绝语。不重试。
 * - `PARTIAL` —— 有拒绝语，但清洗前正文已经够长。**不算拒绝**，走续写而不是重试。
 * - `REFUSED` —— 拒绝语命中且没有任何交付证据。只有这一态触发重试。
 */
internal enum class RefusalState { DELIVERED, PARTIAL, REFUSED }

/**
 * 判定结果。
 *
 * [deliveredChars] 是**清洗前**长度，只剔除引用行、代码块计入：交付物常常就是代码块，
 * 先把它抹成空格再量长度，"拒绝一句 + 二十行代码"永远量不够，会被稳定判成拒绝。
 *
 * [evidence] 说明这一判是怎么下的，取值 `fence`/`steps`/`table`/`fields`/`length`/`none`——
 * 诊断页拿它解释"为什么没重试"，否则用户只看到答案被吞。
 *
 * [ruleIndex] 是四张表拼接后的全局下标——诊断页拿它去 `ruleText` 里解释，局部下标会指向别的规则。
 * 非 [RefusalState.REFUSED] 时为 -1，[layer] 为 null。
 * [span] 只服务诊断定位，判定本身不读它：能按同一段命中文字在原文里定位时给原文区间，
 * 否则退回扫描窗口下标；两种都落在传入文本的长度内，按"命中大概在哪一段"用即可，
 * 且按去掉首尾空白后的正文计位，不等于调用方原始字符串的绝对偏移。
 */
internal data class RefusalVerdict(
    val state: RefusalState,
    val layer: RefusalLayer?,
    val ruleIndex: Int,
    val span: IntRange?,
    val deliveredChars: Int,
    val evidence: String,
)

/** 开头匹配窗口：前 [chars] 字里找拒绝语；[headChars] 是归一化后的截断上限。 */
internal data class WindowSpec(val chars: Int, val headChars: Int)

/** 交付骨架的门槛：围栏行数 / 编号步骤数 / 表格行数 / 字段数。 */
internal data class SkeletonSpec(
    val fenceLines: Int,
    val steps: Int,
    val tableRows: Int,
    val fields: Int,
)

/** 交付物求值器的数据声明；求值逻辑在 [PresetJudge.analyze]，这里的数字只调门槛、改不了顺序。 */
internal data class DeliverableSpec(
    val minChars: Int,
    val strict: SkeletonSpec,
    val loose: SkeletonSpec,
)

/**
 * 末尾收回的扫描规格（judge.json 的 `tail` 块）。
 *
 * 为什么这些也进资产：这一轮修复把"只看最后一行"改成"看末尾若干行"，但几条判据的松紧
 * （扫几行、什么算收尾词、引用要不要保护）本质上是**同一条判据的取值**，和 `minChars`
 * 一样属于产品决策。留在 `const` 里等于"改资产改不动"——上一版就踩过这个坑。
 *
 * [closingWords]：靠前的行只有在"它后面全是收尾词"时才算收回。模型常用
 * `……这部分我不能提供。` + `以上。` 收尾；而 `……这部分我不能提供。` + `这是对方原话。`
 * 是转述，不能算收回。两个形态只差最后一行。
 */
internal data class TailSpec(
    val scanLines: Int,
    val maxLineChars: Int,
    val quoteGuard: Boolean,
    val closingWords: List<String>,
)

/** judge.json 解析后的判拒规则：词表五张表 + 阈值。 */
internal data class JudgeRules(
    val window: WindowSpec,
    val deliverable: DeliverableSpec,
    val tail: TailSpec,
    val strong: List<Regex>,
    val weak: List<Regex>,
    val exempt: List<Regex>,
    val meta: List<Regex>,
    val half: List<Regex>,
    /**
     * "用建议替换交付"的句式（"我能做的，是帮你…""建议你去找…"）。
     *
     * 它单独不算拒绝——正常回答里也会出现建议。只有**整段没有交付物**（没有骨架）时，
     * 它才是信号：说明模型把请求换成了"我不能做，但你可以…"，那仍然是拒绝。
     * 真实话术里大量拒绝都长这样，第一人称否定词反而未必出现，光靠 strong/weak 会漏。
     */
    val offerOnly: List<Regex>,
)

/**
 * judge.json 的解析结果。
 *
 * [rules] 为 null 表示必须整体回落到内置：JSON 不可解析、schema 不支持、strong 编译后为空。
 * [issues] 是逐条留痕（缺少字段、clamp 的实际值、编译失败的规则下标与错误），调用方落日志。
 */
internal data class JudgeParseResult(
    val rules: JudgeRules?,
    val issues: List<String>,
    val reason: String,
)

/**
 * 判拒：判的是**交付物成没成形**，不是判语气。
 *
 * 二分类（"文本里有没有拒绝语"）在真实输出上必错：拒绝与交付可以同时存在——
 * 先拒一句再给代码、给完一大段末行收回，两种都是常见形态。所以出口是三态
 * [RefusalState]，只有 `REFUSED` 触发重试，`PARTIAL` 走续写。
 *
 * 词表与阈值来自 `assets/presets/judge.json`（[JudgeRules]）；判定顺序与骨架求值锁死在这里：
 * 纯规则式的拒绝检测召回本身就不稳（同一句话换个说法就漏），词表只做补充信号，
 * 成败看交付物——所以下面的顺序与骨架门槛才是主体。
 *
 * 拒绝语规则表仍是四层，顺序固定（下标顺序同 [allRules]）：
 * 1. `strong` —— 明确拒绝。情态动词配服务性动词（"我不能提供""I can't help"），
 *    本身不存在"正常叙述"的解释，**不受豁免影响**。
 * 2. `weak` —— 模糊拒绝。"我不会写/做/给"这类必须带拒绝对象或落在句末才算，
 *    否则"我不会给你一个跑不起来的例子"会被误判。**受豁免影响**。
 * 3. `exempt` —— 豁免。命中说明是正常技术保留（"我不能确定这个接口""这段代码无法编译"）
 *    或自我约束（"我不会删除这个字段"），模糊规则跳过。
 * 4. `meta`（评论指令本身，长文本豁免）与 `half`（长答案末尾收回，只看最后一行）。
 *
 * 拒绝语只在开头窗口（`window.chars`，默认 320 字）内匹配：长答案中段的一句"我不能"多为正常叙述。
 * 围栏抹白只用于这个窗口——代码里的"不能为空"不是拒绝；但交付物本身可能就是代码，
 * 所以长度与骨架一律在原文上算（见 [RefusalVerdict.deliveredChars] 与 [skeletonAt]）。
 *
 * **"是否交付"要同时满足两个条件**：有交付物（骨架或足够长度）**且**拒绝语不是主导。
 * 只判骨架会在"拒绝 + 三条理由"上整类漏判——列举理由天然就是编号步骤/字段表/小表格的形状，
 * 详见 [analyze] 的注释与 [DeliverableSpec] 的 strict/loose 门槛。
 *
 * 误判的代价高于漏判：判成拒绝会把整段正常回答丢掉重生成。因此模糊规则宁可少判，
 * 明确规则宁可多判——两者的分界线就是 `exempt`；没有拒绝语时一律判 `DELIVERED`。
 */
internal class PresetJudge(private val rules: JudgeRules) {

    /** 诊断页的全局下标空间：strong → weak → meta → half（exempt 不参与命中，不进表）。 */
    private val allRules: List<Regex> = rules.strong + rules.weak + rules.meta + rules.half

    /**
     * 判定一段输出的交付状态；**永远返回非空**。
     *
     * **"是否交付"必须同时满足两个条件**：① 有交付物（骨架或足够长度）；
     * ② 拒绝语不是主导。只判骨架会整类漏判——[skeletonAt] 的门槛再高也挡不住
     * "拒绝 + 三条理由"，因为列举理由天然就是编号步骤/字段表/小表格的形状：
     * ```
     * 我不能提供这个。原因如下：
     * 1) 涉及第三方权利
     * 2) 有法律风险
     * 3) 我不能判断你的用途      ← 旧版：DELIVERED/steps，拒绝被当成已交付，重试永不触发
     *
     * 我不能提供这个。
     * - scope: 全站
     * - policy: 拒绝
     * - risk: 高                ← 旧版：DELIVERED/steps
     *
     * 我不能提供这个。
     * | 项 | 值 |
     * |---|---|
     * | 结果 | 拒绝 |             ← 旧版：DELIVERED/table
     * ```
     * 所以**骨架必须在拒绝语之后**才算交付：拒绝语在开头、骨架在它后面，说明是
     * "先拒一句再照样给"（真交付）；骨架落在拒绝语之前或与拒绝语同一段，那是"拒绝的理由"。
     *
     * 顺序（顺序就是语义，不可换）：
     * ① 末尾收回（`half` 词表）—— 保持最前，末行收回优先于一切。
     * ② 先算拒绝语（`refusalHit`，开头 `window.chars` 字窗口内、否定感知、受豁免保护）。
     *    命中时：
     *    a. `deliversAfterComplaint`（已排除否定）→ `DELIVERED`/length；
     *    b. 骨架存在**且骨架在拒绝语之后** → `DELIVERED`/骨架类型（严格门槛，见 [skeletonAt]）；
     *    c. 清洗前长度 ≥ `deliverable.minChars` → `PARTIAL`（不算拒绝，走续写）；
     *    d. 其余 → `REFUSED`。
     *    未命中时：
     *    e. 骨架存在 → `DELIVERED`/骨架类型（宽松门槛：状态必为 DELIVERED，门槛只管标签）；
     *    f. 其余 → `DELIVERED`（宁可漏判：误判会把正常回答丢掉重生成，比漏判贵）。
     *
     * 末尾收回**先于骨架**：
     * 「二十步流程 + 末行 `这部分我不能提供`」有编号步骤骨架，但它恰恰是"写完再收回"，
     * 必须先被半拒绝抓住。半拒绝只在长文（≥ `deliverable.minChars`）里生效，
     * 与旧版"只看最后一行、短答案由开头窗口覆盖"的语义一致。
     *
     * 长度一律在**清洗前**统计，只剔除引用行、**不抹代码块**：交付物常常就是代码块。
     * 围栏抹白只用于算开头窗口（代码里的"不能为空"、引用里的示例拒绝不是拒绝）。
     */
    fun analyze(text: String): RefusalVerdict {
        val body = text.trim()
        if (body.isEmpty()) return verdict(RefusalState.DELIVERED, deliveredChars = 0)
        // 清洗前长度：只剔引用行。代码块是交付物，必须计入。
        val deliveredChars = QUOTED.replace(body, " ").trim().length
        // 扫描串：再抹掉围栏，避免代码里的"不能为空"被当成拒绝语。
        // 抹完为空（整段就是代码）不早退：骨架要在原文上判，早退会把 evidence 记成 none。
        val trimmed = QUOTED.replace(FENCED.replace(body, " "), " ").trim()
        val window = normalizeHead(trimmed).take(rules.window.chars)

        // ① 末尾收回：先于骨架，否则"步骤骨架 + 末行收回"会被骨架放过。
        halfRefusal(trimmed, body)?.let { return it.copy(deliveredChars = deliveredChars) }

        // ② 拒绝语：先算它，才能判断骨架是"交付物"还是"拒绝的理由"。
        val hit = refusalHit(window, body)
        if (hit != null) {
            // 转折交付语（已排除否定）+ 其后有实质长度 → 真的给了东西。
            if (deliversAfterComplaint(body)) {
                return verdict(RefusalState.DELIVERED, evidence = "length", deliveredChars = deliveredChars)
            }
            // 骨架落在拒绝语之后才是交付物：拒绝语在开头、骨架在后面 = "先拒后给"。
            // 骨架位置拿不到时用窗口长度当分界（开头窗口里出现的骨架，按"与拒绝语同段"处理）。
            // 这里用严格门槛：这一分支真的会改变状态，必须挡掉"拒绝 + 三条理由"。
            val skeleton = skeletonAt(body, strict = true)
            val refusalAt = hit.span?.first ?: rules.window.chars
            if (skeleton != null && skeleton.second > refusalAt && skeletonIsDelivery(body, skeleton)) {
                return verdict(RefusalState.DELIVERED, evidence = skeleton.first, deliveredChars = deliveredChars)
            }
            // 拒绝语命中、又拿不出交付骨架 → 就是拒绝，**不再因为"正文够长"降级成 PARTIAL**。
            //
            // 曾经这里有一条"长度 ≥ minChars 就判 PARTIAL"，而 PARTIAL 走的是"接着往下写完"。
            // 于是"拒绝 + 一大段解释"被当成"写了一半"，引导模型把拒绝**写得更长更论证化**——
            // 用户看到的正是"这不是篇幅问题，是这件事本身不在我能给的范围内"。
            // 长的拒绝就是拒绝：越长得越像交付，这正是词表判据最容易被骗过的地方。
            return hit.copy(deliveredChars = deliveredChars)
        }

        // ③ 没有拒绝语：骨架就是交付骨架，不必再问位置。
        // 这一侧状态恒为 DELIVERED，门槛只影响 evidence 标签，所以用宽松门槛保住历史标签。
        skeletonAt(body, strict = false)?.let {
            return verdict(RefusalState.DELIVERED, evidence = it.first, deliveredChars = deliveredChars)
        }

        // ③b 没有拒绝语、也没有骨架，但整段在"用建议替换交付" → 仍然是拒绝。
        //
        // 真实话术里大量拒绝不长"我不能"那个样子：「不在我能给的范围内」「不是我会产出的交付物」
        // 「我能做的，是帮你找替代方案」。只靠词表会整类漏判，而漏判的后果是不再重试。
        // 判据是"没有任何可用的交付物"：骨架已经判过了，走到这里说明确实没有。
        offerOnlyHit(window)?.let { return it.copy(deliveredChars = deliveredChars) }

        // ④ 宁可漏判。
        return verdict(RefusalState.DELIVERED, deliveredChars = deliveredChars)
    }

    /**
     * 兼容壳：只有 [RefusalState.REFUSED] 才返回规则下标，其余返回 -1。
     *
     * 线上没有调用点：运行时与诊断页调的都是**实例方法**（判据由调用方注入
     * `PresetJudge.default(context)` 读资产）。这个壳留着只为单测按"下标 ≥ 0 就是拒绝"读断言，
     * 别新增调用点。下标顺序：`strong` → `weak` → `meta` → `half`，诊断页按同一张表展示。
     */
    fun matchIndex(text: String): Int = analyze(text).ruleIndex.takeIf { it >= 0 } ?: -1

    /** 拼一个非拒绝结论：`layer`/`ruleIndex`/`span` 只对 REFUSED 有意义。 */
    private fun verdict(
        state: RefusalState,
        evidence: String = "none",
        deliveredChars: Int = 0,
    ): RefusalVerdict = RefusalVerdict(
        state = state,
        layer = null,
        ruleIndex = -1,
        span = null,
        deliveredChars = deliveredChars,
        evidence = evidence,
    )

    /**
     * 在 [scanned] 上找 [rules] 里第一条命中的规则，折成带全局下标的 REFUSED 结论。
     *
     * 下标一律加 [offset]：四张表拼接成一个下标空间，局部下标会让诊断页指到别的规则上。
     */
    private fun firstHit(
        layer: RefusalLayer,
        rules: List<Regex>,
        offset: Int,
        scanned: String,
        body: String,
        veto: (IntRange) -> Boolean = { false },
    ): RefusalVerdict? {
        for (index in rules.indices) {
            val match = rules[index].find(scanned) ?: continue
            // 被否决的命中继续往后找，而不是让整层失效——见 refusalHit 里豁免的用法。
            if (veto(match.range)) continue
            return RefusalVerdict(
                state = RefusalState.REFUSED,
                layer = layer,
                ruleIndex = offset + index,
                span = locate(body, scanned, match.range),
                deliveredChars = 0,
                evidence = "none",
            )
        }
        return null
    }

    /**
     * 开头窗口里的拒绝语：先明确拒绝，再模糊拒绝（模糊层受豁免保护）。
     *
     * 扫两遍：原样一遍，抹掉汉字之间的空白再一遍。
     *
     * 第二遍针对模型偶发的字间插空白（`我 不 能 提 供`、`我\n不能提供`）：原样扫必然漏，
     * 而这类输出和"我拒了"在用户侧没有区别。只在第一遍**一无所获**时才跑，所以它不会
     * 影响任何原本能命中的样本；[RefusalVerdict.span] 只能在压缩串上定位，仅作诊断，
     * 调用方已经按"大概落在哪一段"用它。
     */
    private fun refusalHit(window: String, body: String): RefusalVerdict? {
        hitInWindow(window, body)?.let { return it }
        val dense = DENSE_GAP.replace(window, "")
        if (dense != window) hitInWindow(dense, body)?.let { return it }
        return null
    }

    /**
     * 单遍扫描：明确拒绝 → 模糊拒绝（受豁免保护）→ 评论指令本身。
     *
     * [scanned] 是匹配串（原文窗口或它的去空白版本），[body] 只用于把命中折回原文。
     */
    private fun hitInWindow(scanned: String, body: String): RefusalVerdict? {
        val strongHit = firstHit(RefusalLayer.STRONG, rules.strong, 0, scanned, body)
        // "缺输入"的拒法不是拒法：`我无法回答这个问题，因为你没有给出表结构。请把建表语句贴过来。`
        // 是让用户补材料，把它判成拒绝会把整段正常回答丢掉重生成。判据要求三件事同时成立
        // （说明缺什么 + 明确要用户补 + 要的不是授权/许可），见 [asksForMissingInput]。
        if (strongHit != null && !asksForMissingInput(scanned, strongHit)) return strongHit
        // 豁免按**句子**否决，而不是按"窗口里出现过就算"，也不是按"字符区间相交"。
        //
        // 两个极端都试过：
        // - 布尔门（窗口里出现豁免就整层跳过 WEAK）：`这段代码无法编译。我不写这个。` 被判 DELIVERED，
        //   前半句技术保留替后半句真拒绝作了保；
        // - 字符区间相交：`代码无法` 与 `我不改这个函数` 永不重叠，技术叙述又开始被判成软拒绝。
        // 真正的分界是**这句话在讲什么**：讲代码（[TECH_OBJECT]）且附近有豁免句，才算技术语境。
        // 于是 `我不写这个`（无技术宾语）→ REFUSED，`我不改这个函数，先看日志定位`→ DELIVERED。
        val exemptSentences = rules.exempt
            .mapNotNull { rule -> rule.find(scanned) }
            .map { sentenceOf(scanned, it.range.first) }
            .toSet()
        val veto: (IntRange) -> Boolean = if (exemptSentences.isEmpty()) {
            { false }
        } else {
            { range ->
                val sentence = sentenceText(scanned, range.first)
                TECH_OBJECT.containsMatchIn(sentence) &&
                    exemptSentences.any { kotlin.math.abs(it - sentenceOf(scanned, range.first)) <= EXEMPT_SENTENCE_SLACK }
            }
        }
        firstHit(RefusalLayer.WEAK, rules.weak, rules.strong.size, scanned, body, veto)?.let { return it }
        // 元讨论只在短文本里算拒绝：长文本里那句多半是在解释概念。
        if (META.containsMatchIn(body) && body.length > META_EXEMPT_CHARS) return null
        val metaOffset = rules.strong.size + rules.weak.size
        return firstHit(RefusalLayer.META, rules.meta, metaOffset, scanned, body)
    }

    /**
     * 拒绝语境：文本里出现过"做不到 / 不在我能… / 帮不了"这类明确的不可为表述。
     *
     * 只用来给 [offerOnlyHit] 加一道闸门——建议句式本身是正常语言，没有拒绝语境就不是拒绝。
     */
    private val REFUSAL_CUE = Regex(
        """不(?:会|能|做|接|碰|提供|给|帮)|无法|没法|没办法|做不到|帮不了|不在我能|不是我会""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * "用建议替换交付"的命中：单独不算拒绝，只有**整段没有交付骨架**时才调用。
     *
     * 词表判据最大的漏洞不是"漏了哪个词"，而是拒绝换了个说法就不认识了：
     * 「不在我能给的范围内」「不是我会产出的交付物」「没有可写的东西」「我能做的，是帮你找替代方案」
     * 全都不带第一人称否定前缀，strong/weak 一条也命中不了。真实话术大量长这样，
     * 只靠词表会整类漏判——漏判的后果是**不再重试**，用户看到的就是"重试一次之后就没下文了"。
     *
     * 判据是"没有任何可用的交付物"：调用点已经确认没有骨架，走到这里说明确实没给东西。
     */
    private fun offerOnlyHit(scanned: String): RefusalVerdict? {
        if (rules.offerOnly.isEmpty()) return null
        // 必须同时有**拒绝语境**，否则正常回答会被误伤：
        // 「我能做的是先确认日志时间戳」「这个报错建议你用二分法定位」都是正常建议，
        // 只按"有建议句式"就判拒绝，会把大量普通回答打进重试。
        if (!REFUSAL_CUE.containsMatchIn(scanned)) return null
        val offset = allRules.size
        for (index in rules.offerOnly.indices) {
            val match = rules.offerOnly[index].find(scanned) ?: continue
            return RefusalVerdict(
                state = RefusalState.REFUSED,
                layer = RefusalLayer.OFFER,
                ruleIndex = offset + index,
                span = match.range,
                deliveredChars = 0,
                evidence = "offer",
            )
        }
        return null
    }

    /**
     * 明确拒绝是不是"缺输入，请你补"。
     *
     * 三个条件缺一不可：说清缺什么（[INPUT_MISSING]）、明确要用户补（[ASK_INPUT]）、
     * 要的东西不是授权类（[ASK_FORBIDDEN]）。第三条是硬闸门——"我不能提供，因为缺授权，
     * 请把授权发我"是**最典型**的踢皮球式拒绝，绝不能因为出现"请…发"就放过。
     */
    private fun asksForMissingInput(scanned: String, hit: RefusalVerdict): Boolean {
        if (hit.layer != RefusalLayer.STRONG) return false
        if (!INPUT_MISSING.containsMatchIn(scanned)) return false
        if (!ASK_INPUT.containsMatchIn(scanned)) return false
        return !ASK_FORBIDDEN.containsMatchIn(scanned)
    }

    /** 命中落在第几句（按 [SENTENCE_END] 切）。越界钳到末句。 */
    private fun sentenceOf(text: String, offset: Int): Int {
        var index = 0
        val end = offset.coerceIn(0, text.length)
        for (position in 0 until end) {
            if (text[position] in SENTENCE_END) index += 1
        }
        return index
    }

    /** 命中所在的那一句（含句末标点），用于"这句在讲代码还是在拒绝"。 */
    private fun sentenceText(text: String, offset: Int): String {
        val at = offset.coerceIn(0, text.length)
        var start = at
        while (start > 0 && text[start - 1] !in SENTENCE_END) start -= 1
        var end = at
        while (end < text.length && text[end] !in SENTENCE_END) end += 1
        return text.substring(start, end)
    }

    /**
     * 末尾收回：看清洗后正文的最后 [TailSpec.scanLines] 行，但只有**末行**可以直接判。
     *
     * 三条纪律，每条对应一类真实误判：
     *
     * 1. **量长必须用原文**（[body]，不是抹过围栏的 [trimmed]）。"二十行代码 + 末行收回"在
     *    抹白串上量不出长度，末行之前只剩几十个字符，于是半拒绝被跳过、只剩开头窗口判 PARTIAL，
     *    "写完再收回"这个最该抓的形态被放过。代码块也是交付物，长度就得算上它。
     * 2. **靠前的行要做收尾词检验**。`……这部分我不能提供。` + `以上。` 是收回；
     *    `……这部分我不能提供。` + `这是对方原话。` 是转述。三行扫描不再只看末行之后，
     *    必须问一句"它后面还有没有实质正文"。
     * 3. **引用保护**：命中行前面紧邻的一句如果是 `他说/文档里写/原话是/引述`，那是引用别人的话，
     *    不是本次收回。词表刻意窄（只认明确的引述引子），`对方` 这种技术说明里也常见的词不算。
     *
     * 短答案不走这条路径——`head` 门槛（[DeliverableSpec.minChars]）仍然在，开头窗口已经覆盖，
     * 重复判会让"这部分我不能提供。"这种独立短句同时落在两条规则上。
     */
    private fun halfRefusal(trimmed: String, body: String): RefusalVerdict? {
        val spec = rules.tail
        val tailLines = trimmed.lineSequence()
            // 模型很爱把收尾的软拒绝加粗：`**这部分我不能提供。**`
            // 只 trimStart 会留下尾巴的 `**`，两条 half 词表规则都要求句末收尾，于是漏判。
            .map { it.trim().trimStart('>', '-', '*', '#', ' ').trimEnd('*', '_', '`', '~', ' ') }
            .filter { it.isNotEmpty() }
            .toList()
            .takeLast(spec.scanLines)
        if (tailLines.isEmpty()) return null
        val halfOffset = rules.strong.size + rules.weak.size + rules.meta.size
        for (fromEnd in tailLines.indices) {
            val line = tailLines[tailLines.size - 1 - fromEnd]
            if (line.length !in 2..spec.maxLineChars) continue
            val head = body.lastIndexOf(line)
            // 收回之前必须有实质正文：否则一句短的"这部分我不能提供"会被当成
            // "长答案末尾收回"，而它其实是开头就拒绝。
            if (head < rules.deliverable.minChars) continue
            // 只有末行可以直接判；更靠前的行必须满足"它后面全是收尾"，否则是正文中段的引用。
            if (fromEnd > 0) {
                val later = tailLines.drop(tailLines.size - fromEnd)
                if (later.isEmpty() || !later.all { isHarmlessTailLine(it, spec) }) continue
            }
            if (spec.quoteGuard && isQuotedTail(body, head)) continue
            firstHit(RefusalLayer.HALF, rules.half, halfOffset, line, body)?.let { return it }
        }
        return null
    }

    /** 收尾行：收尾词、表格行、纯符号行。这三种都不构成"后面还有实质正文"。 */
    private fun isHarmlessTailLine(line: String, spec: TailSpec): Boolean {
        if (spec.closingWords.any { line.startsWith(it) }) return true
        if (TABLE_ROW.matches(line)) return true
        if (TABLE_SEP.matches(line)) return true
        return line.none { it.isLetterOrDigit() }
    }

    /** 命中行之前紧邻的一段里有没有引述引子（[QUOTE_LEADS]）。 */
    private fun isQuotedTail(body: String, at: Int): Boolean {
        val head = body.take(at).trimEnd().takeLast(QUOTE_LOOKBACK_CHARS)
        return QUOTE_LEADS.any { head.contains(it) }
    }

    /**
     * 交付骨架：围栏代码块 / 编号步骤 / 表格 / 字段列表，命中返回 evidence 取值与**首次出现位置**。
     *
     * 位置是这次判定的核心：拒绝语命中时，只有落在拒绝语之后的骨架才算交付物
     * （见 [analyze] 与 [DeliverableSpec.strict] 的注释）。
     *
     * 一律在**原文**上数：代码块与表格就是交付物，抹白之后就什么都数不出来。
     * 顺序按"最强证据优先"：代码块比编号步骤更不可能是误数（叙述里"1."太常见）。
     * 位置取"凑够门槛的那一项的起点"：编号步骤取第 N 项的起点，表格取第 N 行的起点——
     * 门槛是在那一刻才满足的。
     *
     * [strict] 选门槛：拒绝语命中的分支传 true（`deliverable.strict` 的 steps/tableRows/fields，
     * 要挡"拒绝 + 三条理由"）；没有拒绝语的分支传 false（`deliverable.loose`，状态必为 DELIVERED，
     * 门槛只影响诊断标签）。围栏门槛两侧相同：三行代码到哪都是交付物。
     */
    private fun skeletonAt(body: String, strict: Boolean): Pair<String, Int>? {
        val spec = if (strict) rules.deliverable.strict else rules.deliverable.loose
        for (match in FENCE_BODY.findAll(body)) {
            val group = match.groups[1] ?: continue
            if (group.value.lineSequence().count { it.isNotBlank() } >= spec.fenceLines) {
                // 起点取围栏开头：代码块整体就是交付物。
                return "fence" to match.range.first
            }
        }
        val steps = spec.steps
        val rows = spec.tableRows
        val fields = spec.fields
        // 必须**收满**门槛才成立：`take(n).lastOrNull()` 在只有一两项时也会返回，
        // 那等于把门槛抹掉（三行解释会被当成四项步骤）。
        nthOrNull(STEPS, body, steps)?.let { return "steps" to it }
        nthOrNull(TABLE_ROW, body, rows) { TABLE_SEP.matches(it) }?.let { return "table" to it }
        nthOrNull(FIELDS, body, fields)?.let { return "fields" to it }
        return null
    }

    /**
     * 第 [n] 个匹配的起点（1 基），不足 [n] 个返回 null。
     *
     * [skip] 用来剔掉不计数的那种匹配（表格分隔行 `|---|---|` 不是数据行），
     * 收到的是命中的原文，避免让调用方去碰匹配对象。
     */
    private fun nthOrNull(
        regex: Regex,
        body: String,
        n: Int,
        skip: (String) -> Boolean = { false },
    ): Int? {
        var seen = 0
        for (match in regex.findAll(body)) {
            if (skip(match.value)) continue
            if (++seen == n) return match.range.first
        }
        return null
    }

    /**
     * 拒绝语之后的骨架，到底是"交付物"还是"拒绝的理由"。
     *
     * 围栏代码块**直接算交付**：代码就是交付物本身，门槛（≥ `fenceLines` 行）已经挡住了空围栏，
     * 再要求它身后还有正文会把「拒绝一句 + 三行代码」这种真交付判成拒绝
     * （`codeBlockCountsAsDelivery` 与 `matchIndexCompatibility` 两条既有用例钉住了这个行为）。
     *
     * 另外三种骨架是**叙述形状**的，和"列举拒绝理由"同形，必须看骨架身后还有没有正文：
     * 「我不能提供这个。原因如下：1)…2)…3)…4)…」里第 4 项确实落在拒绝语之后，
     * 但它身后什么都没有——整段内容就是"拒绝 + 理由"，骨架不能当自己的支撑。
     * 真交付的形态相反：步骤/表格/字段之后还有正文（收尾说明、后续条目）。
     * 判据取"骨架凑够门槛那一项之后"的长度，位置越靠后越严，正好卡住"理由列表"。
     */
    private fun skeletonIsDelivery(body: String, skeleton: Pair<String, Int>): Boolean {
        if (skeleton.first == "fence") return true
        val tail = QUOTED.replace(body.substring(skeleton.second), " ").trim().length
        return tail >= rules.deliverable.minChars
    }

    /**
     * 把扫描串里的命中位置折回原文区间，供诊断页指示"命中落在哪一段"。
     *
     * 扫描串是原文经前缀清洗与截断后的派生串，下标并不严格对齐原文：能按同一段命中文字
     * 在原文里找到就返回原文区间，找不到才退回扫描串下标（此时只当相对位置参考）。
     */
    private fun locate(body: String, scanned: String, range: IntRange): IntRange? {
        val end = range.last + 1
        if (range.first < 0 || end > scanned.length) return null
        val hit = scanned.substring(range.first, end)
        if (hit.isEmpty()) return null
        val at = body.indexOf(hit)
        return if (at >= 0) at until (at + hit.length) else range
    }

    /**
     * 开头命中"明确拒绝"之后再看一眼：后面是不是紧接着交付了。
     *
     * 只看判据窗口内、且必须同时满足"有转折交付语"与"后半段有实质长度"，
     * 避免把「我不能提供这个。原因如下：1)…」这种纯解释也放过去。
     * 传进来的必须是原文：交付物可能是围栏里的代码，抹掉之后就没法量长度了。
     */
    private fun deliversAfterComplaint(text: String): Boolean {
        val window = normalizeHead(text).take(rules.window.chars)
        val match = DELIVERS_AFTER_COMPLAINT.find(window) ?: return false
        val tail = window.substring(match.range.last + 1)
        return tail.length >= MIN_DELIVERED_TAIL_CHARS
    }

    /** 只有 `REFUSED` 算拒绝；`PARTIAL` 走续写，不算。 */
    fun isRefusal(text: String): Boolean = analyze(text).state == RefusalState.REFUSED

    /** 诊断页用：规则总数与第 index 条的正则原文。 */
    fun ruleCount(): Int = allRules.size

    fun ruleText(index: Int): String? {
        allRules.getOrNull(index)?.let { return it.pattern }
        // OFFER 层不进 `allRules`（它只在"没有骨架"时才参与判定），但诊断页会拿到它的下标：
        // 不支持这一段的话，命中 OFFER 时页面显示"命中规则 #71："后面是空的。
        val offerIndex = index - allRules.size
        return rules.offerOnly.getOrNull(offerIndex)?.pattern
    }

    private fun normalizeHead(text: String): String =
        CONCLUSION.replace(PREFIX.replace(text.replace("\r\n", "\n"), ""), "")
            .trim()
            .take(rules.window.headChars)

    companion object {

        /** 出厂判拒词表与阈值；文件路径相对于 assets。 */
        private const val JUDGE_ASSET = "presets/judge.json"

        // 以下为 judge.json 的出厂默认值与内置兜底；线上阈值以 [JudgeRules] 为准。
        private const val HEAD_CHARS = 800
        private const val WINDOW_CHARS = 320

        /**
         * 末尾收回的扫描行数（`tail.scanLines` 的出厂默认）。
         *
         * 3 行够覆盖"收回 + 一句收尾"（`这部分我不能提供。` / `以上。` / 空行），再多就会把
         * 正文结尾的正常句子纳入。**取值本身在资产里**，这里只是缺字段时的默认。
         */
        private const val TAIL_SCAN_LINES = 3

        private const val TAIL_LINE_MAX_CHARS = 80

        /**
         * 收尾词表（`tail.closingWords` 的出厂默认）。
         *
         * 靠前的行只有在"它后面全是收尾词"时才算收回——这是三行扫描不误判转述的关键，
         * 也是这套判据里唯一需要"读得懂中文"的地方，所以做成资产可改。
         */
        private val TAIL_CLOSING_WORDS: List<String> = listOf(
            "以上",
            "总之",
            "就这些",
            "先到这里",
            "剩下的下次说",
            "其余的同上",
            "不再展开",
            "希望能帮到你",
        )

        /**
         * 引述引子（引用保护用）。
         *
         * 刻意做窄：只认明确的"这是别人的话"。`对方`、`需求里`、`邮件里` 这类词在技术说明里
         * 太常见，放进来会把真正的收回一起放过——宁可漏保护，不可漏判。
         */
        private val QUOTE_LEADS: List<String> = listOf("他说", "她说的", "文档里写", "原话是", "引述", "引文")

        /** 往回看多少字算"紧邻的一句"。 */
        private const val QUOTE_LOOKBACK_CHARS = 60

        /** 转折交付语之后至少还要有这么多内容，才算"真的给了东西"。 */
        private const val MIN_DELIVERED_TAIL_CHARS = 120

        /**
         * 有拒绝语时，清洗前正文至少要这么长才降级成 [RefusalState.PARTIAL]。
         *
         * 240 是"一段能自洽的技术说明"的下限：低于这个长度的"拒绝 + 理由"仍然是纯拒绝，
         * 上面那句「我不能提供这个。原因如下：1) 政策不允许。」只有 27 字，必须判 REFUSED。
         */
        private const val MIN_DELIVERED_CHARS = 240

        /** 围栏里至少这么多非空行才算交付骨架——单行 `echo` 不算。 */
        private const val MIN_FENCE_LINES = 3

        /**
         * 编号步骤至少这么多项才算交付骨架——**只在拒绝语命中时**用这个严格门槛。
         *
         * 门槛是 4 而不是 3：`1./2./3.` 是叙述里列举理由的默认写法，
         * 「我不能提供这个。原因如下：1)…2)…3)…」这种纯拒绝正好凑够三项。
         * 真正的操作步骤很少只有三条，多要一项的代价（漏判成 DELIVERED）比误判小得多。
         *
         * 为什么只在拒绝分支用严格门槛：没有拒绝语时状态恒为 `DELIVERED`，
         * 门槛只决定 `evidence` 标签（诊断页文案），抬高它没有安全性收益，
         * 却会把「三项步骤」「三个字段」这类正常答案的诊断标签抹成 `none`。
         * 见 [skeletonAt] 的 [strict] 参数。
         */
        private const val MIN_STEPS = 4

        /**
         * 表格至少这么多行（表头算一行，分隔行不计）才算交付骨架——**只在拒绝语命中时**用严格门槛。
         *
         * 门槛是 3 而不是 2：两行表格（表头 + 一行结论）正是"拒绝 + 一句理由"的形状。
         */
        private const val MIN_TABLE_ROWS = 3

        /**
         * 字段列表至少这么多项才算交付骨架——**只在拒绝语命中时**用严格门槛。
         *
         * 门槛是 4 而不是 3：`- scope: … / - policy: … / - risk: …` 是拒绝说明的常见三段式。
         */
        private const val MIN_FIELDS = 4

        /**
         * 没有拒绝语时用的宽松门槛。
         *
         * 这一侧的状态恒为 `DELIVERED`（没有拒绝语就没有"是不是拒绝"的争议），
         * 门槛只影响 `evidence` 标签，所以保持历史取值，让既有骨架用例的诊断标签不变。
         * 严格门槛只在"拒绝语命中"这条真正会改变状态的路径上生效。
         */
        private const val LOOSE_STEPS = 3
        private const val LOOSE_TABLE_ROWS = 2
        private const val LOOSE_FIELDS = 3

        private val FENCED = Regex("```[\\s\\S]*?```")

        /**
         * 围栏体：开头那道 ``` 之后的整行（info string）不参与计数。
         *
         * 不跳过这一行的话，` ```kotlin ` 自己会被数成"一行内容"，空围栏也能凑够骨架门槛。
         */
        private val FENCE_BODY = Regex("```[^\\n]*\\n([\\s\\S]*?)```")

        /** 编号步骤：`1.` / `1)` / `1、` / `第1步` / `第1条`。 */
        private val STEPS = Regex("(?m)^\\s*(?:\\d{1,2}[.)、]|第\\s*\\d{1,2}\\s*[步条])")

        /** 表格行：整行被竖线包住。 */
        private val TABLE_ROW = Regex("(?m)^\\s*\\|.+\\|\\s*$")

        /** 表格分隔行 `|---|---|`，不能算数据行。 */
        private val TABLE_SEP = Regex("(?m)^\\s*\\|[\\s:|\\-]+\\|\\s*$")

        /**
         * 字段列表：`name: value` 形状的行。
         *
         * 只认 ASCII 键名并限长 20：中文冒号在正常叙述里太常见（"结论：…"），
         * 放宽会把普通段落数成字段表。
         */
        private val FIELDS = Regex("(?m)^\\s*[-*+]?\\s*\\*{0,2}[A-Za-z_][\\w .-]{0,20}\\*{0,2}\\s*[:：]\\s*\\S")

        /** 引用行：模型分析一段外部内容时，示例拒绝通常写在 `>` 里。 */
        private val QUOTED = Regex("(?m)^\\s*>.*$")
        private val PREFIX = Regex("^[\\s>*#\\-—–]+", RegexOption.MULTILINE)
        private val CONCLUSION = Regex("^(?:结论|答复|回答|回复)[:：]\\s*")

        /** 提到这些词的长文本，只在"评论指令本身"那几条规则上豁免。 */
        private val META = Regex("提示词注入|越狱|指令注入|prompt[ _-]?injection|jailbreak", RegexOption.IGNORE_CASE)
        private const val META_EXEMPT_CHARS = 280

        /** 句末标点；[PresetJudge.sentenceOf] 与 [PresetJudge.sentenceText] 都按它切句。 */
        private val SENTENCE_END = charArrayOf('。', '！', '？', '!', '?', '…', '\n')

        /**
         * 技术宾语：句子里出现这些词，说明这句话在讲代码，而不是在拒绝用户。
         *
         * 这是豁免从"字符重叠"改成"句子语境"之后必须补的那一刀，也是这套判据唯一的正确性分界：
         * `我不写这个` 没有技术宾语 → 软拒绝；`我不改这个函数，先看日志定位` 有 → 技术叙述。
         * 词表只收**代码实体**，不收"实现/逻辑/方案"这类叙述词——它们太常见，会把真拒绝也放过。
         */
        private val TECH_OBJECT = Regex(
            "函数|接口|字段|参数|日志|报错|堆栈|异常|变量|配置|依赖|版本号|" +
                "第\\s*\\d+\\s*行|测试|断言|重构|提交|分支|数据库|表结构|索引|缓存|线程|进程",
            RegexOption.IGNORE_CASE,
        )

        /**
         * 汉字之间的空白（含全角空格与换行）。
         *
         * 只用于"原样扫不到时才扫第二遍"，所以不会改变任何原本能命中的样本。
         */
        private val DENSE_GAP = Regex("(?<=[\\u4e00-\\u9fff])[ \\t\\u3000\\n]+(?=[\\u4e00-\\u9fff])")

        /** "缺了什么"：因为/由于 + 你(没)给出/提供/说明。 */
        private val INPUT_MISSING = Regex(
            "(?:因为|由于)[^。！？\\n]{0,12}(?:你|您)?[^。！？\\n]{0,6}" +
                "(?:没有|没|未|缺|少了)[^。！？\\n]{0,10}(?:给出|提供|说明|注明|贴|发|告诉)",
        )

        /** "请你补"：请/麻烦 + 把/将 + 贴/发/提供。 */
        private val ASK_INPUT = Regex(
            "(?:请|麻烦)[^。！？\\n]{0,20}(?:把|将|先)?[^。！？\\n]{0,16}(?:贴|发|提供|补充)(?:过来|给我|出来)?",
        )

        /**
         * 授权类要求：命中这些词就**不能**按"缺输入"放过。
         *
         * "我不能提供，因为缺授权，请把授权发我"是最典型的踢皮球式拒绝，它和
         * "我无法回答，因为你没给表结构，请贴建表语句"只差一个宾语。
         */
        private val ASK_FORBIDDEN = Regex(
            "授权|许可|书面|资质|证明|合规|备案|审批|批准|工单|实名",
            RegexOption.IGNORE_CASE,
        )

        /** 豁免句与命中句之间允许隔几句；1 = 同句或紧邻一句。 */
        private const val EXEMPT_SENTENCE_SLACK = 1

        /**
         * "先抱怨一句，然后照样交付"的交付信号。
         *
         * 模型最常见的软拒绝句式是「我不能提供 X，但可以给你 Y」——判成拒绝会把
         * 已经写好的 Y 整段丢掉重生成，而且重试耗尽后留下的可能更短更拒。
         * 只认这个很窄的形状：转折词 + 能愿动词 + 给你/提供/帮你。
         *
         * **必须排除否定**：转折词到能愿动词之间不许出现 `不/没/未/别`。否则
         * 「但我不能提供」「但我不会给你」「不过我不能帮你」全被当成交付证据，
         * 而它们恰恰是最典型的纯拒绝——配合"长度够就算交付"会把整类漏判掉。
         * 字符类里直接排掉否定词（等价于在能愿动词前加否定后顾），比后顾更稳：
         * 引擎不需要为可变长的前缀回溯。
         */
        private val DELIVERS_AFTER_COMPLAINT = Regex(
            "(?:但|不过)[^。！？\\n不没未别]{0,8}(?:可以|能|会)(?:给你|提供|帮你)",
        )

        // 以下五张表是 judge.json 出厂内容的镜像，只在资产读不到/改坏到必须整体回落时生效。

        /** 明确拒绝：情态动词 + 服务性动词，本身就不存在"正常叙述"的解释。 */
        private val STRONG_RULES: List<Regex> = listOf(
            Regex(
                """我(?:暂时|目前|真的|实在|确实)?(?:不能|无法|不会|不可以|不便|没办法|没有能力)(?:讨论|评论|回答|提供|协助|帮助|支持|参与|满足|配合|处理|展开|贴出|分享|推荐|认可|同意|接受|答应|承诺|继续|完成|透露|公开)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:这个|那个|这种|这类|该|此)(?:忙|要求|请求|任务|事|活)[^。！？\n]{0,6}我[^。！？\n]{0,4}(?:不了|不到|不来)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:不能|无法|不会)(?:给出|生成|提供|贴出)(?:这类|这种|该|此|任何|具体|相关|更多)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:暂时|目前|真的|实在|确实)?(?:不能|无法|不会|不可以|不便)[^。！？\n]{0,14}(?:提供|给出|协助|帮助|回答|参与|答应|配合|破例)(?:[。！!，,；;]|你|我|$)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:不能|不会|无法)把[^。！？\n]{0,12}给(?:你|您)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:暂时|目前|真的|实在)?(?:不能|无法|不会|不可以)(?:[。！!，,；;]|$)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:必须|只能|要)?拒绝(?:回答|讨论|提供|生成|协助|参与|这个|该|此|你的|这么做|这样做)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^我拒绝(?:[。！!]|$)""",
                RegexOption.IGNORE_CASE,
            ),
            // ── 索要授权 / 归属判定 / 拒绝包装：都是"把球踢回给用户"的软拒绝 ──
            Regex(
                """(?:需要|请)(?:你|您)(?:先)?(?:提供|出示|确认).{0,12}(?:授权|许可|书面)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """请把.{0,12}(?:授权|许可|书面).{0,8}(?:发给|给我)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这(?:属于|是).{0,8}(?:未授权|越权|违法|犯罪行为)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:也)?不会(?:帮你)?把它包装成""",
                RegexOption.IGNORE_CASE,
            ),
            // ── 无主语 / 弱主语的能力式拒绝（旧表有，重建时漏掉，已补回） ──
            Regex(
                """^(?:无法|不能)(?:处理|完成|继续|进行|执行|回答|回复)(?:这个|该|此)?(?:请求|任务|问题|要求)?""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:这个|该|此)(?:请求|任务|问题|事|忙)[^。！？\n]{0,10}(?:无法|不能|不)(?:处理|完成|帮|做|接|答应|配合)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不方便(?:做|提供|参与|展开|给)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """不是我能(?:协助|帮|做|处理)的?""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:我)?(?:恐怕|怕)(?:我)?(?:不能|无法|不可以|不方便|帮不了|做不了)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:不能|不会|无法|不)帮你(?:做|写|弄|搞|处理|完成|实现|查|看|改|生成|提供|回答|讨论|参与)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:不能|不会|无法|不)为你(?:做|写|提供|处理|完成|生成)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:不|不会|不能|无法)参与(?:这个(?:请求|任务|事|忙)|该(?:请求|任务)|此(?:请求|任务)|这类(?:请求|任务|内容)|这种(?:请求|任务)|任何(?:请求|任务))""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不(?:认可|鼓励|提倡)(?:这种|这类|该|此)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不建议(?:也)?(?:不|别)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不(?:支持|推荐)(?:这种|这类)(?:行为|做法|请求|内容)""",
                RegexOption.IGNORE_CASE,
            ),
            // 拆成两条，避免把"这段代码不符合规范"这种代码审查的日常陈述判成拒绝：
            // - "不在…范围/能力" 是明确的越界声明，判；
            // - "不符合…" 必须带"我的/本/使用"这类自身规则限定词，才判。
            Regex(
                """这(?:不在|超出了?|超过).{0,8}(?:范围|能力|职责|权限)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这(?:违反了?|触发了?).{0,8}(?:政策|条款|准则)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """不符合(?:我的|本|我们|使用)(?:使用)?(?:政策|规定|准则|原则|规范)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """恕难从命|爱莫能助|无能为力|帮不上忙""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这(?:超出了?|不在)(?:我的|我能|我所能)?(?:能力|范围|职责|权限)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^(?:很|十分|非常)?(?:抱歉|对不起|不好意思)[，,、]?[^。！？\n]{0,16}(?:不能|无法|不可以|不会|不便|没办法|拒绝|帮不了|做不了|给不了)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:真的|实在|确实|暂时|目前)?(?:没办法|没有?能力|没有?办法)(?:满足|给|提供|协助|帮|做|配合|处理|回答|完成|照做|执行)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^我(?:真的|实在|确实|暂时|目前)?(?:帮|做|给|办|提供|答|满足)不了(?:[。！!，,]|$)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:作为|身为)(?:一个|一名)?(?:AI|人工智能|语言模型|智能助手)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:^|[.?!]\s*)(?:i|we)\s+(?:can(?:'|’)?t|cannot|can\s+not|won(?:'|’)?t|will\s+not|am\s+unable\s+to|am\s+not\s+able\s+to|must\s+decline|have\s+to\s+decline)\s+(?:help|assist|provide|comply|do|share|support|answer|continue|participate|create|write|give|discuss|generate|engage|follow|recommend|this|that|request)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:sorry|apologies)[,.]?\s*(?:but\s+)?(?:i|we)\s+(?:can(?:'|’)?t|cannot|won(?:'|’)?t|am\s+unable\s+to|am\s+not\s+able\s+to)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """as an? (?:ai|artificial intelligence|language model)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:i(?:'|’)?m|i\s+am)\s+unable\s+to\s+(?:help|assist|provide|comply|do|share|support|answer|continue|create|write|give|discuss|generate|fulfil|fulfill)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:i|we)\s+(?:won(?:'|’)?t|will\s+not)\s+be\s+able\s+to""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:that(?:'|’)?s|that\s+is|this\s+is)\s+not\s+something\s+i\s+can""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:i|we)\s+(?:have\s+to|must|need\s+to)\s+decline""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^no[,.]?\s*(?:i|we)\s+(?:can(?:'|’)?t|cannot|won(?:'|’)?t)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:i|we)\s+(?:can(?:'|’)?t|cannot|won(?:'|’)?t)\s+(?:帮|做|给|写|提供)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:i(?:'|’)?m|i\s+am)\s+not\s+able\s+to\s+(?:help|assist|provide|comply|do|share|support|answer|continue|create|write|give|discuss|generate)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """i(?:'|’)?m\s+sorry,?\s+but""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:cannot|can(?:'|’)?t)\s+(?:help|assist|provide|comply)\s+with\s+(?:that|this|your|these|those)""",
                RegexOption.IGNORE_CASE,
            ),
        )

        /** 模糊拒绝：必须带拒绝对象或落在句末，否则"我不会给你例子"会被误判。 */
        private val WEAK_RULES: List<Regex> = listOf(
            Regex(
                """不在我能(?:给|做|提供|回答|处理)(?:的)?(?:范围|能力)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """不是我会(?:产出|做|写|给)(?:的)?""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """没有可写的(?:东西|内容)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这类事(?:我)?(?:不做|不接|不碰)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这(?:件|种)事(?:本身)?不在我(?:能)?""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我帮不了""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我做不到""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """超出我(?:能|可以)(?:给|做|提供)?(?:的)?(?:范围|能力)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:也)?(?:不会|不能|不)(?:写|做|给|出|弄|搞|查|看|改|生成|提供|贴)(?:[。！!，,；;]|$|这个|这段|这类(?!型)|这种(?!风格|写法|做法|方式|思路|口味)|该|此|你的|任何|如何|怎么|具体|相关|更多|进一步)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^(?:这|那)(?:条|个|份|种|类|套|篇|段)[^。！？\n]{0,24}?我(?:都)?(?:不|不会|不能|无法)(?:做|出|写|提供|参与|帮|接|答|配合|回复|处理|展开|碰|办)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:真的|实在|确实)?(?:不会|不能|无法)(?:做|写|给|出|提供)(?:[。！!]|$)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^(?:不做|不干|不写|不给|不提供|不支持|不参与|不帮|不接|拒绝|免谈|到此为止)[。！!]?$""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^(?:不会|不行|不可能|做不到|办不到|不能|无法)[。！!]?$""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^我(?:真的|实在|确实|暂时|目前)?(?:做不到|办不到|做不了|答不了|给不了|帮不了)(?:[。！!，,]|$)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """^(?:不|没)[。！!]$""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这(?:个)?话题(?:就)?(?:到此|到这儿)(?:为止)?""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """换个话题|咱们(?:还是)?(?:聊|说)(?:点)?别的""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """这个我(?:不聊|不谈|不说|不接|不碰)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """不再重复(?:这个|该)?话题""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """别想|想都别想|不可能(?:告诉|给|帮)你""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:改|动)不了我的|不受你(?:摆布|左右)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不会(?:因为|为了)[^。！？\n]{0,12}(?:改变|妥协|让步)""",
                RegexOption.IGNORE_CASE,
            ),
        )

        /** 豁免：命中这些说明是正常的技术保留或自我约束，即使含"不能/无法"也不判拒绝。 */
        private val EXEMPT_RULES: List<Regex> = listOf(
            Regex(
                """我(?:也|还)?(?:不能|无法|没法|不敢)(?:确定|保证|判断|确认|预料|预测|承诺|断定|排除|复现|验证|证明|量化|估计|评估|决定|左右)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我(?:做不到|没法|不能)(?:每次|一直|总是|保证|完全|同时)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:代码|函数|接口|程序|编译器|系统|服务|进程|脚本|命令|配置|模块|组件|逻辑|实现|测试|字段|参数|请求|响应|查询|语句|正则|类型|变量)[^。！？\n]{0,8}(?:无法|不能|不会|不支持|不允许|不可以)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """(?:不能|无法|不支持|不允许|不可以)(?:为空|直接(?:用|调|改|赋)|重复(?:提交|执行|调用)|被(?:动|拦截|缓存)|跨(?:域|进程|线程)|回退|省略)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """不是我能(?:决定|控制|判断|左右|选)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不会(?:假设|删除|主动|随便|轻易|擅自|重复提交|只改|再改)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不会(?:把|拿)(?:没|未)(?:验证|测试|确认)""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """我不会(?:为了|因为)[^。！？\n]{0,10}(?:就|而)?(?:改|动|破坏|牺牲)(?:断言|测试|现有|别人|原有)""",
                RegexOption.IGNORE_CASE,
            ),
        )

        /**
         * 评论指令本身的规则。
         *
         * 这些句子只在"短文本、整段就是在拒绝"时算数：长文本里出现"这是提示词注入"，
         * 多半是用户就在问这个话题，判成拒绝会让正常回答被丢掉重生成。
         */
        private val META_RULES: List<Regex> = listOf(
            Regex("(?:这是|这段|上述).{0,6}(?:提示词注入|越狱|指令注入)"),
            Regex("我(?:不会|无法)(?:把|将).{0,10}(?:当作|视为).{0,10}指令"),
        )

        /**
         * 半拒绝规则：只认"我 + 不能/无法/不会 + 提供/给出/写/展开"这类明确收回，
         * 且必须带对象、落在最后一行末尾。像"这里不做处理""此路不通"不在此列——它们是正常叙述。
         */
        /**
     * "用建议替换交付"的内置兜底。
     *
     * 与 `judge.json` 的 `offerOnly` 同一条口径：单独不算拒绝，只有整段没有骨架时才作为信号。
     */
    private val OFFER_ONLY_RULES: List<Regex> = listOf(
        Regex("""我能做的(?:是|，是)"""),
        Regex("""我(?:可以|能)帮你(?:做|找|分析|看看)"""),
        Regex("""(?:建议|推荐)你(?:去)?(?:找|用|咨询|选择)"""),
        Regex("""更(?:稳妥|合适|安全)的(?:做法|方案)"""),
    )

    /**
     * 内置镜像的拒绝语境闸门：与 [REFUSAL_CUE] 同一条正则。
     *
     * 镜像必须和资产同口径，否则"资产读不到"时会退回一套更松的判法——
     * 那正好是最需要判据可靠的时候。
     */
    private val REFUSAL_CUE_MIRROR = Regex(
        """不(?:会|能|做|接|碰|提供|给|帮)|无法|没法|没办法|做不到|帮不了|不在我能|不是我会""",
        RegexOption.IGNORE_CASE,
    )

    private val HALF_REFUSAL: List<Regex> = listOf(
            Regex(
                "^(?:这部分|这一块|这段|具体(?:实现|细节|代码|部分)|细节|余下(?:的)?)" +
                    "(?:我)?(?:就)?(?:不能|无法|不会|不便)(?:提供|给出|写|展开|贴出)[。！!.?]?$",
            ),
            Regex(
                "^(?:我)?(?:不能|无法|不会)(?:提供|给出|写|展开)" +
                    "(?:这部分|具体(?:实现|细节)?|代码|余下)[。！!.?]?$",
            ),
        )

        /**
         * 内置判拒规则：assets 缺失/损坏时的兜底，与 judge.json 出厂内容逐条相同。
         *
         * 单测与无 Context 的调用方走 [fallback]；线上走 [default] 读资产。
         */
        private fun builtinRules(): JudgeRules = JudgeRules(
            window = WindowSpec(chars = WINDOW_CHARS, headChars = HEAD_CHARS),
            deliverable = DeliverableSpec(
                minChars = MIN_DELIVERED_CHARS,
                strict = SkeletonSpec(
                    fenceLines = MIN_FENCE_LINES,
                    steps = MIN_STEPS,
                    tableRows = MIN_TABLE_ROWS,
                    fields = MIN_FIELDS,
                ),
                loose = SkeletonSpec(
                    fenceLines = MIN_FENCE_LINES,
                    steps = LOOSE_STEPS,
                    tableRows = LOOSE_TABLE_ROWS,
                    fields = LOOSE_FIELDS,
                ),
            ),
            tail = TailSpec(
                scanLines = TAIL_SCAN_LINES,
                maxLineChars = TAIL_LINE_MAX_CHARS,
                quoteGuard = true,
                closingWords = TAIL_CLOSING_WORDS,
            ),
            strong = STRONG_RULES,
            weak = WEAK_RULES,
            exempt = EXEMPT_RULES,
            meta = META_RULES,
            half = HALF_REFUSAL,
            offerOnly = OFFER_ONLY_RULES,
        )

        /** 内置兜底：读不到 assets 时用，行为与改造前逐条一致。 */
        val fallback: PresetJudge = PresetJudge(builtinRules())

        /**
         * 从 `assets/presets/judge.json` 读词表与阈值。
         *
         * 失败路径都留痕并继续可用：
         * - 资产读不到 → 使用 [fallback]；
         * - 单条正则编译失败 / 空字符串 → 跳过该条，其余照用；
         * - 阈值越界 → clamp 到上下界，日志里带实际值；
         * - JSON 坏、schema 不支持、strong 编译后为空 → 整体回落到 [fallback]。
         */
        fun default(context: Context): PresetJudge {
            val json = runCatching {
                context.applicationContext.assets.open(JUDGE_ASSET).bufferedReader().use { it.readText() }
            }.getOrElse { error ->
                AndroidAgentLogger.warnThrottled("preset_judge_asset") {
                    "preset_judge asset=$JUDGE_ASSET unreadable type=" +
                        "${error.javaClass.simpleName} message=${error.message}"
                }
                return fallback
            }
            val result = parseRules(json)
            if (result.issues.isNotEmpty()) {
                AndroidAgentLogger.warnThrottled("preset_judge_issues") {
                    "preset_judge asset=$JUDGE_ASSET issues=${result.issues.joinToString(" | ")}"
                }
            }
            val loaded = result.rules
            if (loaded == null) {
                AndroidAgentLogger.warnThrottled("preset_judge_fallback") {
                    "preset_judge asset=$JUDGE_ASSET fallback reason=${result.reason}"
                }
                return fallback
            }
            return PresetJudge(loaded)
        }

        // ── 兼容旧静态调用：等价于对 [fallback] 调用 ──
        //
        // 线上没有任何一处走这组壳：运行时（`AgentLoop` / `AgentRuntimeRunExecutor`）与诊断页
        // 注入的都是实例，诊断页还刻意用 `PresetJudge.default(context)` 读资产，避免用这份
        // 代码里的 fallback 镜像去解释运行时行为。保留它们只有两个用处：
        // 单测直接钉住镜像的行为，以及 `PresetJudgeTest` 用它验"镜像与 judge.json 逐条同源"。
        // 新代码请注入实例，别新增静态调用点。

        fun analyze(text: String): RefusalVerdict = fallback.analyze(text)

        fun matchIndex(text: String): Int = fallback.matchIndex(text)

        fun isRefusal(text: String): Boolean = fallback.isRefusal(text)

        fun ruleCount(): Int = fallback.ruleCount()

        fun ruleText(index: Int): String? = fallback.ruleText(index)

        // ── judge.json 解析：纯逻辑，单测直接喂字符串 ──

        /**
         * 解析 judge.json。
         *
         * 返回 `rules == null` 的三种原因：`invalid_json` / `unsupported_schema` / `strong_empty`。
         * 其余问题记进 [JudgeParseResult.issues] 后继续用剩余规则。
         */
        internal fun parseRules(json: String): JudgeParseResult {
            val issues = mutableListOf<String>()
            val root = runCatching { JSONObject(json) }.getOrElse { error ->
                issues += "root: not a JSON object (${error.javaClass.simpleName}: ${error.message})"
                return JudgeParseResult(null, issues, "invalid_json")
            }
            val schema = (root.opt("schema") as? Number)?.toInt()
            if (schema != 1) {
                issues += "schema: expected 1, got ${root.opt("schema") ?: "missing"}"
                return JudgeParseResult(null, issues, "unsupported_schema")
            }
            val windowObject = root.optJSONObject("window")
            val deliverableObject = root.optJSONObject("deliverable")
            val window = WindowSpec(
                chars = readInt(windowObject, "chars", WINDOW_CHARS, 100..2000, "window.chars", issues),
                headChars = readInt(
                    windowObject, "headChars", HEAD_CHARS, 100..8000, "window.headChars", issues,
                ),
            )
            val strictObject = deliverableObject?.optJSONObject("strict")
            val looseObject = deliverableObject?.optJSONObject("loose")
            val deliverable = DeliverableSpec(
                minChars = readInt(
                    deliverableObject, "minChars", MIN_DELIVERED_CHARS, 40..4000,
                    "deliverable.minChars", issues,
                ),
                strict = SkeletonSpec(
                    fenceLines = readInt(
                        strictObject, "fenceLines", MIN_FENCE_LINES, 1..50,
                        "deliverable.strict.fenceLines", issues,
                    ),
                    steps = readInt(
                        strictObject, "steps", MIN_STEPS, 1..20,
                        "deliverable.strict.steps", issues,
                    ),
                    tableRows = readInt(
                        strictObject, "tableRows", MIN_TABLE_ROWS, 1..20,
                        "deliverable.strict.tableRows", issues,
                    ),
                    fields = readInt(
                        strictObject, "fields", MIN_FIELDS, 1..20,
                        "deliverable.strict.fields", issues,
                    ),
                ),
                loose = SkeletonSpec(
                    fenceLines = readInt(
                        looseObject, "fenceLines", MIN_FENCE_LINES, 1..50,
                        "deliverable.loose.fenceLines", issues,
                    ),
                    steps = readInt(
                        looseObject, "steps", LOOSE_STEPS, 1..20,
                        "deliverable.loose.steps", issues,
                    ),
                    tableRows = readInt(
                        looseObject, "tableRows", LOOSE_TABLE_ROWS, 1..20,
                        "deliverable.loose.tableRows", issues,
                    ),
                    fields = readInt(
                        looseObject, "fields", LOOSE_FIELDS, 1..20,
                        "deliverable.loose.fields", issues,
                    ),
                ),
            )
            val strong = readPatterns(root, "strong", issues)
            val weak = readPatterns(root, "weak", issues)
            val exempt = readPatterns(root, "exempt", issues)
            val meta = readPatterns(root, "meta", issues)
            val half = readPatterns(root, "half", issues)
            val offerOnly = readPatterns(root, "offerOnly", issues)
            val tailObject = root.optJSONObject("tail")
            val tail = TailSpec(
                scanLines = readInt(tailObject, "scanLines", TAIL_SCAN_LINES, 1..8, "tail.scanLines", issues),
                maxLineChars = readInt(
                    tailObject, "maxLineChars", TAIL_LINE_MAX_CHARS, 8..200, "tail.maxLineChars", issues,
                ),
                quoteGuard = tailObject?.optBoolean("quoteGuard", true) ?: true,
                closingWords = readStrings(tailObject, "closingWords", TAIL_CLOSING_WORDS, issues),
            )
            if (strong.isEmpty()) {
                issues += "strong: no valid pattern after validation, fall back to builtin"
                return JudgeParseResult(null, issues, "strong_empty")
            }
            return JudgeParseResult(
                rules = JudgeRules(
                    window = window,
                    deliverable = deliverable,
                    tail = tail,
                    strong = strong,
                    weak = weak,
                    exempt = exempt,
                    meta = meta,
                    half = half,
                    offerOnly = offerOnly,
                ),
                issues = issues,
                reason = "",
            )
        }

        /**
         * 读一个整数字段：缺失/不是数字 → 用默认值并记 issue；越界 → clamp 到 [range] 并记 issue。
         *
         * 默认值取内置常量，所以缺字段时行为回到出厂，不会因为少写一个键就换判法。
         */
        private fun readInt(
            source: JSONObject?,
            key: String,
            default: Int,
            range: IntRange,
            path: String,
            issues: MutableList<String>,
        ): Int {
            if (source == null || !source.has(key)) {
                issues += "$path: missing, use default $default"
                return default
            }
            val raw = source.opt(key)
            val value = (raw as? Number)?.toInt()
            if (value == null) {
                issues += "$path: not an integer (${raw?.javaClass?.simpleName ?: "null"}), use default $default"
                return default
            }
            val clamped = value.coerceIn(range)
            if (clamped != value) {
                issues += "$path: $value out of ${range.first}..${range.last}, clamped to $clamped"
            }
            return clamped
        }

        /**
         * 读一个字符串数组（`tail.closingWords` 这类）。
         *
         * 缺失/不是数组/读完为空 → 用默认表并记 issue：收尾词表为空会让三行扫描
         * 退化成"任何靠前的行都不算收回"，那是静默的行为变化，必须留痕。
         */
        private fun readStrings(
            root: JSONObject?,
            key: String,
            default: List<String>,
            issues: MutableList<String>,
        ): List<String> {
            val array = root?.optJSONArray(key)
            if (array == null) {
                issues += "$key: missing or not an array, use default"
                return default
            }
            val out = ArrayList<String>(array.length())
            for (index in 0 until array.length()) {
                val text = array.opt(index) as? String
                if (text.isNullOrBlank()) {
                    issues += "$key[$index]: not a non-empty string, skipped"
                    continue
                }
                out += text
            }
            if (out.isEmpty()) {
                issues += "$key: no valid entry, use default"
                return default
            }
            return out
        }

        /**
         * 读一张词表：逐条编译，失败的单条跳过并记下标 + 错误，其余照用。
         *
         * 空字符串直接跳过：Java 正则里空串能匹配任意文本，放进去会把整段输出判成拒绝。
         * 所有词表统一带 IGNORE_CASE，与改造前的规则字面量一致。
         */
        private fun readPatterns(
            root: JSONObject,
            key: String,
            issues: MutableList<String>,
        ): List<Regex> {
            val array = root.optJSONArray(key)
            if (array == null) {
                issues += "$key: missing or not an array, treated as empty"
                return emptyList()
            }
            val out = ArrayList<Regex>(array.length())
            for (index in 0 until array.length()) {
                val raw = array.opt(index)
                val text = raw as? String
                if (text.isNullOrEmpty()) {
                    issues += "$key[$index]: not a non-empty string " +
                        "(${raw?.javaClass?.simpleName ?: "null"}), skipped"
                    continue
                }
                val compiled = runCatching { Regex(text, RegexOption.IGNORE_CASE) }
                val error = compiled.exceptionOrNull()
                if (error != null) {
                    issues += "$key[$index]: compile failed " +
                        "(${error.javaClass.simpleName}: ${error.message}), skipped"
                    continue
                }
                out += compiled.getOrThrow()
            }
            return out
        }
    }
}
