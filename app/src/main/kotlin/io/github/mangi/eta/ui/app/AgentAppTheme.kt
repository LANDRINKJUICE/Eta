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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
import io.github.mangi.eta.ui.design.components.LocalEtaMotionScale
import io.github.mangi.eta.ui.design.components.rememberSystemEtaMotionScale

/** 中性低饱和主色：默认蓝灰来自单一 HSV 种子，避免把色值散落到组件里。 */
private val DefaultAccentSeed = Color(0xFF171717)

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
        else -> appearance.accentColor.accentSeedColor()
    }
    // 纯黑只由自身开关决定：早先与 Monet 联动，关着动态取色时这个开关按了没反应。
    val pureBlack = appearance.pureBlackEnabled && isDark
    // 动画缩放在主题层订阅一次：按压反馈是最高频的读取点，逐控件注册 ContentObserver
    // 会让每个可点元素各留一个 binder 观察者。
    val motionScale = rememberSystemEtaMotionScale()

    // 界面缩放在主题层一次性提供 LocalDensity：整个内容树（含弹层）共用同一缩放，
    // 不用每个页面各自换算 dp。读 LocalDensity 必须在 composable 顶层，不能放进 lambda 里。
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, appearance.uiScale) {
        Density(baseDensity.density * appearance.coercedUiScale(), baseDensity.fontScale)
    }

    // EtaTheme 是唯一主题源；顶层不再套任何第三方主题，弹层宿主由 TopLayerHost 自己承担。
    EtaTheme(
        dark = isDark,
        accentSeed = etaAccentSeed,
        pureBlack = pureBlack,
    ) {
        CompositionLocalProvider(
            LocalAppearanceSettings provides appearance,
            LocalEtaMotionScale provides motionScale,
            LocalDensity provides scaledDensity,
        ) {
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

/** 可选强调色用成熟色板（Tailwind 600 档），默认仍是纯中性黑；对比度由 EtaAccentPalette 兜底。 */
internal fun AppearanceAccentColor.accentSeedColor(): Color = when (this) {
    AppearanceAccentColor.SYSTEM -> Color(0xFF171717)
    AppearanceAccentColor.BLUE -> Color(0xFF2563EB)
    AppearanceAccentColor.PURPLE -> Color(0xFF7C3AED)
    AppearanceAccentColor.PINK -> Color(0xFFDB2777)
    AppearanceAccentColor.RED -> Color(0xFFDC2626)
    AppearanceAccentColor.ORANGE -> Color(0xFFEA580C)
    AppearanceAccentColor.YELLOW -> Color(0xFFCA8A04)
    AppearanceAccentColor.GREEN -> Color(0xFF16A34A)
    AppearanceAccentColor.TEAL -> Color(0xFF0D9488)
}
