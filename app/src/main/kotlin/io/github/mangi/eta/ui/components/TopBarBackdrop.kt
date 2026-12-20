package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.design.components.EtaBackdrop
import io.github.mangi.eta.ui.design.components.EtaTopBarDefaults
import io.github.mangi.eta.ui.layout.TopBarBackdropLayout

@Composable
internal fun progressiveTopBarBackdrop(backdrop: EtaBackdrop?): EtaBackdrop? =
    backdrop.takeIf { LocalAppearanceSettings.current.progressiveBlurEnabled }

@Composable
internal fun TopBarBackdrop(
    progressiveBackdrop: EtaBackdrop?,
    backgroundColor: Color,
    fallbackBrush: Brush,
    modifier: Modifier = Modifier,
    captureModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scrimBrush = Brush.verticalGradient(
        0f to backgroundColor.copy(alpha = 0.96f),
        0.55f to backgroundColor.copy(alpha = 0.78f),
        1f to Color.Transparent,
    )
    val background = if (progressiveBackdrop != null) {
        captureModifier
            .background(progressiveBackdrop.color)
            .drawWithContent {
                drawContent()
                drawRect(brush = scrimBrush)
            }
    } else {
        Modifier.background(fallbackBrush)
    }
    TopBarBackdropLayout(
        modifier = modifier,
        backgroundHeight = { height -> height + EtaTopBarDefaults.BandOverhang.roundToPx() },
        backgroundModifier = background,
        content = content,
    )
}
