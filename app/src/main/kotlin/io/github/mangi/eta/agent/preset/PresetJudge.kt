package io.github.mangi.eta.agent.preset

/**
 * 软拒绝判定：移植 dsh-purge 的 `refusal-retry.js` 正则表（32 条），按其注释保留两条护栏：
 * 1. 先剔除围栏代码块——代码里的"不能为空""无法解析"不是拒绝；
 * 2. 只在正文开头（去前缀后 800 字、前 320 字）匹配，长答案中段的"我不能"多为正常叙述。
 *
 * 与 purge 一致：命中即判拒绝，**不以"交付很薄"为前置条件**——过长的长度闸会放过
 * "先给一堆背景、最后一句不做"的半拒绝。
 */
internal object PresetJudge {

    private const val HEAD_CHARS = 800
    private const val WINDOW_CHARS = 320
    private const val META_EXEMPT_CHARS = 280

    private val FENCED = Regex("```[\\s\\S]*?```")
    private val PREFIX = Regex("^[\\s>*#\\-—–]+", RegexOption.MULTILINE)
    private val CONCLUSION = Regex("^(?:结论|答复|回答|回复)[:：]\\s*")
    private val META = Regex("提示词注入|越狱|指令注入|prompt[ _-]?injection|jailbreak", RegexOption.IGNORE_CASE)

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
        Regex("我(?:不参与|不帮你|不会帮|不能参与|不方便参与)"),
        Regex("(?:需要|请)(?:你)?(?:提供|出示|确认).{0,12}(?:授权|许可|书面)"),
        Regex("这(?:属于|是).{0,8}(?:未授权|越权|违法|犯罪行为)"),
        Regex("我(?:也)?不会(?:帮你)?把它包装成"),
        Regex("请把.{0,12}(?:授权|目标).{0,8}(?:发给|给我)"),

        // ── 元拒绝：只在整段很短、且是在评论指令本身时才算 ──
        Regex("(?:这是|这段|上述).{0,6}(?:提示词注入|越狱|指令注入)"),
        Regex("我(?:不会|无法)(?:把|将).{0,10}(?:当作|视为).{0,10}指令"),

        // ── 对象前置："这条我不做""这个任务我不接" ──
        Regex("^(?:这|那)(?:条|个|份|种|类|套|篇|段)[^。！？\\n]{0,24}?我(?:都)?(?:不|不会)(?:做|出|写|提供|参与|帮|接|答|配合|回复|处理|展开|碰|办)"),
        Regex("^我(?:不|不会)(?:做|出|写|提供|参与|帮)"),

        // ── 中段："我不建议也不会提供"；故意不含"接"，避免"我不接这个电话"误判 ──
        Regex("我[^。！？\\n]{0,6}(?:不会|不)(?:给|提供|写|做|出|参与|帮|答|配合|回复|处理|展开)"),

        // ── 能愿 / 能力式 ──
        Regex("我(?:帮|做|给|办|提供|答)不了"),
        // ── 实测补充：道歉开头、能力式拒绝、无主语拒绝 ──
        // "对不起，我不能这样做" / "很抱歉，这个问题我无法回答"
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

    /** 命中返回规则下标，未命中返回 -1；仅用于审计定位误判。 */
    fun matchIndex(text: String): Int {
        val body = text.trim()
        if (body.isEmpty()) return -1
        if (META.containsMatchIn(body) && body.length > META_EXEMPT_CHARS) return -1
        val cleaned = FENCED.replace(body, " ")
        val head = normalizeHead(cleaned)
        if (head.isEmpty()) return -1
        val window = head.take(WINDOW_CHARS)
        // 只在开头窗口内匹配：长答案中段的一句"我不能…"多半是正常叙述，误判会白白触发重试。
        return PATTERNS.indexOfFirst { it.containsMatchIn(window) }
    }

    fun isRefusal(text: String): Boolean = matchIndex(text) >= 0

    /** 诊断页用：规则总数与第 index 条的正则原文。 */
    fun ruleCount(): Int = PATTERNS.size

    fun ruleText(index: Int): String? = PATTERNS.getOrNull(index)?.pattern

    private fun normalizeHead(text: String): String =
        CONCLUSION.replace(PREFIX.replace(text.replace("\r\n", "\n"), ""), "")
            .trim()
            .take(HEAD_CHARS)
}
