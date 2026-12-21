package io.github.mangi.eta.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearancePaletteStyle
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.UiScale
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.accentSeedColor
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDropdownItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.etaMotionMs
import kotlinx.coroutines.launch

@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val appearance = LocalAppearanceSettings.current
    val coroutineScope = rememberCoroutineScope()

    fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
        coroutineScope.launch {
            AppearanceSettingsRepository.update(transform)
        }
    }

    val themeModes = AppearanceThemeMode.entries
    val themeModeLabels = listOf(
        stringResource(R.string.appearance_theme_system),
        stringResource(R.string.appearance_theme_light),
        stringResource(R.string.appearance_theme_dark),
    )
    val paletteStyles = AppearancePaletteStyle.entries
    val paletteLabels = listOf(
        stringResource(R.string.appearance_palette_tonal_spot),
        stringResource(R.string.appearance_palette_neutral),
        stringResource(R.string.appearance_palette_vibrant),
        stringResource(R.string.appearance_palette_expressive),
        stringResource(R.string.appearance_palette_rainbow),
        stringResource(R.string.appearance_palette_fruit_salad),
        stringResource(R.string.appearance_palette_monochrome),
        stringResource(R.string.appearance_palette_fidelity),
        stringResource(R.string.appearance_palette_content),
        stringResource(R.string.appearance_palette_cmf),
    )
    val accentColors = AppearanceAccentColor.entries
    val accentLabels = listOf(
        stringResource(R.string.appearance_accent_system),
        stringResource(R.string.appearance_accent_blue),
        stringResource(R.string.appearance_accent_purple),
        stringResource(R.string.appearance_accent_pink),
        stringResource(R.string.appearance_accent_red),
        stringResource(R.string.appearance_accent_orange),
        stringResource(R.string.appearance_accent_yellow),
        stringResource(R.string.appearance_accent_green),
        stringResource(R.string.appearance_accent_teal),
    )
    val uiScaleLabels = listOf(
        stringResource(R.string.appearance_ui_scale_small),
        stringResource(R.string.appearance_ui_scale_default),
        stringResource(R.string.appearance_ui_scale_large),
        stringResource(R.string.appearance_ui_scale_xlarge),
    )
    // 手改过的 uiScale 不一定正好落在预设档位里，就近取一档高亮，不把当前值当没选中。
    val uiScaleIndex = remember(appearance.uiScale) { uiScalePresetIndex(appearance.uiScale) }

    EtaScaffoldPage(
        title = stringResource(R.string.appearance_title),
        onBack = onBack,
    ) {
        item(key = "appearance_preview") {
            EtaSectionHeader(text = stringResource(R.string.appearance_preview_title))
            AppearancePreviewCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            )
        }

        item(key = "appearance_color") {
            EtaSectionHeader(text = stringResource(R.string.appearance_group_color))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                AppearanceSegmentedBlock(
                    title = stringResource(R.string.appearance_theme_mode),
                    tabs = themeModeLabels,
                    selectedIndex = appearance.themeMode.ordinal,
                    onSelect = { index ->
                        themeModes.getOrNull(index)?.let { mode ->
                            update { current -> current.copy(themeMode = mode) }
                        }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_monet),
                    summary = stringResource(R.string.appearance_monet_summary),
                    checked = appearance.monetEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(monetEnabled = enabled) }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.monetEnabled,
                    enter = expandVertically(
                        animationSpec = tween(etaMotionMs(EtaMotion.openMs), easing = EtaMotion.easeOut),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut)),
                    exit = shrinkVertically(
                        animationSpec = tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeIn),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeIn)),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
                    ) {
                        EtaDropdownItem(
                            title = stringResource(R.string.appearance_palette_style),
                            items = paletteLabels,
                            selectedIndex = appearance.paletteStyle.ordinal,
                            onSelectedIndexChange = { index ->
                                paletteStyles.getOrNull(index)?.let { style ->
                                    update { current -> current.copy(paletteStyle = style) }
                                }
                            },
                        )
                        AppearanceAccentBlock(
                            labels = accentLabels,
                            colors = accentColors,
                            selected = appearance.accentColor,
                            onSelect = { accent ->
                                update { current -> current.copy(accentColor = accent) }
                            },
                        )
                        EtaSwitchItem(
                            title = stringResource(R.string.appearance_pure_black),
                            summary = stringResource(R.string.appearance_pure_black_summary),
                            checked = appearance.pureBlackEnabled,
                            onCheckedChange = { enabled ->
                                update { current -> current.copy(pureBlackEnabled = enabled) }
                            },
                        )
                    }
                }
            }
        }

        item(key = "appearance_interface") {
            EtaSectionHeader(text = stringResource(R.string.appearance_group_interface))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                AppearanceSegmentedBlock(
                    title = stringResource(R.string.appearance_ui_scale),
                    summary = stringResource(R.string.appearance_ui_scale_summary),
                    tabs = uiScaleLabels,
                    selectedIndex = uiScaleIndex,
                    onSelect = { index ->
                        UiScale.Presets.getOrNull(index)?.let { scale ->
                            update { current -> current.copy(uiScale = scale) }
                        }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_swipe_dismiss),
                    summary = stringResource(R.string.appearance_swipe_dismiss_summary),
                    checked = appearance.swipeDismissEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(swipeDismissEnabled = enabled) }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_predictive_back),
                    summary = stringResource(R.string.appearance_predictive_back_summary),
                    checked = appearance.predictiveBackEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(predictiveBackEnabled = enabled) }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_progressive_blur),
                    summary = stringResource(R.string.appearance_progressive_blur_summary),
                    checked = appearance.progressiveBlurEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(progressiveBlurEnabled = enabled) }
                    },
                )
            }
        }
    }
}

