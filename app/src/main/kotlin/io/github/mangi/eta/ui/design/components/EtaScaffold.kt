package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.layout.WidePageContent
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding

/**
 * 新 UI 的二级列表页骨架：顶部返回/操作栏 + 滚动内容 + 大标题。
 * 不依赖 Miuix；状态栏与导航栏由这里按 edge-to-edge 处理。
 */
@Composable
fun EtaScaffoldPage(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val colors = Eta.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EtaPageTopBar(onBack = onBack, actions = actions)
            WidePageContent(modifier = Modifier.weight(1f)) { sidePadding ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding(),
                    contentPadding = PaddingValues(
                        start = sidePadding,
                        end = sidePadding,
                        bottom = EtaSpacing.xxl,
                    ),
                ) {
                    item(key = "eta_page_header") {
                        EtaPageHeader(title = title)
                    }
                    content()
                    item(key = "eta_bottom_spacer") {
                        Spacer(
                            modifier = Modifier
                                .navigationBarsPadding()
                                .height(EtaSpacing.xxl),
                        )
                    }
                }
            }
        }
        overlay()
    }
}

/** 自定义内容页骨架：顶栏与列表页一致，内容由调用方决定何时滚动、何时显示底栏。 */
@Composable
fun EtaContentScaffoldPage(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Eta.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EtaPageTopBar(onBack = onBack, actions = actions)
            WidePageContent(modifier = Modifier.weight(1f)) { sidePadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .horizontalCutoutPadding()
                        .padding(horizontal = sidePadding)
                        .imePadding()
                        .navigationBarsPadding(),
                ) {
                    EtaPageHeader(title = title)
                    content()
                }
            }
        }
        overlay()
    }
}

@Composable
private fun EtaPageTopBar(
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .horizontalCutoutPadding()
            .height(EtaDimens.topBarHeight)
            .padding(horizontal = EtaSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            EtaIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.action_back),
                onClick = onBack,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun EtaPageHeader(
    title: String,
    subtitle: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l)
            .padding(top = EtaSpacing.xs, bottom = EtaSpacing.m),
    ) {
        EtaText(text = title, style = Eta.typography.title2)
        if (subtitle != null) {
            EtaText(
                text = subtitle,
                style = Eta.typography.body1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(top = EtaSpacing.xs),
            )
        }
    }
}

@Composable
fun EtaSectionHeader(text: String) {
    EtaText(
        text = text,
        style = Eta.typography.caption1Strong,
        color = Eta.colors.mutedForeground,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                // 与 EtaPageHeader / 卡片内容同一条 16dp 网格；之前的 +2dp 是页面左边距不齐的来源。
                start = EtaSpacing.l,
                end = EtaSpacing.l,
                top = EtaSpacing.xl,
                bottom = EtaSpacing.s,
            ),
    )
}

@Composable
fun EtaIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motionEnabled = rememberEtaMotionEnabled()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) 0.94f else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_icon_button_press",
    )
    Box(
        modifier = modifier
            .size(EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 缩放只作用于内层视觉（背景+图标），48dp 热区不跟着缩。
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                .clip(EtaShapes.medium)
                .background(
                    if (pressed && enabled) {
                        colors.foreground.copy(alpha = EtaAlpha.pressed)
                    } else {
                        Color.Transparent
                    },
                )
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium)),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = contentDescription,
                tint = if (enabled) colors.foreground else colors.disabled,
                size = EtaDimens.iconSmallButton,
            )
        }
    }
}
