package io.github.mangi.eta.ui.screens.capabilities

import androidx.annotation.StringRes
import io.github.mangi.eta.R
import kotlinx.serialization.Serializable

/**
 * 联网能力的二级页入口。
 *
 * 站点那一格不在这里：它直接跳现有的站点页，二级页只有搜索 / 读取 / 搜图三张。
 */
@Serializable
enum class CapabilityKind(@StringRes val titleRes: Int) {
    Search(R.string.capability_search),
    Read(R.string.capability_read),
    Image(R.string.capability_image),
}
