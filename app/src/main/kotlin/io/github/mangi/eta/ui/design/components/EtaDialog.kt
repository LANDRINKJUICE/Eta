package io.github.mangi.eta.ui.design.components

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

@Composable
fun EtaDialog(
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Eta.colors
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .pointerInput(onDismissRequest) {
                        detectTapGestures(onTap = { onDismissRequest() })
                    },
            )
            EtaGlassColumn(
                shape = EtaShapes.xlarge,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(EtaSpacing.xxl)
                    .widthIn(max = EtaDimens.dialogMaxWidth)
                    .fillMaxWidth()
                    .shadow(EtaDimens.dialogShadow, EtaShapes.xlarge, clip = false)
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
    if (!show) return
    val resolvedCancel = cancelText ?: stringResource(R.string.action_cancel)
    EtaDialog(onDismissRequest = onDismiss) {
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Eta.colors.muted)
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaButton(
                text = resolvedCancel,
                onClick = onDismiss,
                variant = EtaButtonVariant.Secondary,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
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
    if (!show) return
    EtaDialog(onDismissRequest = onDismiss) {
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
                .background(Eta.colors.muted)
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            horizontalArrangement = Arrangement.End,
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
) {
    val colors = Eta.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .pointerInput(onDismiss) {
                        detectTapGestures(onTap = { onDismiss() })
                    },
            )
            EtaGlassColumn(
                shape = EtaShapes.sheetTop,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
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
                        .background(colors.input),
                )
                EtaText(
                    text = title,
                    style = Eta.typography.subtitle2,
                    modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                )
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
                Spacer(modifier = Modifier.height(EtaSpacing.s))
            }
        }
    }
}
