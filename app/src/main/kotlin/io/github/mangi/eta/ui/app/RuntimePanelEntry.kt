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
 */
internal enum class RuntimePanelEntry(
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
) {
    MAGPIE(R.string.action_open_magpie, R.drawable.ic_magpie),
    DSH(R.string.action_open_dsh, R.drawable.ic_dsh),
    OPENCODE(R.string.action_open_opencode, R.drawable.ic_opencode),
}
