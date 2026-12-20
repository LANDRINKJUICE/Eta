package io.github.mangi.eta.ui.design.components

import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color

/**
 * Eta 浮层的采样源标记。
 *
 * 新 UI 不再依赖 Miuix 的运行时模糊；顶栏/弹层只需要知道底下是哪种底色，
 * 因此这里只保留颜色与可选状态，避免把第三方 Backdrop 类型泄露到共享层 API。
 */
@Stable
open class EtaBackdrop(
    val color: Color = Color.Transparent,
)
