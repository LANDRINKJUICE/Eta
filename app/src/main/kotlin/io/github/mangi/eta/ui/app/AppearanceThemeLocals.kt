package io.github.mangi.eta.ui.app

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.ui.components.TopLayerState
import io.github.mangi.eta.ui.design.components.EtaBackdrop

internal val LocalAppearanceSettings = staticCompositionLocalOf { AppearanceSettings() }
internal val LocalGlassSceneBackdrop = staticCompositionLocalOf<EtaBackdrop?> { null }
internal val LocalGlassPageBackdrop = staticCompositionLocalOf<EtaBackdrop?> { null }
internal val LocalTopLayer = staticCompositionLocalOf<TopLayerState?> { null }
