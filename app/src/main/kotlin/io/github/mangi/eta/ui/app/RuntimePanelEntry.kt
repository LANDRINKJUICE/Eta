package io.github.mangi.eta.ui.app

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import io.github.mangi.eta.R

/**
 * 会话页溢出菜单里的「外部程序面板」入口。
 *
 * 三个程序都是容器里的独立进程 + 自带网页面板，交互完全一致：
 * 点开 = 启动并打开面板，长按 = 停止。所以菜单只认这个枚举，
 * 不再为每个程序各加一组参数。
 *
 * 菜单项会显示运行状态（见 [RuntimePanelState]）：运行中在行尾亮呼吸灯。
 * 长按一律可用——停止失败后状态可能被判成未运行，禁掉长按就没有重试入口；
 * 能不能停由子菜单里的「关闭 X」自己判断。
 */
internal enum class RuntimePanelEntry(
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
    /** 长按后小菜单里的「关闭 X」文案：不带「打开」前缀。 */
    @param:StringRes val stopLabelRes: Int,
    /** 纯工具名，用于确认框与 Toast（「停止 Opencode?」而不是「停止 打开Opencode?」）。 */
    @param:StringRes val nameRes: Int,
) {
    MAGPIE(R.string.action_open_magpie, R.drawable.ic_magpie, R.string.action_close_magpie, R.string.action_name_magpie),
    DSH(R.string.action_open_dsh, R.drawable.ic_dsh, R.string.action_close_dsh, R.string.action_name_dsh),
    OPENCODE(
        R.string.action_open_opencode,
        R.drawable.ic_opencode,
        R.string.action_close_opencode,
        R.string.action_name_opencode,
    ),
}

/**
 * 菜单项要显示的运行状态。
 *
 * 只有两种，且**只有 [RUNNING] 在界面上留痕**（行尾呼吸灯）；[STOPPED] 就是普通菜单项。
 * 探测代价不一样：Magpie 与 Opencode 端口固定/可读日志，探测便宜；dsh 要读守护记录。
 * 所以状态由调用方在菜单展开时统一探一次，随菜单一起渲染，而不是每次长按才问。
 */
internal enum class RuntimePanelState {
    /** 正在跑：长按会停止它。 */
    RUNNING,

    /** 已安装但没在跑：长按没有意义，点按直接启动。 */
    STOPPED,
}
