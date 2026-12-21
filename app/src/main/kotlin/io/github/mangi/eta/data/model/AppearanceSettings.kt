package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

@Serializable
data class AppearanceSettings(
    val themeMode: AppearanceThemeMode = AppearanceThemeMode.SYSTEM,
    val monetEnabled: Boolean = false,
    val paletteStyle: AppearancePaletteStyle = AppearancePaletteStyle.TONAL_SPOT,
    val accentColor: AppearanceAccentColor = AppearanceAccentColor.SYSTEM,
    val pureBlackEnabled: Boolean = false,
    val progressiveBlurEnabled: Boolean = true,
    val swipeDismissEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val uiScale: Float = UiScale.DEFAULT,
) {
    /** 旧版本 JSON 没有 uiScale 时用默认值；越界值（手改 DataStore）夹回档位范围，避免整屏溢出版心。 */
    fun coercedUiScale(): Float = uiScale.coerceIn(UiScale.MIN, UiScale.MAX)
}

/**
 * 界面缩放的档位与合法区间。DataStore 的读取 clamp 与 UI 选项共用同一份数字，
 * 免得两处的列表漂移。
 */
object UiScale {
    const val DEFAULT = 1f
    const val MIN = 0.7f
    const val MAX = 1.3f

    /** 4 档整数百分比：段选里显示得清楚，也含默认档 1f。 */
    val Presets: List<Float> = listOf(0.9f, 1.0f, 1.1f, 1.2f)
}

@Serializable
enum class AppearanceThemeMode(val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
enum class AppearancePaletteStyle(val persistedValue: String) {
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    CONTENT("content"),
    CMF("cmf");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePaletteStyle =
            entries.firstOrNull { it.persistedValue == value } ?: TONAL_SPOT
    }
}

@Serializable
enum class AppearanceAccentColor(val persistedValue: String) {
    SYSTEM("system"),
    BLUE("blue"),
    PURPLE("purple"),
    PINK("pink"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    TEAL("teal");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceAccentColor =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}
