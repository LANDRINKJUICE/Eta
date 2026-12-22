package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.app.rememberEtaPredictiveDismissState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

@Composable
fun EtaDialog(
    onDismissRequest: () -> Unit,
    show: Boolean = true,
    onDismissFinished: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    // shadcn Dialog 原文：进/出均 200ms、tw-animate-css ease、zoom 0.95→1（dialog.tsx:64）。
    val openMs = etaMotionMs(EtaMotion.dialogMs)
    val closeMs = etaMotionMs(EtaMotion.dialogMs)
    // 关闭时先播完退出动画再卸载，否则点遮罩/返回会瞬间消失。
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
                    easing = EtaMotion.cssEase,
                ),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = closeMs,
                    easing = EtaMotion.cssEase,
                ),
            )
            rendered = false
            // 退出动画播完才通知调用方清 retained 数据，否则对话框还在屏幕上内容就空了。
            currentFinished()
        }
    }
    // show 为真时绝不因 rendered 早退：rendered 是在 LaunchedEffect 里才置 true 的，
    // 用 `if (!rendered) return` 会让打开的首帧是空帧（用户看到 UI 迟一帧出现）。
    if (!show && !rendered) return
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            // 返回与点外部都由下面的 PredictiveBackHandler / 遮罩接管，避免 Dialog 自带的
            // 即时 dismiss 抢在前面导致无动画关闭或重复回调。
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        // 独立 Dialog 窗口背后做系统级模糊，与 EtaSheetDialog 共用同一半径和玻璃底。
        EtaWindowBackgroundBlur()
        // 返回手势必须注册在 Dialog 内容的组合里，并把窗口自己的 owner 提供给组合
        // （见 ProvideEtaWindowBackOwner），否则会绑到 Activity 的分发器而收不到手势事件。
        // 返回进度只作为读取函数传下去：手势期间只在绘制期读，不重组对话框内容。
        ProvideEtaWindowBackOwner {
            val backProgress = rememberEtaPredictiveDismissState(
                enabled = show,
                onDismiss = onDismissRequest,
                resetKey = show,
            )
            val visual: () -> Float = { (progress.value * (1f - backProgress.value())).coerceIn(0f, 1f) }
            Box(modifier = Modifier.fillMaxSize()) {
                EtaScrim(
                    visual,
                    onDismiss = { if (show) onDismissRequest() },
                    alphaScale = EtaGlassScrimAlphaScale,
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(EtaSpacing.xxl)
                        .widthIn(max = EtaDimens.dialogMaxWidth)
                        .fillMaxWidth()
                        .etaOverlayPanel(EtaShapes.xlarge, visual, fromScale = 0.95f)
                        // decorFitsSystemWindows=false 后系统不再帮我们避让键盘；表单弹窗必须自己让位。
                        .imePadding()
                        .pointerInput(Unit) { detectTapGestures { } },
                    content = content,
                )
            }
        }
    }
}

/**
 * 对话框标题槽：横向 16dp、上 16dp、下 8dp，与 [EtaDialogFooter] 同一套边距。
 * 自定义对话框一律用它，别再在调用点各自手写 padding——那是“有的贴边、有的内缩”的来源。
 */
@Composable
fun EtaDialogTitle(text: String) {
    EtaText(
        text = text,
        style = Eta.typography.subtitle1,
        modifier = Modifier.padding(
            start = EtaSpacing.l,
            end = EtaSpacing.l,
            top = EtaSpacing.l,
            bottom = EtaSpacing.s,
        ),
    )
}

/** 对话框正文槽：横向 16dp + 限高滚动，200% 字体与长表单都不会溢出面板。 */
@Composable
fun EtaDialogContent(
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .heightIn(max = EtaDimens.selectMaxHeight)
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        content = content,
    )
}

/**
 * 对话框按钮区：右对齐、取消=描边、确认=主按钮/红，横向 16dp。
 * 全仓弹窗共用这一个 footer，避免同一 App 出现「平分整行 / 右对齐 / 文字按钮」三种取消写法。
 */
