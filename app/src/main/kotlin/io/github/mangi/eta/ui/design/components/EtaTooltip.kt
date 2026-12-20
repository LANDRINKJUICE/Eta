package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaText

@Stable
@Suppress("UNUSED_PARAMETER")
class EtaTooltipState internal constructor(
    private val persistent: Boolean,
) {
    var isVisible by mutableStateOf(false)
        private set

    fun show() {
        isVisible = true
    }

    fun dismiss() {
        isVisible = false
    }
}

@Composable
internal fun rememberEtaTooltipState(isPersistent: Boolean = false): EtaTooltipState =
    remember(isPersistent) { EtaTooltipState(isPersistent) }

/**
 * Eta Tooltip：点按锚点显示、再次点按或点击外部关闭；长按时先给锚点一次显式反馈。
 * 浮层本体使用 popover 语义色，不取玻璃背景，保证在聊天气泡与 utilitarian 操作行上都能读清。
 */
@Composable
internal fun EtaTooltipBox(
    state: EtaTooltipState,
    tooltip: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    focusable: Boolean = false,
    enableUserInput: Boolean = true,
    content: @Composable () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val gapPx = with(LocalDensity.current) { EtaSpacing.s.roundToPx() }
    Box(
        modifier = modifier
            .then(if (focusable) Modifier.focusRequester(focusRequester) else Modifier)
            .combinedClickable(
                enabled = enableUserInput,
                onClick = {
                    if (state.isVisible) state.dismiss() else state.show()
                },
                onLongClick = { state.show() },
            ),
        content = content,
    )

    if (!state.isVisible || !enableUserInput) return

    Popup(positionProvider = EtaFullscreenPopupPositionProvider) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(state) { detectTapGestures { state.dismiss() } },
        )
    }
    Popup(
        positionProvider = EtaAnchorTooltipPositionProvider(gapPx = gapPx),
        onDismissRequest = state::dismiss,
    ) {
        tooltip()
    }
}

@Composable
internal fun EtaTooltipBox(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val state = rememberEtaTooltipState()
    EtaTooltipBox(
        state = state,
        tooltip = {
            EtaText(
                text = text,
                style = Eta.typography.caption1Strong,
                color = Eta.colors.popoverForeground,
                modifier = Modifier.padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
            )
        },
        modifier = modifier,
        enableUserInput = enabled,
        content = content,
    )
}

@Composable
internal fun EtaRichTooltip(
    insideMargin: PaddingValues = PaddingValues(
        horizontal = EtaSpacing.s,
        vertical = EtaSpacing.xs,
    ),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(EtaShapes.large)
            .shadow(EtaDimens.dialogShadow, EtaShapes.large, clip = false)
            .background(Eta.colors.popover)
            .border(EtaDimens.border, Eta.colors.border, EtaShapes.large)
            .padding(insideMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

private object EtaFullscreenPopupPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowBounds: IntRect,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset.Zero
}

private class EtaAnchorTooltipPositionProvider(
    private val gapPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowBounds: IntRect,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowBounds.right - popupContentSize.width).coerceAtLeast(windowBounds.left)
        val x = ((anchorBounds.left + anchorBounds.right - popupContentSize.width) / 2)
            .coerceIn(windowBounds.left, maxX)
        val below = anchorBounds.bottom + gapPx
        val above = anchorBounds.top - popupContentSize.height - gapPx
        val y = if (below + popupContentSize.height <= windowBounds.bottom) below else above
        val maxY = (windowBounds.bottom - popupContentSize.height).coerceAtLeast(windowBounds.top)
        return IntOffset(x = x, y = y.coerceIn(windowBounds.top, maxY))
    }
}
