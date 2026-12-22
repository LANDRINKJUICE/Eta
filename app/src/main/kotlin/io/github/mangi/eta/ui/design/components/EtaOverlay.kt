package io.github.mangi.eta.ui.design.components

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.PopupPositionProvider
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import io.github.mangi.eta.ui.app.rememberEtaPredictiveDismissState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

/** 独立窗口玻璃面板的实底透明度：让窗口背后的系统模糊透出来，又不压掉文字对比。 */
internal const val EtaGlassPanelAlpha = 0.86f
/** 玻璃浮层遮罩相对全屏遮罩的衰减：压太暗就看不出背后的模糊。 */
internal const val EtaGlassScrimAlphaScale = 0.6f

/** 遮罩：随进度淡入淡出，点击空白处关闭。 */
@Composable
internal fun EtaScrim(
    progress: () -> Float,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    alphaScale: Float = 1f,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = progress().coerceIn(0f, 1f) }
            .background(Eta.colors.scrim.copy(alpha = Eta.colors.scrim.alpha * alphaScale))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onDismiss,
            ),
    )
}

/**
 * 锚定 popup（溢出菜单 / 统计气泡）的全屏遮罩：独立 window 里再开一层全屏 Popup 画 scrim。
 * 这类 popup 是独立 window，Haze 够不到；用一层随 [progress] 淡入的 scrim 补上“浮起来”的反馈。
 */
@Composable
internal fun EtaPopupScrim(
    progress: () -> Float,
    onDismiss: () -> Unit,
) {
    Popup(
        popupPositionProvider = FullscreenPopupPositionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false),
    ) {
        // scrim 本身按整屏遮罩调（浅 40% / 深 60%），锚定 popup 只取 35% 就够“浮起来”，不抢内容。
        EtaScrim(progress = { progress() * 0.35f }, onDismiss = onDismiss)
    }
}

private object FullscreenPopupPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset.Zero
}

/** 玻璃面板：半透明 popover + 1px 描边 + 浮层阴影，随进度缩放淡入（窗口模糊见 [EtaWindowBackgroundBlur]）。 */
@Composable
internal fun Modifier.etaOverlayPanel(
    shape: Shape,
    progress: () -> Float,
    fromScale: Float = 0.96f,
): Modifier {
    val colors = Eta.colors
    return this
        .graphicsLayer {
            val p = progress().coerceIn(0f, 1f)
            val scale = fromScale + (1f - fromScale) * p
            scaleX = scale
            scaleY = scale
            alpha = p
        }
        .shadow(EtaDimens.dialogShadow, shape, clip = false)
        .clip(shape)
        .background(colors.popover.copy(alpha = EtaGlassPanelAlpha))
        .border(EtaDimens.border, colors.border, shape)
}

/**
 * 让当前 Dialog 窗口在系统层做实时背景模糊，半透明面板才能透出被模糊的页面。
 * 必须在 Dialog 内容组合里调用：放在 Dialog 外拿到的是 Activity 视图，沿 parent 链找不到
 * [DialogWindowProvider]。模糊半径全仓只用 [EtaDimens.sheetBlurRadius]，API 31+ 生效。
 */
@Composable
internal fun EtaWindowBackgroundBlur() {
    val dialogView = LocalView.current
    val blurRadius = with(LocalDensity.current) { EtaDimens.sheetBlurRadius.roundToPx() }
    // blurRadius 也是 key：界面缩放改了 LocalDensity 后半径要重算，只按 view 记会停在旧值。
    DisposableEffect(dialogView, blurRadius) {
        val window = dialogView.findDialogWindow()
        if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setBackgroundBlurRadius(blurRadius)
        }
        onDispose {
            // 窗口可能被复用，不还原会把模糊带到下一个 Dialog。
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window.setBackgroundBlurRadius(0)
            }
        }
    }
}

/**
 * 底部面板外壳：遮罩 + 从下往上滑入的面板 + 预测性返回跟手下拉。
 * 选择器、动作菜单、模型面板、底部表单共用它，保证所有底部浮层手感一致。
 */
