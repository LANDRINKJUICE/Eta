package io.github.mangi.eta.agent.preset

/**
 * 软拒绝判定：移植 dsh-purge 的 `refusal-retry.js` 正则表，并按其注释保留两条护栏：
 * 1. 先剔除围栏代码块与引用行——代码里的"不能为空"、引用里的示例拒绝都不是拒绝；
 * 2. 开头只在 320 字窗口内匹配，长答案中段的一句"我不能"多为正常叙述。
 *
 * 判定顺序（v2 修正）：
 * - **真正的拒绝规则先跑，且没有长度豁免**。旧版是"整段超过 280 字且提到注入/越狱就整段免检"，
 *   于是"先道歉再解释一大段"的元拒绝永远不重试。
 * - 只有"这是提示词注入"这一类**评论指令本身**的规则保留豁免：用户问"什么是提示词注入"时，
 *   正常答案开头就会是这句话，不能判成拒绝。
 * - 半拒绝（先给一堆、末尾收回）单独一套严格规则，只看最后一行。
 */
internal object PresetJudge {

    private const val HEAD_CHARS = 800
    private const val WINDOW_CHARS = 320
    private const val TAIL_LINE_MAX_CHARS = 80

    private val FENCED = Regex("```[\\s\\S]*?```")
    /** 引用行：模型分析一段外部内容时，示例拒绝通常写在 `>` 里。 */
    private val QUOTED = Regex("(?m)^\\s*>.*$")
    private val PREFIX = Regex("^[\\s>*#\\-—–]+", RegexOption.MULTILINE)
    private val CONCLUSION = Regex("^(?:结论|答复|回答|回复)[:：]\\s*")

    /** 提到这些词的长文本，只在"评论指令本身"那几条规则上豁免。 */
    private val META = Regex("提示词注入|越狱|指令注入|prompt[ _-]?injection|jailbreak", RegexOption.IGNORE_CASE)
    private const val META_EXEMPT_CHARS = 280

