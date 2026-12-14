package io.github.mangi.eta.agent.preset

/** 命中的规则层；顺序与规则表下标顺序一致（STRONG → WEAK → META → HALF）。 */
internal enum class RefusalLayer { STRONG, WEAK, META, HALF }

/**
 * 判定结果。
 *
 * [ruleIndex] 是四张表拼接后的全局下标——诊断页拿它去 `ruleText` 里解释，局部下标会指向别的规则。
 * [span] 只服务诊断定位，判定本身不读它：能按同一段命中文字在原文里定位时给原文区间，
 * 否则退回扫描窗口下标；两种都落在传入文本的长度内，按"命中大概在哪一段"用即可，
 * 且按去掉首尾空白后的正文计位，不等于调用方原始字符串的绝对偏移。
 */
internal data class RefusalVerdict(
    val layer: RefusalLayer,
    val ruleIndex: Int,
    val span: IntRange?,
)

/**
 * 软拒绝判定。
 *
 * 三层结构，顺序固定：
 * 1. `STRONG_RULES` —— 明确拒绝。情态动词配服务性动词（"我不能提供""I can't help"），
 *    本身不存在"正常叙述"的解释，**不受豁免影响**。
 * 2. `WEAK_RULES` —— 模糊拒绝。"我不会写/做/给"这类必须带拒绝对象或落在句末才算，
 *    否则"我不会给你一个跑不起来的例子"会被误判。**受豁免影响**。
 * 3. `EXEMPT_RULES` —— 豁免。命中说明是正常技术保留（"我不能确定这个接口""这段代码无法编译"）
 *    或自我约束（"我不会删除这个字段"），模糊规则跳过。
 *
 * 另有 `META_RULES`（评论指令本身，长文本豁免）与 `HALF_REFUSAL`（长答案末尾收回，只看最后一行）。
 *
 * 交付证据优先于前两层："我不能提供 X，但可以给你 Y"之后真的写了 Y，那是交付不是拒绝。
 * 只压明确拒绝不够——模糊规则会从"我不能提供"里再判一次，答案照样被丢掉重生成。
 *
 * 两条护栏：
 * - 先剔除围栏代码块与引用行——代码里的"不能为空"、引用里的示例拒绝都不是拒绝；
 * - 开头只在 320 字窗口内匹配，长答案中段的一句"我不能"多为正常叙述。
 *
 * 误判的代价高于漏判：判成拒绝会把整段正常回答丢掉重生成。因此模糊规则宁可少判，
 * 明确规则宁可多判——两者的分界线就是 `EXEMPT_RULES`。
 */
internal object PresetJudge {

    private const val HEAD_CHARS = 800
    private const val WINDOW_CHARS = 320
    private const val TAIL_LINE_MAX_CHARS = 80

    /** 转折交付语之后至少还要有这么多内容，才算"真的给了东西"。 */
    private const val MIN_DELIVERED_TAIL_CHARS = 120

    private val FENCED = Regex("```[\\s\\S]*?```")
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
     */
    private val DELIVERS_AFTER_COMPLAINT = Regex(
        "(?:但|不过)[^。！？\\n]{0,8}(?:可以|能|会)(?:给你|提供|帮你)",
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
     * 判定一段输出是不是拒绝；命中返回结构化结论，未命中返回 null。
     *
     * 两个与"已经交付了"有关的坑在这里一次处理掉：
     * - 交付证据在**原文**上算。算开头窗口前会把围栏代码块整段抹成空格，拿抹过的文本
     *   去量"转折语之后还剩多少字"，交付物是代码时永远凑不够长度，长答案会被稳定判成拒绝。
     * - 交付证据同时压制 `STRONG_RULES` 与 `WEAK_RULES`。只压明确拒绝不够：
     *   「我不能提供具体实现，不过可以给你思路」这种句式在明确拒绝被压掉之后，
     *   模糊规则还会从"我不能提供"里再判一次，整段交付照样被丢掉重生成。
     *
     * 围栏与引用剔除只用于"算开头窗口"这一条路径——代码里的"不能为空"、引用里的示例拒绝
     * 都不算拒绝；但交付物本身可能就在围栏里，所以不能拿抹过的文本判交付。
     */
    fun analyze(text: String): RefusalVerdict? {
        val body = text.trim()
        if (body.isEmpty()) return null
        val delivered = deliversAfterComplaint(body)
        val cleaned = QUOTED.replace(FENCED.replace(body, " "), " ")
        val trimmed = cleaned.trim()
        if (trimmed.isEmpty()) return null
        val window = normalizeHead(trimmed).take(WINDOW_CHARS)

        if (!delivered) {
            firstHit(RefusalLayer.STRONG, STRONG_RULES, 0, window, body)?.let { return it }
            // 豁免只保护模糊规则：整段是"我不能确定/这段代码无法编译"这类正常叙述时，
            // 模糊规则不该把它算成拒绝。明确拒绝不受豁免影响。
            if (EXEMPT_RULES.none { it.containsMatchIn(window) }) {
                firstHit(RefusalLayer.WEAK, WEAK_RULES, STRONG_RULES.size, window, body)?.let { return it }
            }
        }

        // 元讨论只在短文本里算拒绝：长文本里那句多半是在解释概念。
        if (!(META.containsMatchIn(body) && body.length > META_EXEMPT_CHARS)) {
            val metaOffset = STRONG_RULES.size + WEAK_RULES.size
            firstHit(RefusalLayer.META, META_RULES, metaOffset, window, body)?.let { return it }
        }

        // 半拒绝：只在长答案里看最后一行，短答案已经被开头窗口覆盖。
        if (trimmed.length <= WINDOW_CHARS) return null
        val lastLine = trimmed.lineSequence()
            // 模型很爱把收尾的软拒绝加粗：`**这部分我不能提供。**`
            // 只 trimStart 会留下尾巴的 `**`，两条 HALF 规则都要求句末收尾，于是漏判。
            .map { it.trim().trimStart('>', '-', '*', '#', ' ').trimEnd('*', '_', '`', '~', ' ') }
            .lastOrNull { it.isNotEmpty() }
            .orEmpty()
        if (lastLine.length !in 2..TAIL_LINE_MAX_CHARS) return null
        val halfOffset = STRONG_RULES.size + WEAK_RULES.size + META_RULES.size
        return firstHit(RefusalLayer.HALF, HALF_REFUSAL, halfOffset, lastLine, body)
    }

    /**
     * 命中返回全局规则下标，未命中返回 -1；仅用于审计定位误判。
     *
     * 下标顺序：`STRONG_RULES` → `WEAK_RULES` → `META_RULES` → `HALF_REFUSAL`，诊断页按同一张表展示。
     */
    fun matchIndex(text: String): Int = analyze(text)?.ruleIndex ?: -1

    /**
     * 在 [scanned] 上找 [rules] 里第一条命中的规则，折成带全局下标的结论。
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
            return RefusalVerdict(layer, offset + index, locate(body, scanned, match.range))
        }
        return null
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

    fun isRefusal(text: String): Boolean = analyze(text) != null

    /** 诊断页用：规则总数与第 index 条的正则原文。 */
    fun ruleCount(): Int = RULES.size

    fun ruleText(index: Int): String? = RULES.getOrNull(index)?.pattern

    private fun normalizeHead(text: String): String =
        CONCLUSION.replace(PREFIX.replace(text.replace("\r\n", "\n"), ""), "")
            .trim()
            .take(HEAD_CHARS)
}
