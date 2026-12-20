package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.mangi.eta.ui.app.LocalGlassPageBackdrop
import io.github.mangi.eta.ui.app.LocalGlassSceneBackdrop
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.components.EtaBackdrop

@Composable
internal fun rememberGlassBackdrop(
    containerColor: Color = Eta.colors.background,
): EtaBackdrop = EtaBackdrop(containerColor)

@Suppress("UNUSED_PARAMETER")
internal fun Modifier.captureGlassBackdrop(backdrop: EtaBackdrop?): Modifier = this

/**
 * 按需保留的场景底色代理。新 UI 不采样离屏纹理，只保留激活状态给调用方判断浮层是否需要重绘。
 */
@Stable
internal class DemandSceneBackdrop(
    private val delegate: EtaBackdrop,
    private val fallbackColor: Color = Color.Transparent,
) : EtaBackdrop(delegate.color) {
    val resolvedColor: Color
        get() = if (delegate.color == Color.Transparent) fallbackColor else delegate.color
}

@Composable
internal fun currentGlassOverlayBackdrop(): EtaBackdrop? =
    LocalGlassSceneBackdrop.current ?: LocalGlassPageBackdrop.current

@Composable
internal fun glassOverlayFieldBackgroundColor(): Color = Eta.colors.popover
