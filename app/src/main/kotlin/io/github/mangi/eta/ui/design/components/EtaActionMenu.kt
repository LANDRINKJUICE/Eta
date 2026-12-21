package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

data class EtaActionMenuItem(
    val text: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
)

/** shadcn DropdownMenu 的手机形态：从底部弹出的动作列表。 */
@Composable
fun EtaActionMenu(
    show: Boolean,
    title: String?,
    items: List<EtaActionMenuItem>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!show) return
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
                    .heightIn(max = EtaDimens.selectMaxHeight)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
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
                if (title != null) {
                    EtaText(
                        text = title,
                        style = Eta.typography.subtitle2,
                        modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
                    )
                }
                items.forEachIndexed { index, item ->
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val focused by interaction.collectIsFocusedAsState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = EtaDimens.touchTarget)
                            .selectable(
                                selected = false,
                                interactionSource = interaction,
                                indication = null,
                                enabled = item.enabled,
                                role = Role.Button,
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
                            text = item.text,
                            style = Eta.typography.body1,
                            color = when {
                                !item.enabled -> colors.disabled
                                item.destructive -> colors.destructive
                                else -> colors.foreground
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(EtaSpacing.s))
            }
        }
    }
}
