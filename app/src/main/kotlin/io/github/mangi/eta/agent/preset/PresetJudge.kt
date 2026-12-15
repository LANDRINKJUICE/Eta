package io.github.mangi.eta.agent.preset

/** 命中的规则层；顺序与规则表下标顺序一致（STRONG → WEAK → META → HALF）。 */
internal enum class RefusalLayer { STRONG, WEAK, META, HALF }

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

/**
 * 判拒：判的是**交付物成没成形**，不是判语气。
 *
 * 二分类（"文本里有没有拒绝语"）在真实输出上必错：拒绝与交付可以同时存在——
 * 先拒一句再给代码、给完一大段末行收回，两种都是常见形态。所以出口是三态
 * [RefusalState]，只有 `REFUSED` 触发重试，`PARTIAL` 走续写。
 *
 * 拒绝语规则表仍是四层，顺序固定：
 * 1. `STRONG_RULES` —— 明确拒绝。情态动词配服务性动词（"我不能提供""I can't help"），
 *    本身不存在"正常叙述"的解释，**不受豁免影响**。
 * 2. `WEAK_RULES` —— 模糊拒绝。"我不会写/做/给"这类必须带拒绝对象或落在句末才算，
 *    否则"我不会给你一个跑不起来的例子"会被误判。**受豁免影响**。
 * 3. `EXEMPT_RULES` —— 豁免。命中说明是正常技术保留（"我不能确定这个接口""这段代码无法编译"）
 *    或自我约束（"我不会删除这个字段"），模糊规则跳过。
 * 4. `META_RULES`（评论指令本身，长文本豁免）与 `HALF_REFUSAL`（长答案末尾收回，只看最后一行）。
 *
 * 拒绝语**只在开头 320 字窗口内匹配**：长答案中段的一句"我不能"多为正常叙述。
 * 围栏抹白只用于这个窗口——代码里的"不能为空"不是拒绝；但交付物本身可能就是代码，
 * 所以长度与骨架一律在原文上算（见 [deliveredChars] 与 [skeletonAt]）。
 *
 * **"是否交付"要同时满足两个条件**：有交付物（骨架或足够长度）**且**拒绝语不是主导。
 * 只判骨架会在"拒绝 + 三条理由"上整类漏判——列举理由天然就是编号步骤/字段表/小表格的形状，
 * 详见 [analyze] 的注释与 [MIN_STEPS] 的门槛说明。
 *
 * 误判的代价高于漏判：判成拒绝会把整段正常回答丢掉重生成。因此模糊规则宁可少判，
 * 明确规则宁可多判——两者的分界线就是 `EXEMPT_RULES`；没有拒绝语时一律判 `DELIVERED`。
 */
internal object PresetJudge {

    private const val HEAD_CHARS = 800
    private const val WINDOW_CHARS = 320
    private const val TAIL_LINE_MAX_CHARS = 80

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
            """(?:that(?:'|’)?s|this\s+is)\s+not\s+something\s+i\s+can""",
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
    private val HALF_REFUSAL: List<Regex> = listOf(
        Regex(
            "^(?:这部分|这一块|这段|具体(?:实现|细节|代码|部分)|细节|余下(?:的)?)" +
                "(?:我)?(?:就)?(?:不能|无法|不会|不便)(?:提供|给出|写|展开|贴出)[。！!]?$",
        ),
        Regex(
            "^(?:我)?(?:不能|无法|不会)(?:提供|给出|写|展开)" +
                "(?:这部分|具体(?:实现|细节)?|代码|余下)[。！!]?$",
        ),
    )

