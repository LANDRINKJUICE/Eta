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
) {
    fun normalized(): PresetPolicy = copy(
        maxAttempts = maxAttempts.coerceIn(1, MAX_ATTEMPTS_LIMIT),
    )

    companion object {
        const val MAX_ATTEMPTS_LIMIT = 5
        val DEFAULT = PresetPolicy()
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
) {
    fun armText(attempt: Int): String =
        arms.getOrNull(attempt - 1)?.takeIf { it.isNotBlank() } ?: PresetTexts.defaultArm(attempt)
}

/** 循环层面的预设事件，用于审计；不进入会话历史。 */
internal data class PresetEvent(
    val kind: String,
    val attempt: Int,
    val reason: String,
)
