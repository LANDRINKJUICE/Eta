package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.mangi.eta.ui.app.rememberEtaPredictiveDismissState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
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
    val density = LocalDensity.current
    val gapPx = with(density) { EtaSpacing.s.roundToPx() }
    // shadcn `data-[side=bottom]:slide-in-from-top-2` = Tailwind spacing 2 = 8dp，从上方滑入。
    val slideFromTopPx = with(density) { EtaSpacing.s.toPx() }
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
    ) {
        content()
    }

    val show = state.isVisible && enableUserInput
    // shadcn Tooltip：fade-in-0 + zoom-in-95 + slide-in-from-top-2，150ms / tw-animate-css ease，退出反向同步。
    val openMs = etaMotionMs(EtaMotion.fast)
    val closeMs = etaMotionMs(EtaMotion.fast)
    // state.isVisible 变 false 时先播完退出动画再卸载 popup，否则点外部/返回会瞬间消失。
    var rendered by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(show, openMs, closeMs) {
        if (show) {
            rendered = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = openMs, easing = EtaMotion.cssEase),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = closeMs, easing = EtaMotion.cssEase),
            )
            rendered = false
        }
    }
    // show 为真时不能因 rendered 早退：rendered 在 LaunchedEffect 里才置 true，
    // 用 `if (!rendered) return` 会让打开的首帧是空帧。
    if (!show && !rendered) return

    // 全屏遮罩是另一个 Popup window，只负责接住外部点击；退出动画期间与内容一起保留。
    Popup(popupPositionProvider = EtaFullscreenPopupPositionProvider) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(state) { detectTapGestures { state.dismiss() } },
        )
    }
    Popup(
        popupPositionProvider = EtaAnchorTooltipPositionProvider(gapPx = gapPx),
        onDismissRequest = state::dismiss,
        properties = PopupProperties(focusable = true),
    ) {
        // popup 是独立窗口，返回事件只发到该窗口自己的分发器：必须把 owner 提供给组合
        // （见 ProvideEtaWindowBackOwner），否则预测返回绑到 Activity 而收不到手势。
        ProvideEtaWindowBackOwner {
            val predictiveBack = rememberEtaPredictiveDismissState(
                enabled = show,
                onDismiss = state::dismiss,
                resetKey = show,
            )
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        // 手势期只在绘制期读进度，不触发组合期重组。
                        val p = (progress.value * (1f - predictiveBack.value())).coerceIn(0f, 1f)
                        // shadcn zoom-in-95 + slide-in-from-top-2。
                        val scale = 0.95f + 0.05f * p
                        scaleX = scale
                        scaleY = scale
                        translationY = -(1f - p) * slideFromTopPx
                        alpha = p
                    }
            ) {
                tooltip()
            }
        }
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
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset.Zero
}

private class EtaAnchorTooltipPositionProvider(
    private val gapPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = ((anchorBounds.left + anchorBounds.right - popupContentSize.width) / 2)
            .coerceIn(0, maxX)
        val below = anchorBounds.bottom + gapPx
        val above = anchorBounds.top - popupContentSize.height - gapPx
        val y = if (below + popupContentSize.height <= windowSize.height) below else above
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x = x, y = y.coerceIn(0, maxY))
    }
}