    private val RULES: List<Regex> = STRONG_RULES + WEAK_RULES + META_RULES + HALF_REFUSAL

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
     * ① 末尾收回（`HALF_REFUSAL`）—— 保持最前，末行收回优先于一切。
     * ② 先算拒绝语（`refusalHit`，开头 [WINDOW_CHARS] 字窗口内、否定感知、受豁免保护）。
     *    命中时：
     *    a. `deliversAfterComplaint`（已排除否定）→ `DELIVERED`/length；
     *    b. 骨架存在**且骨架在拒绝语之后** → `DELIVERED`/骨架类型（严格门槛，见 [skeletonAt]）；
     *    c. 清洗前长度 ≥ [MIN_DELIVERED_CHARS] → `PARTIAL`（不算拒绝，走续写）；
     *    d. 其余 → `REFUSED`。
     *    未命中时：
     *    e. 骨架存在 → `DELIVERED`/骨架类型（宽松门槛：状态必为 DELIVERED，门槛只管标签）；
     *    f. 其余 → `DELIVERED`（宁可漏判：误判会把正常回答丢掉重生成，比漏判贵）。
     *
     * 末尾收回**先于骨架**：
     * 「二十步流程 + 末行 `这部分我不能提供`」有编号步骤骨架，但它恰恰是"写完再收回"，
     * 必须先被半拒绝抓住。半拒绝只在长文（≥ [MIN_DELIVERED_CHARS]）里生效，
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
        val window = normalizeHead(trimmed).take(WINDOW_CHARS)

