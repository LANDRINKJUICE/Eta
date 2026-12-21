package io.github.mangi.eta.ui.screens.browser

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.browser.BrowserSessionSnapshot
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaProgress
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

@Composable
internal fun BrowserAddressBar(
    snapshot: BrowserSessionSnapshot,
    address: TextFieldState,
    focused: Boolean,
    onFocusChange: (Boolean) -> Unit,
    actionPending: Boolean,
    onExit: () -> Unit,
    onGo: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefreshOrStop: () -> Unit,
    onOpenExternal: () -> Unit,
    onClosePage: () -> Unit,
    onClearData: () -> Unit,
    desktopMode: Boolean,
    onToggleDesktopMode: () -> Unit,
) {
    val colors = Eta.colors
    val addressLabel = stringResource(R.string.browser_search_or_address)
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth().height(EtaDimens.topBarHeight)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(EtaDimens.topBarHeight)
                // 整条顶栏按 16dp 页网格内缩：两端图标的热区不再贴着屏幕边，与下方页面同一条竖线。
                .padding(horizontal = EtaDimens.pageHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrowserControlButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                description = stringResource(if (snapshot.canGoBack) R.string.browser_back else R.string.action_back),
                enabled = !snapshot.canGoBack || !actionPending,
                onClick = if (snapshot.canGoBack) onBack else onExit,
            )
            BrowserControlButton(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                description = stringResource(R.string.browser_forward),
                enabled = snapshot.canGoForward && !actionPending,
                onClick = onForward,
            )
            // 灰底只画 40dp 高的胶囊、交互层仍铺满 48dp：
            // 直接把 Row 压到 40dp 会把行尾提交箭头的热区一起压小。
            Box(
                modifier = Modifier
                    .weight(1f)
                    // 4dp 让按压底的圆形色块不和图标按钮的按压方块贴在一起。
                    .padding(horizontal = EtaSpacing.xs)
                    .height(EtaDimens.touchTarget),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        // 40dp：52dp 顶栏里上下各留 6dp，比 48dp 热区矮一档，
                        // 灰底不再是压满整条顶栏的通栏砖，和两侧图标按钮的比例才对。
                        .height(EtaDimens.controlHeight + EtaSpacing.xs * 2)
                        .clip(EtaShapes.medium)
                        .background(colors.muted)
                        .then(Modifier.etaFocusRing(focused, EtaShapes.medium)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        // 左右各留 16dp 后卡片只剩百来 dp，起点用 8dp 换回两个字宽。
                        .padding(start = EtaSpacing.s, end = EtaSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EtaIcon(
                        icon = if (snapshot.url.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Language,
                        tint = colors.mutedForeground,
                        size = EtaDimens.iconSmall,
                    )
                    Spacer(modifier = Modifier.width(EtaSpacing.s))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (address.text.isEmpty()) {
                            EtaText(
                                text = addressLabel,
                                style = Eta.typography.body1,
                                color = colors.mutedForeground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            state = address,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = Eta.typography.body1.copy(color = colors.foreground),
                            cursorBrush = SolidColor(colors.brandCompound),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Go),
                            onKeyboardAction = { onGo() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = addressLabel }
                                .onFocusChanged { onFocusChange(it.isFocused) },
                        )
                    }
                    if (focused && address.text.isNotBlank() && !actionPending) {
                        AddressGoButton(contentDescription = addressLabel, onClick = onGo)
                    }
                }
            }
            BrowserControlButton(
                icon = if (snapshot.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                description = stringResource(if (snapshot.isLoading) R.string.browser_stop_loading else R.string.browser_refresh),
                enabled = snapshot.available && (snapshot.isLoading || !actionPending),
                onClick = onRefreshOrStop,
            )
            BrowserControlButton(
                icon = Icons.Rounded.MoreVert,
                description = stringResource(R.string.action_more),
                onClick = { menuExpanded = true },
            )
        }
        if (snapshot.isLoading) {
            EtaProgress(
                progress = snapshot.progress / 100f,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            )
        }
    }
    EtaActionMenu(
        show = menuExpanded,
        title = null,
        items = listOf(
            EtaActionMenuItem(
                text = stringResource(
                    if (desktopMode) R.string.browser_desktop_mode_on else R.string.browser_desktop_mode,
                ),
                enabled = !actionPending,
            ),
            EtaActionMenuItem(
                text = stringResource(R.string.browser_open_external),
                enabled = snapshot.url.startsWith("http://") || snapshot.url.startsWith("https://"),
            ),
            EtaActionMenuItem(
                text = stringResource(R.string.browser_close_page),
                enabled = snapshot.available && !actionPending,
            ),
            EtaActionMenuItem(
                text = stringResource(R.string.browser_clear_shared_data),
                enabled = !actionPending,
            ),
        ),
        onSelect = { index ->
            menuExpanded = false
            when (index) {
                0 -> onToggleDesktopMode()
                1 -> onOpenExternal()
                2 -> onClosePage()
                3 -> onClearData()
            }
        },
        onDismiss = { menuExpanded = false },
    )
}

@Composable
private fun BrowserControlButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    EtaIconButton(
        icon = icon,
        contentDescription = description,
        enabled = enabled,
        onClick = onClick,
    )
}

/**
 * 地址卡内的提交按钮：48dp 热区里只画 32dp 圆形底。
 * 直接用 [EtaIconButton] 会拿到 48dp 的按压方块，比 40dp 的地址卡还高，按压时从卡片上下溢出来。
 */
@Composable
private fun AddressGoButton(
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = Eta.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = true,
    )
    Box(
        modifier = Modifier
            .size(EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(EtaDimens.controlHeight)
                .clip(EtaShapes.full)
                .background(pressedBackground),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = contentDescription,
                tint = colors.foreground,
                size = EtaDimens.iconSmallButton,
            )
        }
    }
}
