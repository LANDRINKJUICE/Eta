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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    val openMs = etaMotionMs(EtaMotion.openMs)
    val closeMs = etaMotionMs(EtaMotion.closeMs)
    // 关闭时先播完退出动画再卸载，否则点遮罩/返回会瞬间消失。
    var rendered by remember { mutableStateOf(show) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(show, openMs, closeMs) {
        if (show) {
            rendered = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = openMs,
                    easing = EtaMotion.easeOut,
                ),
            )
        } else if (rendered) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = closeMs,
                    easing = EtaMotion.easeIn,
                ),
            )
            rendered = false
            // 退出动画播完才通知调用方清 retained 数据，否则对话框还在屏幕上内容就空了。
            onDismissFinished()
        }
    }
    if (!rendered) return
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
        // 返回手势必须注册在 Dialog 内容的组合里，才会绑定到对话框窗口的返回分发器；
        // 放在 Dialog 外面会注册到 Activity，和页面自己的返回处理抢事件。
        // 返回进度只作为读取函数传下去：手势期间只在绘制期读，不重组对话框内容。
        val backProgress = rememberEtaPredictiveDismissState(
            enabled = show,
            onDismiss = onDismissRequest,
            resetKey = show,
        )
        val visual: () -> Float = { (progress.value * (1f - backProgress.value())).coerceIn(0f, 1f) }
        Box(modifier = Modifier.fillMaxSize()) {
            EtaScrim(visual, onDismiss = { if (show) onDismissRequest() })
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(EtaSpacing.xxl)
                    .widthIn(max = EtaDimens.dialogMaxWidth)
                    .fillMaxWidth()
                    .etaOverlayPanel(EtaShapes.xlarge, visual, fromScale = 0.94f)
                    .pointerInput(Unit) { detectTapGestures { } },
                content = content,
            )
        }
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
) {
    val resolvedCancel = cancelText ?: stringResource(R.string.action_cancel)
    EtaDialog(onDismissRequest = onDismiss, show = show) {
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
        // shadcn DialogFooter：不加底色横条，按钮右对齐（取消=描边，确认=主按钮/红）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaButton(
                text = resolvedCancel,
                onClick = onDismiss,
                variant = EtaButtonVariant.Outline,
            )
            EtaButton(
                text = confirmText,
                onClick = onConfirm,
                enabled = confirmEnabled,
                variant = if (destructive) EtaButtonVariant.Destructive else EtaButtonVariant.Primary,
            )
        }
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
) {
    EtaDialog(onDismissRequest = onDismiss, show = show) {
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
) {
    val colors = Eta.colors
    EtaSheetDialog(onDismiss = onDismiss, title = title, show = show) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = EtaDimens.selectMaxHeight),
        ) {
            itemsIndexed(items) { index, label ->
                val selected = index == selectedIndex
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val focused by interaction.collectIsFocusedAsState()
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
                        .background(
                            if (pressed) {
                                colors.foreground.copy(alpha = EtaAlpha.pressed)
                            } else {
                                Color.Transparent
                            },
                        )
                        .then(Modifier.etaFocusRing(focused))
                        .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EtaText(
                        text = label,
                        style = Eta.typography.body1,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        EtaIcon(
                            icon = Icons.Rounded.Check,
                            tint = colors.brandForeground,
                            size = EtaDimens.iconSmallButton,
                        )
                    }
                }
            }
        }
    }
}
