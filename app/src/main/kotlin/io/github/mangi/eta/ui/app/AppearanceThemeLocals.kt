package io.github.mangi.eta.ui.app

import androidx.compose.runtime.staticCompositionLocalOf
import dev.chrisbanes.haze.HazeState
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.ui.components.TopLayerState
import io.github.mangi.eta.ui.design.components.EtaBackdrop

internal val LocalAppearanceSettings = staticCompositionLocalOf { AppearanceSettings() }
internal val LocalGlassSceneBackdrop = staticCompositionLocalOf<EtaBackdrop?> { null }
internal val LocalGlassPageBackdrop = staticCompositionLocalOf<EtaBackdrop?> { null }
internal val LocalTopLayer = staticCompositionLocalOf<TopLayerState?> { null }

/** Home 顶栏与消息流共用的模糊源；只在 Home 分支提供，其它路由为 null。 */
internal val LocalHomeHazeState = staticCompositionLocalOf<HazeState?> { null }
