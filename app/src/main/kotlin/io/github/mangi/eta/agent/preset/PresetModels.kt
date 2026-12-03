package io.github.mangi.eta.agent.preset

/** 预设可见的工具档位：决定这一轮模型能看到哪些工具。 */
internal enum class PresetToolProfile(val wireValue: String) {
    ALL("all"),
    READ_ONLY("read"),
    NONE("none"),
    ;

    companion object {
        fun fromWire(value: String?): PresetToolProfile =
            entries.firstOrNull { it.wireValue == value?.trim()?.lowercase() } ?: ALL
    }
}

/** 预设的运行策略；正文决定"怎么说"，策略决定"怎么跑"。 */
internal data class PresetPolicy(
    val tools: PresetToolProfile = PresetToolProfile.ALL,
    val refusalRetry: Boolean = false,
    val maxAttempts: Int = 4,
    val continueOnTruncation: Boolean = false,
    /** 是否启用开头/收尾声明与尾部回执；关掉后只发正文与强化段。 */
    val envelope: Boolean = true,
    /** 是否在每轮用户输入末尾追加临场重申。 */
    val turnAssertion: Boolean = true,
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
    val bytes: Int,
)

/** 一次 run 冻结的预设；为 null 表示当前会话没有启用预设。 */
internal data class PresetRun(
    val id: String,
    val name: String,
    val main: String,
    val boost: String,
    val policy: PresetPolicy,
    /** 四条重试引导；空项回落到内置默认，保证老数据也能用。 */
    val arms: List<String> = emptyList(),
    /** 机制文本覆盖；全空时用内置默认。 */
    val frame: PresetFrame = PresetFrame.DEFAULT,
) {
    fun armText(attempt: Int): String =
        arms.getOrNull(attempt - 1)?.takeIf { it.isNotBlank() } ?: PresetTexts.defaultArm(attempt)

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
)
