package io.github.mangi.eta.ui.screens.capabilities

import androidx.annotation.StringRes

internal data class CapabilityMetric(@StringRes val keyRes: Int, val value: String)

/** 测试连接的结果卡：成功 / 失败 + 键值行 + 预览块或失败说明。 */
internal data class CapabilityTestResult(
    val ok: Boolean,
    val metrics: List<CapabilityMetric>,
    val preview: String?,
    val hint: String?,
)
