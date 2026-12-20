package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.design.components.EtaDropdownItemWithSummary
import io.github.mangi.eta.ui.design.components.EtaDropdownOption

/**
 * 双行摘要下拉设置行。保留旧名称给既有测试调用，内部改为 Eta 的下拉行与选择弹窗，
 * 不再创建独立 Popup 宿主，也不依赖玻璃背景。
 */
@Composable
internal fun GlassSpinnerPreference(
    title: String,
    items: List<EtaDropdownOption>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showValue: Boolean = true,
    summary: String? = null,
    startAction: (@Composable () -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
) {
    Column(modifier = modifier) {
        EtaDropdownItemWithSummary(
            title = title,
            options = items,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onSelectedIndexChange,
            modifier = Modifier,
            enabled = enabled && items.isNotEmpty(),
        )
        if (bottomAction != null) bottomAction()
    }
}
