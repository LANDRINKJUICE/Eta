package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * Eta 的底部面板：shadcn Sheet 的结构，Fluent 的 12dp 顶部圆角 / 32×4 把手 / 无装饰阴影。
 * 只承载浮层，不给普通页面套玻璃。
 */
@Composable
fun EtaBottomSheet(
    show: Boolean,
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    onDismissFinished: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var wasShown by remember { mutableStateOf(show) }
    LaunchedEffect(show) {
        if (show) {
            wasShown = true
        } else if (wasShown) {
            wasShown = false
            onDismissFinished()
        }
    }
    if (!show) return

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Eta.colors.background.copy(alpha = 0.32f))
                    .pointerInput(onDismissRequest) {
                        detectTapGestures(onTap = { onDismissRequest() })
                    },
            )
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(EtaShapes.sheetTop)
                    .background(Eta.colors.popover)
                    .border(EtaDimens.border, Eta.colors.border, EtaShapes.sheetTop)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = EtaSpacing.s)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = EtaSpacing.s, bottom = EtaSpacing.xs)
                        .width(EtaDimens.sheetHandleWidth)
                        .height(EtaDimens.sheetHandleHeight)
                        .clip(EtaShapes.full)
                        .background(Eta.colors.input),
                )
                EtaText(
                    text = title,
                    style = Eta.typography.subtitle2,
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
                content()
            }
        }
    }
}
