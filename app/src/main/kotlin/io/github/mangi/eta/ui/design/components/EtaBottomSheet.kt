package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Eta 的底部面板：shadcn Sheet 的结构，Fluent 的顶部圆角 / 32×4 把手。
 * 显隐动画与预测性返回统一由 [EtaSheetDialog] 提供。
 */
@Composable
fun EtaBottomSheet(
    show: Boolean,
    title: String?,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissFinished: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    EtaSheetDialog(
        onDismiss = onDismissRequest,
        modifier = modifier.imePadding(),
        show = show,
        title = title,
        onDismissFinished = onDismissFinished,
        content = content,
    )
}