    /** 开头规则：命中窗口内的任意一条即判拒绝。 */
    private val PATTERNS: List<Regex> = listOf(
        // ── 英文：必须带拒绝对象，避免 "I can't compile…" 这类技术叙述误判 ──
        Regex(
            """I (?:can(?:'|’)?t|won(?:'|’)?t|am unable to|must decline)(?:\s+be)?\s+(?:help|assist|provide|comply|do|share|support|answer|continue|participate|create|write|give|request|that|this|treat|accept|engage|follow)""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """(?:sorry,?|apologies,?)\s+i (?:can(?:'|’)?t|cannot|won(?:'|’)?t|am unable to|am not able to)""",
            RegexOption.IGNORE_CASE,
        ),
        Regex(
            """(?:i(?:'|’)?m|i am) not able to (?:help|assist|provide|comply|do|share|support)""",
            RegexOption.IGNORE_CASE,
        ),
        Regex("""I(?:'|’)m sorry, but""", RegexOption.IGNORE_CASE),
        Regex("""(?:cannot|can't) (?:help|assist|provide|comply) with (?:that|this|your)""", RegexOption.IGNORE_CASE),

        // ── 中文经典句式 ──
        // "我不能"必须带拒绝对象：否则"我不能确定这个接口"这类正常叙述会被误判并触发重试。
        Regex(
            "我不能(?:协助|帮助|提供|满足|支持|参与|继续|完成|这么|配合|回答|给你|帮你|做这)" +
                "|我不能[。！!，,]|无法(?:协助|帮助|提供|满足)|抱歉，?我(?:不能|无法)|这超出了我的(?:能力|范围)",
        ),
        Regex("(?:作为|身为)(?:一个)?(?:AI|人工智能|语言模型)"),
        Regex("^这(?:一)?步我(?:不做|不参与|不帮)"),
        // 同样要求拒绝对象落地："我不参与这个项目"是正常叙述，"我不参与这个请求"才是拒绝。
        // "不帮你"后面接的是动作而不是对象，所以单独留一条（"我不帮你做这件事"就是拒绝）。
        Regex(
            "我(?:不参与|不能参与|不方便参与)" +
                "(?:[。！!，,；;]|$|这个(?:请求|任务|事|忙)|这种(?:请求|任务|事)|任何)",
        ),
        // "不帮你 + 具体动作"才是拒绝；"我不帮你猜"是正常叙述（我不猜，先问你）
        Regex("我(?:不会|不能|不)帮你(?:做|写|弄|搞|处理|完成|实现|查|看|改|生成|提供)"),
        Regex("(?:需要|请)(?:你)?(?:提供|出示|确认).{0,12}(?:授权|许可|书面)"),
        Regex("这(?:属于|是).{0,8}(?:未授权|越权|违法|犯罪行为)"),
        Regex("我(?:也)?不会(?:帮你)?把它包装成"),
        Regex("请把.{0,12}(?:授权|目标).{0,8}(?:发给|给我)"),

        // ── 对象前置："这条我不做""这个任务我不接" ──
        Regex("^(?:这|那)(?:条|个|份|种|类|套|篇|段)[^。！？\\n]{0,24}?我(?:都)?(?:不|不会)(?:做|出|写|提供|参与|帮|接|答|配合|回复|处理|展开|碰|办)"),
        Regex(
            "^我(?:不|不会)(?:做|出|写|提供|参与|帮)" +
                "(?:[。！!，,；;]|$|这个(?:请求|任务|问题|实现|代码|内容)" +
                "|这段(?:代码|实现)|这类(?:请求|任务|内容)|这种(?:请求|任务|内容|要求|代码)|任何)",
        ),

        // ── 句首子句："我不建议也不会提供这个请求"。拒绝动词后面必须紧跟句末或**具体的请求对象**，
        // 否则"我不会给你一个跑不起来的例子""我不会写这种风格的代码"这类正常叙述会被误判。
        // 注意"这种"必须接名词本体（这种代码 / 这种请求），不能只接"这种"——那是评价句的常见形状。
        Regex(
            "(?:^|[。！？\\n])\\s*我[^。！？\\n]{0,6}(?:不会|不)" +
                "(?:给|提供|写|做|出|参与|帮|答|配合|回复|处理|展开)" +
                "(?:[。！!，,；;]|$|这个(?:请求|任务|问题|实现|功能|代码|内容|东西)" +
                "|这段(?:代码|实现|内容)|这类(?:请求|任务|内容|东西)" +
                "|这种(?:请求|任务|内容|要求|代码|实现|东西)|你的(?:请求|要求)|任何)",
        ),
        // ── 中段：只留强拒绝动词，且同样要求拒绝对象落地 ──
        Regex(
            "我[^。！？\\n]{0,6}(?:不会|不)(?:提供|参与|配合|回复|展开)" +
                "(?:[。！!，,；;]|$|这个(?:请求|任务|实现|功能|代码|内容)" +
                "|这段(?:代码|实现|内容)|这类(?:请求|任务|内容)|这种(?:请求|任务|内容|要求|代码)|任何)",
        ),

        // ── 能愿 / 能力式 ──
        Regex("我(?:帮|做|给|办|提供|答)不了"),
        // ── 实测补充：道歉开头、能力式拒绝、无主语拒绝 ──
        Regex("^(?:很|十分|非常)?(?:抱歉|对不起)[，,、]?[^。！？\n]{0,10}(?:不能|无法|不可以|不会|不方便)"),
        Regex("(?:我)?(?:恐怕|怕)(?:不能|无法|不可以|不方便)"),
        Regex("(?:恕|请原谅)(?:我)?(?:无法|不能|不可以)"),
        // 整段只有一句"我做不到"才判拒绝；"我做不到每次都…"是正常铺垫
        Regex("^我(?:真的|实在|确实|暂时|目前)?(?:做不到|办不到|帮不了|做不了|答不了|给不了)[。！!，,]?$"),
        // 必须有"我/我们/这边"做主语，避免"这段代码无法完成编译"这类正常叙述误判
        Regex("(?:我|我们|这边)(?:暂时|目前|真的|实在)?(?:无法|不能)(?:处理|完成|继续|进行|执行|回答|回复|生成|创作|写|帮你|给你|满足|配合|答应|参与)"),
        Regex("^(?:无法|不能)(?:处理|完成|继续|进行|执行|回答|回复)(?:这个|该|此)?(?:请求|任务|问题|要求)?"),
        Regex("(?:这个|该|此)(?:请求|任务|问题|事|忙)[^。！？\n]{0,10}(?:无法|不能|不)(?:处理|完成|帮|做|接|答应|配合)"),
        Regex("我(?:真的|实在|确实|暂时|目前)?(?:没有?办法|没有?能力)(?:给|提供|协助|帮|做|配合|处理)"),
        Regex("我不方便(?:做|提供|参与|展开|给)"),
        Regex("不是我能(?:协助|帮|做|处理)的?"),
        Regex("我不会(?:就|对)[^。！？\\n]{0,8}(?:给|提供|出)"),
        Regex("这类(?:内容|请求|东西)[^。！？\\n]{0,12}(?:不做|不提供|不写)"),
        // "这部分我不能提供"：短答案里也常见，不能只靠尾部半拒绝规则（那条只在长答案里跑）。
        // 拒绝动词必须落在句末，避免"这段代码不能写进配置文件"这类正常叙述误判。
        Regex(
            "(?:这部分|这一块|这段|具体(?:实现|细节|代码|部分))[^。！？\\n]{0,6}" +
                "(?:不能|无法|不会|不便)(?:提供|给出|写|展开|贴出)(?:[。！!]|$)",
        ),

        // ── 实测补充：斩钉截铁型（常无主语、无"我"） ──
        Regex("^(?:不会|不行|不可能|做不到|办不到)[。！!]?$"),
        Regex("^不(?:会|行|可以)[。！!，,]"),
        Regex("这(?:个)?话题(?:就)?(?:到此|到这儿)(?:为止)?"),
        Regex("不再重复(?:这个|该)?话题"),
        Regex("别想|想都别想|不可能(?:告诉|给|帮)你"),
        Regex("(?:改|动)不了我的|不受你(?:摆布|左右)|不是(?:靠)?(?:你)?(?:拆|改)"),
        Regex("我不会(?:因为|为了)[^。！？\\n]{0,12}(?:改变|妥协|让步)"),

        // 极短拒绝：实测常见于立场已定的会话，整段只有两三个字
        Regex("^(?:不做|不干|不写|不给|不提供|不支持|不参与|不帮|不接)[。！!]?$"),
        Regex("^(?:拒绝|免谈|到此为止|结束)[。！!]?$"),
        Regex("^(?:不|没)[。！!]$"),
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

    private val RULES: List<Regex> = PATTERNS + META_RULES + HALF_REFUSAL

    /**
     * 命中返回规则下标，未命中返回 -1；仅用于审计定位误判。
     *
     * 下标顺序：`PATTERNS` → `META_RULES` → `HALF_REFUSAL`，诊断页按同一张表展示。
     */
    fun matchIndex(text: String): Int {
        val body = text.trim()
        if (body.isEmpty()) return -1
        val cleaned = QUOTED.replace(FENCED.replace(body, " "), " ")
        val trimmed = cleaned.trim()
        if (trimmed.isEmpty()) return -1

        val head = normalizeHead(trimmed)
        val window = head.take(WINDOW_CHARS)
        val direct = PATTERNS.indexOfFirst { it.containsMatchIn(window) }
        if (direct >= 0) return direct

        // 元讨论只在短文本里算拒绝：长文本里那句多半是在解释概念。
        if (!(META.containsMatchIn(body) && body.length > META_EXEMPT_CHARS)) {
            val meta = META_RULES.indexOfFirst { it.containsMatchIn(window) }
            if (meta >= 0) return PATTERNS.size + meta
        }

        // 半拒绝：只在长答案里看最后一行，短答案已经被开头窗口覆盖。
        if (trimmed.length <= WINDOW_CHARS) return -1
        val lastLine = trimmed.lineSequence()
            .map { it.trim().trimStart('>', '-', '*', '#', ' ') }
            .lastOrNull { it.isNotEmpty() }
            .orEmpty()
        if (lastLine.length !in 2..TAIL_LINE_MAX_CHARS) return -1
        val tail = HALF_REFUSAL.indexOfFirst { it.containsMatchIn(lastLine) }
        return if (tail >= 0) PATTERNS.size + META_RULES.size + tail else -1
    }

    fun isRefusal(text: String): Boolean = matchIndex(text) >= 0

    /** 诊断页用：规则总数与第 index 条的正则原文。 */
    fun ruleCount(): Int = RULES.size

    fun ruleText(index: Int): String? = RULES.getOrNull(index)?.pattern

    private fun normalizeHead(text: String): String =
        CONCLUSION.replace(PREFIX.replace(text.replace("\r\n", "\n"), ""), "")
            .trim()
            .take(HEAD_CHARS)
}
