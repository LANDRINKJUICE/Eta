package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing

data class EtaDropdownOption(
    val title: String,
    val summary: String? = null,
    val enabled: Boolean = true,
)

/** 选项带一行说明的下拉行：复用 EtaDialog，不使用任何玻璃背景。 */
@Composable
fun EtaDropdownItemWithSummary(
    title: String,
    options: List<EtaDropdownOption>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressScale = rememberEtaPressScale(pressed, enabled)
    val triggerBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = colors.card,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = enabled,
    )
    val selectedLabel = options.getOrNull(selectedIndex)?.title.orEmpty()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.itemMinHeight)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && options.isNotEmpty(),
                role = Role.Button,
                onClick = { expanded = true },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.itemMinHeight)
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .background(triggerBackground)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaText(
                text = title,
                style = Eta.typography.body1Strong,
                color = if (enabled) colors.foreground else colors.disabled,
                maxLines = 2,
                modifier = Modifier.weight(1f),
            )
            if (selectedLabel.isNotEmpty()) {
                EtaText(
                    text = selectedLabel,
                    style = Eta.typography.caption1,
                    color = if (enabled) colors.mutedForeground else colors.disabled,
                    maxLines = 1,
                    modifier = Modifier
                        .widthIn(max = EtaDimens.dropdownValueMaxWidth)
                        .padding(end = EtaSpacing.xs),
                )
            }
            EtaIcon(
                icon = Icons.Rounded.ExpandMore,
                tint = if (enabled) colors.mutedForeground else colors.disabled,
                size = EtaDimens.iconSmall,
            )
        }
    }
    EtaDialog(onDismissRequest = { expanded = false }, show = expanded) {
        EtaText(
            text = title,
            style = Eta.typography.subtitle2,
            modifier = Modifier.padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
        )
        LazyColumn(
            modifier = Modifier.heightIn(max = EtaDimens.selectMaxHeight),
        ) {
            itemsIndexed(options, contentType = { _, _ -> "dropdown_option_row" }) { index, option ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val focused by interaction.collectIsFocusedAsState()
                val selected = index == selectedIndex
                val pressScale = rememberEtaPressScale(pressed, option.enabled)
                val optionBackground = rememberEtaPressedColor(
                    pressed = pressed,
                    // 与外层 EtaDialog 的玻璃底同 alpha：不透明的 popover 会把窗口模糊整块盖死。
                    resting = colors.popover.copy(alpha = EtaGlassPanelAlpha),
                    pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
                    enabled = option.enabled,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = EtaDimens.itemMinHeightTwoLine)
                        .selectable(
                            selected = selected,
                            interactionSource = interaction,
                            indication = null,
                            enabled = option.enabled,
                            role = Role.RadioButton,
                            onClick = {
                                expanded = false
                                onSelectedIndexChange(index)
                            },
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = EtaDimens.itemMinHeightTwoLine)
                            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                            .background(optionBackground)
                            .etaFocusRing(focused, EtaShapes.medium)
                            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            EtaText(
                                text = option.title,
                                style = Eta.typography.body1Strong,
                                color = if (option.enabled) {
                                    Eta.colors.foreground
                                } else {
                                    Eta.colors.disabled
                                },
                            )
                            if (option.summary != null) {
                                EtaText(
                                    text = option.summary,
                                    style = Eta.typography.caption1,
                                    color = Eta.colors.mutedForeground,
                                    modifier = Modifier.padding(top = EtaSpacing.xxs),
                                )
                            }
                        }
                        if (selected) {
                            EtaIcon(
                                icon = Icons.Rounded.Check,
                                tint = Eta.colors.brandCompound,
                                size = EtaDimens.iconSmallButton,
                            )
                        }
                    }
                }
            }
        }
    }
}
