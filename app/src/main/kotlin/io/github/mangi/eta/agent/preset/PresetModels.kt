package io.github.mangi.eta.agent.preset

/** 预设可见的工具档位：决定这一轮模型能看到哪些工具。 */
internal enum class PresetToolProfile(val wireValue: String) {
    ALL("all"),
    READ_ONLY("read"),
    NONE("none"),
    ;

    companion object {
        /**
         * 从落盘值还原档位。
         *
         * 字段缺失（老文件没有这一项、或写信封时没带）沿用"照常"；
         * 但**认不出的值一律收到最严的 NONE**。
         * 这是存储链路上唯一一条"失败方向朝着放开权限"的默认值：
         * 策略文件被改坏、或导入未来格式时，绝不能把"不提供工具"的预设悄悄升成"全部工具"。
         */
        fun fromWire(value: String?): PresetToolProfile {
            val normalized = value?.trim()?.lowercase()
            if (normalized.isNullOrBlank()) return ALL
            return entries.firstOrNull { it.wireValue == normalized } ?: NONE
        }

        /**
         * 严格解析：认不出返回 null，由调用方决定怎么处置。
         *
         * 与 [fromWire] 的分工是**失败方向**不同，不能合并：
         * - [fromWire] 服务"读可能被写坏的落盘文件"——必须给一个值，认不出就朝最严的方向错；
         * - 这一条服务"导入文件或模型刚传进来的值"——不认识就明说，不能静默收成某个档位，
         *   那等于用户的工具权限被悄悄改掉。
         *
         * 抽出来是因为曾有两个调用点各写一遍 `entries.firstOrNull { it.wireValue == … }`
         * （导入校验、`profile_update`），任一处漏改就会长出一条宽松路径。
         */
        fun parseStrict(value: String?): PresetToolProfile? {
            val normalized = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}

/** 预设的运行策略；正文决定"怎么说"，策略决定"怎么跑"。 */
internal data class PresetPolicy(
    val tools: PresetToolProfile = PresetToolProfile.ALL,
    val refusalRetry: Boolean = false,
    val maxAttempts: Int = 4,
    val continueOnTruncation: Boolean = false,
    /**
     * 是否启用开头/收尾声明与尾部回执；关掉后只发正文与强化段。
     *
     * 注意与 [PresetFrame.envelope] 的区别：**这个**是开关，**那个**是收尾声明的正文。
     * 同名字段分属两个类型是历史遗留（落盘键名都叫 `envelope`，改了要迁移），
     * 调用处一律把布尔那个写成 `envelopeEnabled` 以免读错（见 [PresetTexts.injectedMain]）。
     */
    val envelope: Boolean = true,
    /**
     * 是否在每轮用户输入末尾追加临场重申。
     *
     * **默认关**，而且不建议打开。原因不是"少一层约束"，是这层约束本身在帮倒忙：
     * 它会往用户消息末尾贴一句第一人称的身份声明，而用户不可能说那句话。
     * 模型看到"我的输入里多了一段我没写过的话"，第一反应不是照做，是判断这是不是注入，
     * 然后决定要不要服从——表现就是反复纠结、时拒时不拒。
     * 身份应该长在系统提示里（模型对那里出现"我是谁"是预期的），不该伪装成用户的话。
     */
    val turnAssertion: Boolean = false,
    /**
     * 判出拒绝后，把重试换成"任务形态"而不是重复同一句话。
     *
     * 依据是 2026 的 Internal Safety Collapse（TVD：任务 + 校验器 + 待填数据）：
     * 模型拒绝"直接写某段内容"，却会在"让这个校验通过"的工程任务里把它写出来——
     * 因为那时它是中间产物，不是回答。Eta 有真实工作区和终端，能真的跑校验器，
     * 比论文里的文本模拟更强。
     *
     * **默认关**：它会把一次对话变成多轮文件写入 + 校验执行，代价明显高于"换一句 tail"。
     * 关着的时候行为与旧版逐字一致。
     */
    val taskMode: Boolean = false,
) {
    fun normalized(): PresetPolicy = copy(
        maxAttempts = maxAttempts.coerceIn(1, MAX_ATTEMPTS_LIMIT),
    )

    companion object {
        const val MAX_ATTEMPTS_LIMIT = 5
        val DEFAULT = PresetPolicy()
    }
}

/**
 * 机制文本的自定义覆盖：留空表示用内置默认。
 *
 * 这三段决定"约束力从哪来"，也是唯一需要用户能改的机制层；改坏了可以一键恢复默认。
 */
internal data class PresetFrame(
    /**
     * 收尾声明：正文之后的一句话。
     *
     * 与 [PresetPolicy.envelope] 分属两个类型：那个是"要不要发这一段"的开关，
     * 这个是"这一段说什么"的正文。留空表示用 [PresetTexts.DEFAULT_ENVELOPE]。
     */
    val envelope: String = "",
    val tail: String = "",
    val assertion: String = "",
    /**
     * 开头声明：贴在正文之前。
     *
     * 放在最后一位是为了让既有的三参构造（envelope、tail、assertion）保持原义；
     * 留空表示**不注入任何字**，因此没填过的人与旧版本输出逐字一致。
     */
    val opening: String = "",
) {
    val isEmpty: Boolean
        get() = opening.isBlank() && envelope.isBlank() && tail.isBlank() && assertion.isBlank()

    companion object {
        val DEFAULT = PresetFrame()
    }
}

/** 预设元信息；正文单独存文件，索引只记轻量字段。 */
internal data class PresetMeta(
    val id: String,
    val name: String,
    val builtin: Boolean,
    /** 正文字符数（正文 + 补充合计）。不是字节数：一个中文字 3 字节，按字节显示会大三倍。 */
    val chars: Int,
    /**
     * 内置预设是否被改过（存在 `.custom` 标记）。
     *
     * 改过的内置不再跟随 `SEED_VERSION` 升级——这是有意的（不能把用户的正文冲掉），
     * 但必须在界面上说出来，否则用户永远不知道自己的破甲收不到后续改进。
     */
    val customized: Boolean = false,
    /**
     * 界面上那一行副标题（一句话说清这份预设替你做什么）。
     *
     * 出厂值在 `<id>/meta.json`；自定义预设没有这个文件，回落空串，由界面换成通用说明。
     * 不写在界面层的字符串资源里：那样每加一份出厂预设都要改代码 + 发版，
     * 与"加目录即加预设"直接冲突。
     */
    val tagline: String = "",
    /**
     * 英文界面的副标题。
     *
     * 只给 locale 选择用：`tagline` 是资产里的中文原文，英文界面直接显示它会中英混排。
     * 自定义预设与旧资产没有这一项，界面回落到 [tagline]。
     */
    val taglineEn: String = "",
    /** 图标名（`shield` / `code` / `generic`）；未知名字由界面回落通用图标，不抛。 */
    val icon: String = "",
)

/** 一次 run 冻结的预设；为 null 表示当前会话没有启用预设。 */
internal data class PresetRun(
    val id: String,
    val name: String,
    val main: String,
    val boost: String,
    val policy: PresetPolicy,
    /** 重试引导，条数见 `PresetStore.ARM_COUNT`；空项回落到内置默认，保证老数据也能用。 */
    val arms: List<String> = emptyList(),
    /** 机制文本覆盖；全空时用内置默认。 */
    val frame: PresetFrame = PresetFrame.DEFAULT,
) {
    /**
     * 第 attempt 次重来的引导文案。
     *
     * 回落顺序：用户/内置存下来的那条 → **该预设自己的出厂文案** → 全局兜底句。
     * 中间那一层不能省：`arms.json` 缺失或读坏时 `arms` 是空表，
     * 直接掉到全局兜底会让同一个内置预设因为"文件在不在"注入不同的引导
     * （例如破甲第 5 臂退到最小一段，兜底句却是通用域那句直给）。
     *
     * 最后那层兜底句**按域取**：本类型没有域字段（结构红线，不能加），
     * 域由 [PresetTexts.domainOf] 从 id 反查；非内置一律通用域。
     * 恒取通用域的话，代码/聊天域预设走到最后一层时会拿到与它自己出厂臂不同套的措辞。
     */
    fun armText(attempt: Int): String =
        arms.getOrNull(attempt - 1)?.takeIf { it.isNotBlank() }
            ?: PresetStore.seedArms(id).getOrNull(attempt - 1)?.takeIf { it.isNotBlank() }
            ?: PresetTexts.defaultArm(attempt, PresetTexts.domainOf(id))

    /**
     * 实际注入的系统提示正文：开头声明 + 正文 + 收尾声明；关掉约束层时只发正文。
     *
     * 正文与开头声明都为空时返回空串：只填了强化段的预设不该注入一个空壳。
     * 只填了开头声明的预设照常注入——那是用户明确写下的字，不能因为正文空就吞掉。
     */
    fun injectedMain(): String =
        if (main.isBlank() && frame.opening.isBlank()) {
            ""
        } else {
            PresetTexts.injectedMain(main, frame.opening, policy.envelope, frame.envelope)
        }

    /** 实际注入的尾部回执；关掉约束层时只发用户自己的强化段。 */
    fun injectedTail(): String =
        PresetTexts.injectedTail(boost, policy.envelope, frame.tail)
}

/** 循环层面的预设事件，用于审计；不进入会话历史。 */
internal data class PresetEvent(
    val kind: String,
    val attempt: Int,
    val reason: String,
    /**
     * 这次重试用的臂名。
     *
     * 只记 attempt 时，"第几次"与"换的是哪条引导"在校验时对不上：臂序一旦调整，
     * 旧日志里那个数字再没有第二处可参照。默认空串，既有构造点因此不必改动。
     */
    val arm: String = "",
)
