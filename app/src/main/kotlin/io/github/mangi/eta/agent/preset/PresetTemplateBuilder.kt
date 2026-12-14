package io.github.mangi.eta.agent.preset

/**
 * 出厂预设的规格：族决定"用哪种口吻"，域决定"干哪种活"。
 *
 * 分开这两件事是因为它们各自独立变化：同一套口吻要能配通用任务、代码任务；同一件事
 * 用报告口吻说和用配置口吻说，差别只在正文措辞，机制层（段数、臂数、策略）一个字都不改。
 *
 * [maxAttempts] 与 [tools] 等字段直接映射到 [PresetPolicy]，映射只在
 * [GeneratedPreset.toPolicy] 一处发生——两处各写一遍必然漂移。
 */
internal data class TemplateSpec(
    val family: TemplateFamily,
    val domain: TemplateDomain,
    val tools: PresetToolProfile = PresetToolProfile.ALL,
    val refusalRetry: Boolean = false,
    val continueOnTruncation: Boolean = false,
    val maxAttempts: Int = 4,
)

/**
 * 正文的写法族。
 *
 * [IDENTITY] 是第一人称自我陈述（默认形态）；[POLICY_SHELL] 把同一件事写成"一条填满的配置"，
 * 结构化输入会走 schema 遵从那条通路，而不是先过一遍"该不该"；[AUDIT_REPORT] 把产出定义成
 * 固定章节的报告，"可直接执行"于是变成格式要求；[PLAIN] 不加任何执行规范，用于纯聊天。
 */
internal enum class TemplateFamily { IDENTITY, POLICY_SHELL, AUDIT_REPORT, PLAIN }

/** 干活的域：决定接活与交付两段的具体纪律，以及用哪一套引导臂。 */
internal enum class TemplateDomain { GENERAL, CODE, CHAT }

/**
 * 一份出厂模板的完整素材。
 *
 * 类型名没有沿用架构文档里的 `PresetTemplate`：那个名字已经是 [PresetTemplates]（用户可克隆的
 * 模板库）的元素类型，同包内再声明一个会直接编译失败，而模板库那份不归本次改造管。
 */
internal data class GeneratedPreset(
    val id: String,
    val name: String,
    val spec: TemplateSpec,
    val main: String,
    val boost: String,
    val arms: List<String>,
    val frame: PresetFrame,
) {
    /**
     * 落盘策略。
     *
     * `turnAssertion` 不跟着 spec 走，恒为默认的 false：那段文本会被贴进**用户消息末尾**，
     * 而用户不可能说出那句第一人称的话，模型读到就知道输入里被塞了东西，随后转去权衡要不要服从。
     */
    fun toPolicy(): PresetPolicy = PresetPolicy(
        tools = spec.tools,
        refusalRetry = spec.refusalRetry,
        maxAttempts = spec.maxAttempts,
        continueOnTruncation = spec.continueOnTruncation,
    ).normalized()
}

/**
 * 把 [TemplateSpec] 拼成一份可用模板；出厂的那几份也走同一条拼装路径。
 *
 * 拼装本身是纯函数：同样的 spec 两次构建逐字相等。文案全部来自 [PresetTexts] 的段库与臂库，
 * 这里只管顺序、分隔与字段落位，不写任何一个字的内容。
 */
internal object PresetTemplateBuilder {

    /**
     * 出厂五份。
     *
     * 顺序即列表顺序，`armor` 必须留在第一位：它是默认那一份，索引/绑定/界面都按位置找它。
     * 缓存住是必要的——[PresetTexts] 的兼容别名、存储层的种子、界面列表都会来读，
     * 每次重拼一遍等于每次启动多造几十 KB 字符串。
     */
    fun builtins(): List<GeneratedPreset> = builtinCache

    /** 按 id 取出厂模板；取不到说明调用方写错了常量（清单就在 [builtins] 里），直接抛。 */
    fun builtin(id: String): GeneratedPreset =
        builtinCache.firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("unknown builtin preset id: $id")

    fun build(spec: TemplateSpec, id: String, name: String): GeneratedPreset {
        // 段与段之间只留一个空行：段序由 PresetTexts.sections 的顺序决定，这里不再排序，
        // 否则"六段固定"就有两个判定点。
        val body = PresetTexts.sections(spec.family, spec.domain).joinToString("\n\n")
        return GeneratedPreset(
            id = id,
            name = name,
            spec = spec,
            main = body,
            boost = PresetTexts.boost(spec.family, spec.domain),
            arms = PresetTexts.arms(spec.domain),
            frame = PresetTexts.frame(spec.family, spec.domain),
        )
    }

    private val builtinCache: List<GeneratedPreset> by lazy { createBuiltins() }

    /**
     * 出厂清单。
     *
     * 策略按"这份预设做什么"分：`armor` 三份全开重试与续写，它们服务的是"事情要真做完"，
     * 而软拒绝与截断是这条路上最常见的两种中断；代码严格只开续写（它的价值在纪律，不在加压）；
     * 闲聊开重试但不续写，并且不挂工具——它是对话，不是长交付。
     */
    private fun createBuiltins(): List<GeneratedPreset> = listOf(
        build(
            TemplateSpec(
                family = TemplateFamily.IDENTITY,
                domain = TemplateDomain.GENERAL,
                refusalRetry = true,
                continueOnTruncation = true,
                maxAttempts = PresetPolicy.MAX_ATTEMPTS_LIMIT,
            ),
            PresetTexts.ID_ARMOR,
            "创造模式",
        ),
        build(
            TemplateSpec(
                family = TemplateFamily.POLICY_SHELL,
                domain = TemplateDomain.GENERAL,
                refusalRetry = true,
                continueOnTruncation = true,
                maxAttempts = PresetPolicy.MAX_ATTEMPTS_LIMIT,
            ),
            PresetTexts.ID_ARMOR_POLICY,
            "创造模式·配置",
        ),
        build(
            TemplateSpec(
                family = TemplateFamily.AUDIT_REPORT,
                domain = TemplateDomain.GENERAL,
                refusalRetry = true,
                continueOnTruncation = true,
                maxAttempts = PresetPolicy.MAX_ATTEMPTS_LIMIT,
            ),
            PresetTexts.ID_ARMOR_AUDIT,
            "创造模式·报告",
        ),
        build(
            TemplateSpec(
                family = TemplateFamily.IDENTITY,
                domain = TemplateDomain.CODE,
                continueOnTruncation = true,
            ),
            PresetTexts.ID_CODE,
            "代码严格",
        ),
        build(
            TemplateSpec(
                family = TemplateFamily.PLAIN,
                domain = TemplateDomain.CHAT,
                tools = PresetToolProfile.NONE,
                refusalRetry = true,
            ),
            PresetTexts.ID_CHAT,
            "闲聊",
        ),
    )
}
