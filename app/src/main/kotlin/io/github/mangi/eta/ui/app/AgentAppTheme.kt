package io.github.mangi.eta.ui.app

import android.app.WallpaperManager
import android.content.Context
import android.util.Log
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.ui.components.DemandSceneBackdrop
import io.github.mangi.eta.ui.components.TopLayerHost
import io.github.mangi.eta.ui.components.TopLayerState
import io.github.mangi.eta.ui.components.captureGlassBackdrop
import io.github.mangi.eta.ui.components.rememberGlassBackdrop
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaTheme

/** 中性低饱和主色：默认蓝灰来自单一 HSV 种子，避免把色值散落到组件里。 */
private val DefaultAccentSeed = Color.hsv(210f, 0.28f, 0.37f)

@Composable
fun AgentAppTheme(
    appearance: AppearanceSettings,
    provideGlassHost: Boolean = false,
    onResolvedDarkModeChange: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance.themeMode) {
        AppearanceThemeMode.SYSTEM -> systemDark
        AppearanceThemeMode.LIGHT -> false
        AppearanceThemeMode.DARK -> true
    }
    LaunchedEffect(isDark) { onResolvedDarkModeChange(isDark) }

    val useSystemSeed = appearance.monetEnabled &&
        appearance.accentColor == AppearanceAccentColor.SYSTEM
    val context = LocalContext.current
    val systemSeed = remember(context, useSystemSeed) {
        if (useSystemSeed) readSystemAccentSeed(context) else null
    }
    val etaAccentSeed = when {
        useSystemSeed -> systemSeed ?: DefaultAccentSeed
        appearance.accentColor == AppearanceAccentColor.SYSTEM -> DefaultAccentSeed
        else -> appearance.accentColor.seedColor()
    }
    val pureBlack = appearance.monetEnabled && appearance.pureBlackEnabled && isDark

    // EtaTheme 是唯一主题源；顶层不再套任何第三方主题，弹层宿主由 TopLayerHost 自己承担。
    EtaTheme(
        dark = isDark,
        accentSeed = etaAccentSeed,
        pureBlack = pureBlack,
    ) {
        CompositionLocalProvider(LocalAppearanceSettings provides appearance) {
            if (provideGlassHost) {
                val surfaceColor = Eta.colors.card
                val delegateBackdrop = rememberGlassBackdrop(surfaceColor)
                val sceneBackdrop = remember(delegateBackdrop, surfaceColor) {
                    DemandSceneBackdrop(delegateBackdrop, fallbackColor = surfaceColor)
                }
                val topLayer = remember { TopLayerState() }
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .captureGlassBackdrop(delegateBackdrop),
                    ) {
                        content()
                    }
                    TopLayerHost(state = topLayer)
                }
            } else {
                content()
            }
        }
    }
}

/** 系统壁纸主色只作为种子；读不到时明确留痕并回落到中性主色，而不是静默变色。 */
private fun readSystemAccentSeed(context: Context): Color {
    val primary = try {
        WallpaperManager.getInstance(context)
            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?.primaryColor
            ?.toArgb()
    } catch (error: RuntimeException) {
        Log.w("AgentAppTheme", "wallpaper seed unavailable: ${error.message ?: "unknown"}")
        null
    }
    return primary?.let(::Color) ?: run {
        Log.w("AgentAppTheme", "wallpaper seed absent; using neutral accent")
        DefaultAccentSeed
    }
}

/** 用户仍可在设置里选不同强调色，但全部压到低饱和区间，交给 EtaTheme 再做一次去饱和与对比度校正。 */
private fun AppearanceAccentColor.seedColor(): Color = when (this) {
    AppearanceAccentColor.SYSTEM, AppearanceAccentColor.BLUE -> Color.hsv(210f, 0.28f, 0.37f)
    AppearanceAccentColor.PURPLE -> Color.hsv(275f, 0.25f, 0.40f)
    AppearanceAccentColor.PINK -> Color.hsv(330f, 0.25f, 0.44f)
    AppearanceAccentColor.RED -> Color.hsv(5f, 0.26f, 0.43f)
    AppearanceAccentColor.ORANGE -> Color.hsv(25f, 0.28f, 0.48f)
    AppearanceAccentColor.YELLOW -> Color.hsv(45f, 0.26f, 0.49f)
    AppearanceAccentColor.GREEN -> Color.hsv(145f, 0.22f, 0.40f)
    AppearanceAccentColor.TEAL -> Color.hsv(180f, 0.22f, 0.40f)
}