/** 段选设置块：标题 + 可选说明 + EtaTabs，用于主题模式与界面缩放这类少量互斥选项。 */
@Composable
private fun AppearanceSegmentedBlock(
    title: String,
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    summary: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.m, bottom = EtaSpacing.s),
    ) {
        EtaText(
            text = title,
            style = Eta.typography.body1Strong,
            color = Eta.colors.foreground,
        )
        if (summary != null) {
            EtaText(
                text = summary,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(top = EtaSpacing.xxs),
            )
        }
        EtaTabs(
            tabs = tabs,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = EtaSpacing.s),
        )
    }
}

/** 强调色色点网格：比下拉一眼看清，选中态沿用 EtaChip 的描边语义。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceAccentBlock(
    labels: List<String>,
    colors: List<AppearanceAccentColor>,
    selected: AppearanceAccentColor,
    onSelect: (AppearanceAccentColor) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.m, bottom = EtaSpacing.s),
    ) {
        EtaText(
            text = stringResource(R.string.appearance_accent_color),
            style = Eta.typography.body1Strong,
            color = Eta.colors.foreground,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = EtaSpacing.s),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
        ) {
            colors.forEachIndexed { index, accent ->
                AccentSwatch(
                    label = labels.getOrElse(index) { accent.persistedValue },
                    accent = accent,
                    selected = accent == selected,
                    onClick = { onSelect(accent) },
                )
            }
        }
    }
}

@Composable
private fun AccentSwatch(
    label: String,
    accent: AppearanceAccentColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = Eta.colors
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed)
    val dotColor = if (accent == AppearanceAccentColor.SYSTEM) {
        colors.mutedForeground
    } else {
        accent.accentSeedColor()
    }
    Column(
        modifier = Modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clip(EtaShapes.medium)
            .then(
                if (selected) {
                    Modifier
                        .background(colors.primarySubtle)
                        .border(EtaDimens.border, colors.ring, EtaShapes.medium)
                } else {
                    Modifier
                        .background(colors.secondary)
                        .border(EtaDimens.border, colors.border, EtaShapes.medium)
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    // 与 EtaTabs 一致：切到不同项才震，重复点当前项不震。
                    if (!selected) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onClick()
                },
            )
            .heightIn(min = EtaDimens.touchTarget)
            .padding(horizontal = EtaSpacing.s, vertical = EtaSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(EtaShapes.full)
                .background(dotColor)
                .border(EtaDimens.hairline, colors.border, EtaShapes.full),
        )
        Spacer(modifier = Modifier.height(EtaSpacing.xxs))
        EtaText(
            text = label,
            style = if (selected) Eta.typography.caption1Strong else Eta.typography.caption1,
            color = if (selected) colors.primarySubtleForeground else colors.mutedForeground,
            maxLines = 1,
        )
    }
}

/** 预览卡：用当前主题的语义色画一小块界面，让改动前后的差别一眼可见。 */
@Composable
private fun AppearancePreviewCard(modifier: Modifier = Modifier) {
    val colors = Eta.colors
    EtaCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(EtaDimens.cardContentPadding),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaSpacing.xxxl)
                        .clip(EtaShapes.medium)
                        .background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaText(
                        text = stringResource(R.string.appearance_preview_glyph),
                        style = Eta.typography.body1Strong,
                        color = colors.primaryForeground,
                    )
                }
                Spacer(modifier = Modifier.width(EtaSpacing.m))
                Column {
                    EtaText(
                        text = stringResource(R.string.appearance_preview_sample),
                        style = Eta.typography.body1Strong,
                        color = colors.foreground,
                    )
                    EtaText(
                        text = stringResource(R.string.appearance_preview_summary),
                        style = Eta.typography.caption1,
                        color = colors.mutedForeground,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = EtaSpacing.m),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xs),
            ) {
                PreviewSwatch(modifier = Modifier.weight(1f), color = colors.background, outlined = true)
                PreviewSwatch(modifier = Modifier.weight(1f), color = colors.card, outlined = true)
                PreviewSwatch(modifier = Modifier.weight(1f), color = colors.secondary, outlined = false)
                PreviewSwatch(modifier = Modifier.weight(1f), color = colors.primary, outlined = false)
                PreviewSwatch(modifier = Modifier.weight(1f), color = colors.accent, outlined = false)
            }
        }
    }
}

@Composable
private fun PreviewSwatch(
    modifier: Modifier,
    color: Color,
    outlined: Boolean,
) {
    val colors = Eta.colors
    Box(
        modifier = modifier
            .height(EtaSpacing.xl)
            .clip(EtaShapes.small)
            .background(color)
            .border(
                if (outlined) EtaDimens.border else EtaDimens.hairline,
                if (outlined) colors.border else colors.borderSubtle,
                EtaShapes.small,
            ),
    )
}

/** uiScale 到预设档位下标的映射：精确命中就直接用，否则取最接近的一档，保证段选永远有一项高亮。 */
internal fun uiScalePresetIndex(scale: Float): Int {
    val exact = UiScale.Presets.indexOfFirst { kotlin.math.abs(it - scale) < 0.001f }
    if (exact >= 0) return exact
    return UiScale.Presets.indices.minByOrNull { kotlin.math.abs(UiScale.Presets[it] - scale) } ?: 0
}