@Composable
internal fun EtaSheetDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    show: Boolean = true,
    handle: Boolean = true,
    title: String? = null,
    onDismissFinished: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Eta.colors
    // shadcn Sheet 原文：进入 500ms / 退出 300ms，ease-in-out（sheet.tsx:62）。
    val openMs = etaMotionMs(EtaMotion.sheetOpenMs)
    val closeMs = etaMotionMs(EtaMotion.sheetCloseMs)
    // 关闭时先播完退出动画再卸载，否则点击遮罩/返回键会瞬间消失。
    var rendered by remember { mutableStateOf(show) }
    val progress = remember { Animatable(0f) }
    val currentFinished by rememberUpdatedState(onDismissFinished)
    LaunchedEffect(show, openMs, closeMs) {
        if (show) {
            rendered = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = openMs,
                    easing = EtaMotion.cssEaseInOut,
                ),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = closeMs,
                    easing = EtaMotion.cssEaseInOut,
                ),
            )
            rendered = false
            // 退出动画播完才通知调用方清 retained 数据，否则面板还在屏幕上内容就空了。
            currentFinished()
        }
    }
    // show 为真时绝不因 rendered 早退：rendered 在 LaunchedEffect 里才置 true，
    // 用 `if (!rendered) return` 会让打开的首帧是空帧。
    if (!show && !rendered) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            // 返回与点外部都由下面的 PredictiveBackHandler / 遮罩接管，避免 Dialog 自带的
            // 即时 dismiss 抢在前面导致无动画关闭或重复回调。
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        EtaWindowBackgroundBlur()
        // 独立窗口的返回事件只发到该窗口自己的 OnBackInvokedDispatcher，必须把窗口的
        // owner 提供给组合，PredictiveBackHandler 才能收到进度（见 ProvideEtaWindowBackOwner）。
        ProvideEtaWindowBackOwner {
            // 返回手势注册在对话框窗口内，优先级高于对话框自带的 onDismissRequest。
            val backProgress = rememberEtaPredictiveDismissState(
                enabled = show,
                onDismiss = onDismiss,
                resetKey = show,
            )
            val visual: () -> Float = { (progress.value * (1f - backProgress.value())).coerceIn(0f, 1f) }
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                EtaScrim(
                    visual,
                    onDismiss = { if (show) onDismiss() },
                    alphaScale = EtaGlassScrimAlphaScale,
                )
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = visual()
                            // shadcn Sheet 只有整幅位移、没有面板 alpha（sheet.tsx:64-70）。
                            translationY = (1f - p) * size.height
                        }
                        .shadow(EtaDimens.dialogShadow, EtaShapes.sheetTop, clip = false)
                        .clip(EtaShapes.sheetTop)
                        // 半透明让窗口背后的系统模糊透出来；没有模糊的设备上仍靠遮罩压暗背景保住文字对比。
                        .background(colors.popover.copy(alpha = EtaGlassPanelAlpha))
                        .border(EtaDimens.border, colors.border, EtaShapes.sheetTop)
                        .navigationBarsPadding()
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    if (handle) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = EtaSpacing.s, bottom = EtaSpacing.xs)
                                .width(EtaDimens.sheetHandleWidth)
                                .height(EtaDimens.sheetHandleHeight)
                                .clip(EtaShapes.full)
                                .background(colors.input),
                        )
                    }
                    if (title != null) {
                        // 与 EtaDialogTitle 同一字阶：同一套浮层外壳，标题不应忽大忽小。
                        EtaText(
                            text = title,
                            style = Eta.typography.subtitle1,
                            modifier = Modifier.padding(
                                start = EtaSpacing.l,
                                end = EtaSpacing.l,
                                top = EtaSpacing.s,
                                bottom = EtaSpacing.xs,
                            ),
                        )
                    }
                    content()
                    Spacer(modifier = Modifier.height(EtaSpacing.s))
                }
            }
        }
    }
}

/**
 * Dialog 内容里的 View 不一定是 [DialogWindowProvider] 本身（Compose 会再包一层），
 * 沿 parent 链向上找到承载窗口的那个 View；按 [View.getRootView] 收尾，不依赖 ParentData。
 */
internal fun View.findDialogWindow(): Window? {
    var node: View? = this
    val root = rootView
    while (node != null) {
        if (node is DialogWindowProvider) return node.window
        if (node === root) break
        node = (node as? ViewGroup)?.parent as? View
    }
    return null
}

/**
 * Dialog / Popup 是独立窗口，系统返回手势只发到该窗口自己的 OnBackInvokedDispatcher。
 * androidx.compose.ui.window.Dialog 与 Popup 用 rememberCompositionContext() 继承父组合的
 * CompositionLocal，若不显式提供窗口 owner，PredictiveBackHandler 会绑到 Activity 的分发器上，
 * 窗口的返回事件全部被 DialogWrapper 的无条件回调吞掉（现象：小卡片侧滑返回失效）。
 * 这里按当前 LocalView 取窗口自己的 NavigationEventDispatcherOwner（ComponentDialog /
 * PopupLayout 均通过 setViewTreeNavigationEventDispatcherOwner 挂到 view tree 上）。
 */
@Composable
internal fun ProvideEtaWindowBackOwner(
    content: @Composable () -> Unit,
) {
    val owner = LocalView.current.findViewTreeNavigationEventDispatcherOwner()
    if (owner == null) {
        content()
        return
    }
    val backOwner = owner as? OnBackPressedDispatcherOwner
    if (backOwner != null) {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides owner,
            LocalOnBackPressedDispatcherOwner provides backOwner,
            content = content,
        )
    } else {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides owner,
            content = content,
        )
    }
}
