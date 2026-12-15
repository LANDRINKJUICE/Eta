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
 * 菜单项会显示运行状态（见 [RuntimePanelState]）：只有「运行中」的项长按才有意义，
 * 用户不用先按一次才知道它没在跑。
 */
internal enum class RuntimePanelEntry(
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
) {
    MAGPIE(R.string.action_open_magpie, R.drawable.ic_magpie),
    DSH(R.string.action_open_dsh, R.drawable.ic_dsh),
    OPENCODE(R.string.action_open_opencode, R.drawable.ic_opencode),
}

/**
 * 菜单项要显示的运行状态。
 *
 * 探测代价不一样：Magpie 与 Opencode 端口固定/可读日志，探测便宜；dsh 要读守护记录。
 * 所以状态由调用方在菜单展开时统一探一次，随菜单一起渲染，而不是每次长按才问。
 */
internal enum class RuntimePanelState(@param:StringRes val labelRes: Int) {
    /** 正在跑：长按会停止它。 */
    RUNNING(R.string.runtime_state_running),

    /** 已安装但没在跑：长按没有意义，提示未运行。 */
    STOPPED(R.string.runtime_state_stopped),
}