@Composable
fun EtaDialogFooter(
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    cancelText: String? = null,
    cancelEnabled: Boolean = true,
    confirmEnabled: Boolean = true,
    confirmLoading: Boolean = false,
    destructive: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EtaButton(
            text = cancelText ?: stringResource(R.string.action_cancel),
            onClick = onCancel,
            enabled = cancelEnabled,
            variant = EtaButtonVariant.Outline,
        )
        // 提交中按钮自己转圈并禁用：只换文字时用户分不清“在工作”还是“没刷新”。
        EtaButton(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled && !confirmLoading,
            loading = confirmLoading,
            variant = if (destructive) EtaButtonVariant.Destructive else EtaButtonVariant.Primary,
        )
    }
}

@Composable
fun EtaConfirmDialog(
    show: Boolean,
    title: String,
    description: String?,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    cancelText: String? = null,
    confirmLoading: Boolean = false,
    onDismissFinished: () -> Unit = {},
) {
    EtaDialog(onDismissRequest = onDismiss, show = show, onDismissFinished = onDismissFinished) {
        Column(modifier = Modifier.padding(EtaSpacing.l)) {
            EtaText(
                text = title,
                style = Eta.typography.subtitle1,
            )
            if (description != null) {
                EtaText(
                    text = description,
                    style = Eta.typography.body1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.padding(top = EtaSpacing.s),
                )
            }
        }
        EtaDialogFooter(
            confirmText = confirmText,
            onCancel = onDismiss,
            onConfirm = onConfirm,
            cancelText = cancelText,
            // 提交中不允许取消，否则用户会以为操作被中止而实际仍在写盘。
            cancelEnabled = !confirmLoading,
            confirmEnabled = confirmEnabled,
            confirmLoading = confirmLoading,
            destructive = destructive,
        )
    }
}

/** 只有确认按钮的结果/说明弹窗；标题和正文可为 null，由调用方决定是否展示。 */
@Composable
fun EtaNoticeDialog(
    show: Boolean,
    title: String?,
    description: String?,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmVariant: EtaButtonVariant = EtaButtonVariant.Primary,
    onDismissFinished: () -> Unit = {},
) {
    EtaDialog(onDismissRequest = onDismiss, show = show, onDismissFinished = onDismissFinished) {
        Column(
            modifier = Modifier
                .padding(EtaSpacing.l)
                .heightIn(max = EtaDimens.selectMaxHeight)
                .verticalScroll(rememberScrollState()),
        ) {
            if (title != null) {
                EtaText(text = title, style = Eta.typography.subtitle1)
            }
            if (description != null) {
                EtaText(
                    text = description,
                    style = Eta.typography.body1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.padding(top = EtaSpacing.s),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaButton(
                text = confirmText,
                onClick = onConfirm,
                variant = confirmVariant,
            )
        }
    }
}

@Composable
fun EtaSelectDialog(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    show: Boolean = true,
    onDismissFinished: () -> Unit = {},
) {
    val colors = Eta.colors
    EtaSheetDialog(
        onDismiss = onDismiss,
        title = title,
        show = show,
        onDismissFinished = onDismissFinished,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = EtaDimens.selectMaxHeight),
        ) {
            itemsIndexed(items, contentType = { _, _ -> "select_dialog_row" }) { index, label ->
                val selected = index == selectedIndex
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val focused by interaction.collectIsFocusedAsState()
                val pressScale = rememberEtaPressScale(pressed)
                val pressedBg = rememberEtaPressedColor(
                    pressed = pressed,
                    resting = Color.Transparent,
                    pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = EtaDimens.touchTarget)
                        .selectable(
                            selected = selected,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { onSelect(index) },
                        )
                        // 缩放放在 selectable 之后的内层视觉上：热区不缩。
                        .graphicsLayer {
                            scaleX = pressScale
                            scaleY = pressScale
                        }
                        .background(pressedBg)
                        .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                        .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EtaText(
                        text = label,
                        style = Eta.typography.body1,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        // 选中指示器统一用 brandCompound（与开关/复选同一套选中色）。
                        EtaIcon(
                            icon = Icons.Rounded.Check,
                            tint = colors.brandCompound,
                            size = EtaDimens.iconSmallButton,
                        )
                    }
                }
            }
        }
    }
}
