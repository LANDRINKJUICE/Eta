package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.UiScale
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.accentSeedColor
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.design.components.EtaTabs
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import kotlinx.coroutines.launch

/** 9 点一行仍能落在 360dp 屏的内容宽度里；48dp 热区由外层给，点本身不放大。 */
private val AccentDotSize = 28.dp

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
    // 卡片外边距 16dp + 卡片内容内边距 16dp：段标题与卡片内行文字落在同一条竖线上。
    val sectionInset = EtaDimens.pageHorizontalPadding + EtaDimens.cardContentPadding

    EtaScaffoldPage(
        title = stringResource(R.string.appearance_title),
        onBack = onBack,
    ) {
        item(key = "appearance_color") {
            EtaSectionHeader(
                text = stringResource(R.string.appearance_group_color),
                horizontalPadding = sectionInset,
            )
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
                    checked = appearance.monetEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(monetEnabled = enabled) }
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
                    checked = appearance.pureBlackEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(pureBlackEnabled = enabled) }
                    },
                )
            }
        }

        item(key = "appearance_interface") {
            EtaSectionHeader(
                text = stringResource(R.string.appearance_group_interface),
                horizontalPadding = sectionInset,
            )
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                AppearanceSegmentedBlock(
                    title = stringResource(R.string.appearance_ui_scale),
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
                    checked = appearance.swipeDismissEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(swipeDismissEnabled = enabled) }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_predictive_back),
                    checked = appearance.predictiveBackEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(predictiveBackEnabled = enabled) }
                    },
                )
                EtaSwitchItem(
                    title = stringResource(R.string.appearance_progressive_blur),
                    checked = appearance.progressiveBlurEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(progressiveBlurEnabled = enabled) }
                    },
                )
            }
        }
    }
}

/** 段选块：标题与 EtaTabs 共用卡片内容内边距，不带说明文字。 */
@Composable
private fun AppearanceSegmentedBlock(
    title: String,
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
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

/** 强调色：一行圆形色点，文字只进无障碍语义；选中态画 2dp 环，不靠底框和标签堆视觉重量。 */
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = EtaSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            colors.forEachIndexed { index, accent ->
                AccentSwatch(
                    modifier = Modifier.weight(1f),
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
    modifier: Modifier,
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
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    val dotColor = if (accent == AppearanceAccentColor.SYSTEM) {
        colors.mutedForeground
    } else {
        accent.accentSeedColor()
    }
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.touchTarget)
            .background(pressedBackground)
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
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .size(AccentDotSize)
                .clip(EtaShapes.full)
                .background(dotColor)
                .border(EtaDimens.hairline, colors.border, EtaShapes.full)
                .etaFocusRing(selected, EtaShapes.full),
        )
    }
}

/** uiScale 到预设档位下标的映射：精确命中就直接用，否则取最接近的一档，保证段选永远有一项高亮。 */
internal fun uiScalePresetIndex(scale: Float): Int {
    val exact = UiScale.Presets.indexOfFirst { kotlin.math.abs(it - scale) < 0.001f }
    if (exact >= 0) return exact
    return UiScale.Presets.indices.minByOrNull { kotlin.math.abs(UiScale.Presets[it] - scale) } ?: 0
}