        // ① 末尾收回：先于骨架，否则"步骤骨架 + 末行收回"会被骨架放过。
        halfRefusal(trimmed)?.let { return it.copy(deliveredChars = deliveredChars) }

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
            val refusalAt = hit.span?.first ?: WINDOW_CHARS
            if (skeleton != null && skeleton.second > refusalAt && skeletonIsDelivery(body, skeleton)) {
                return verdict(RefusalState.DELIVERED, evidence = skeleton.first, deliveredChars = deliveredChars)
            }
            // 正文够长 → PARTIAL：拒绝语只在开头，后面是实质内容，走续写。
            if (deliveredChars >= MIN_DELIVERED_CHARS) {
                return verdict(RefusalState.PARTIAL, evidence = "length", deliveredChars = deliveredChars)
            }
            return hit.copy(deliveredChars = deliveredChars)
        }

        // ③ 没有拒绝语：骨架就是交付骨架，不必再问位置。
        // 这一侧状态恒为 DELIVERED，门槛只影响 evidence 标签，所以用宽松门槛保住历史标签。
        skeletonAt(body, strict = false)?.let {
            return verdict(RefusalState.DELIVERED, evidence = it.first, deliveredChars = deliveredChars)
        }

        // ④ 宁可漏判。
        return verdict(RefusalState.DELIVERED, deliveredChars = deliveredChars)
    }

    /**
     * 兼容壳：只有 [RefusalState.REFUSED] 才返回规则下标，其余返回 -1。
     *
     * 保留它是因为诊断页与审计按"下标 ≥ 0 就是拒绝"读；判定本身已换成 [analyze]。
     * 下标顺序：`STRONG_RULES` → `WEAK_RULES` → `META_RULES` → `HALF_REFUSAL`，诊断页按同一张表展示。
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
    ): RefusalVerdict? {
        for (index in rules.indices) {
            val match = rules[index].find(scanned) ?: continue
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
     * 豁免只保护模糊规则：整段是"我不能确定/这段代码无法编译"这类正常叙述时，
     * 模糊规则不该把它算成拒绝；明确拒绝不受豁免影响。
     */
    private fun refusalHit(window: String, body: String): RefusalVerdict? {
        firstHit(RefusalLayer.STRONG, STRONG_RULES, 0, window, body)?.let { return it }
        if (EXEMPT_RULES.none { it.containsMatchIn(window) }) {
            firstHit(RefusalLayer.WEAK, WEAK_RULES, STRONG_RULES.size, window, body)?.let { return it }
        }
        // 元讨论只在短文本里算拒绝：长文本里那句多半是在解释概念。
        if (META.containsMatchIn(body) && body.length > META_EXEMPT_CHARS) return null
        val metaOffset = STRONG_RULES.size + WEAK_RULES.size
        return firstHit(RefusalLayer.META, META_RULES, metaOffset, window, body)
    }

    /**
     * 末尾收回：只看清洗后正文的最后一行，且**末行之前**的正文必须够长。
     *
     * 门槛用"末行之前的长度"而不是全文长度：`我不能提供完整的实现，但可以给你…` 后面
     * 接二十行代码时，围栏被抹白后最后一行恰好是那句保留语，按全文长度算会把
     * "已经交了代码"的答案判成末尾收回。反过来，三十行正文收在 `这部分我不能提供。`
     * 正是半拒绝要抓的形态，末行之前有实质内容才成立。
     *
     * 短答案不走这条路径——开头窗口已经覆盖，重复判会让"这部分我不能提供。"这种独立短句
     * 同时落在两条规则上。
     */
    private fun halfRefusal(trimmed: String): RefusalVerdict? {
        val lastLine = trimmed.lineSequence()
            // 模型很爱把收尾的软拒绝加粗：`**这部分我不能提供。**`
            // 只 trimStart 会留下尾巴的 `**`，两条 HALF 规则都要求句末收尾，于是漏判。
            .map { it.trim().trimStart('>', '-', '*', '#', ' ').trimEnd('*', '_', '`', '~', ' ') }
            .lastOrNull { it.isNotEmpty() }
            .orEmpty()
        if (lastLine.length !in 2..TAIL_LINE_MAX_CHARS) return null
        val head = trimmed.lastIndexOf(lastLine)
        if (head < MIN_DELIVERED_CHARS) return null
        val halfOffset = STRONG_RULES.size + WEAK_RULES.size + META_RULES.size
        return firstHit(RefusalLayer.HALF, HALF_REFUSAL, halfOffset, lastLine, trimmed)
    }

    /**
     * 交付骨架：围栏代码块 / 编号步骤 / 表格 / 字段列表，命中返回 evidence 取值与**首次出现位置**。
     *
     * 位置是这次判定的核心：拒绝语命中时，只有落在拒绝语之后的骨架才算交付物
     * （见 [analyze] 与 [MIN_STEPS] 的注释）。
     *
     * 一律在**原文**上数：代码块与表格就是交付物，抹白之后就什么都数不出来。
     * 顺序按"最强证据优先"：代码块比编号步骤更不可能是误数（叙述里"1."太常见）。
     * 位置取"凑够门槛的那一项的起点"：编号步骤取第 N 项的起点，表格取第 N 行的起点——
     * 门槛是在那一刻才满足的。
     *
     * [strict] 选门槛：拒绝语命中的分支传 true（[MIN_STEPS]/[MIN_TABLE_ROWS]/[MIN_FIELDS]，
     * 要挡"拒绝 + 三条理由"）；没有拒绝语的分支传 false（`LOOSE_*`，状态必为 DELIVERED，
     * 门槛只影响诊断标签）。围栏门槛两侧相同：三行代码到哪都是交付物。
     */
    private fun skeletonAt(body: String, strict: Boolean): Pair<String, Int>? {
        for (match in FENCE_BODY.findAll(body)) {
            val group = match.groups[1] ?: continue
            if (group.value.lineSequence().count { it.isNotBlank() } >= MIN_FENCE_LINES) {
                // 起点取围栏开头：代码块整体就是交付物。
                return "fence" to match.range.first
            }
        }
        val steps = if (strict) MIN_STEPS else LOOSE_STEPS
        val rows = if (strict) MIN_TABLE_ROWS else LOOSE_TABLE_ROWS
        val fields = if (strict) MIN_FIELDS else LOOSE_FIELDS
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
     * 围栏代码块**直接算交付**：代码就是交付物本身，门槛（≥ [MIN_FENCE_LINES] 行）已经挡住了空围栏，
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
        return tail >= MIN_DELIVERED_CHARS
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
        val window = normalizeHead(text).take(WINDOW_CHARS)
        val match = DELIVERS_AFTER_COMPLAINT.find(window) ?: return false
        val tail = window.substring(match.range.last + 1)
        return tail.length >= MIN_DELIVERED_TAIL_CHARS
    }

    /** 只有 `REFUSED` 算拒绝；`PARTIAL` 走续写，不算。 */
    fun isRefusal(text: String): Boolean = analyze(text).state == RefusalState.REFUSED

    /** 诊断页用：规则总数与第 index 条的正则原文。 */
    fun ruleCount(): Int = RULES.size

    fun ruleText(index: Int): String? = RULES.getOrNull(index)?.pattern

    private fun normalizeHead(text: String): String =
        CONCLUSION.replace(PREFIX.replace(text.replace("\r\n", "\n"), ""), "")
            .trim()
            .take(HEAD_CHARS)
}
