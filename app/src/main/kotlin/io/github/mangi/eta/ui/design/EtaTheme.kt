package io.github.mangi.eta.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.ui.components.EtaMonospace
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 半透明与弱反馈的统一系数。组件层不写裸 alpha，避免同一层叠效果在不同控件里漂移。
 */
object EtaAlpha {
    const val divider = 0.55f
    const val glassWash = 0.10f
    const val pressed = 0.08f
    const val pressedStrong = 0.30f
    const val skeletonMin = 0.45f
    const val skeletonMax = 0.80f
}

/**
 * Eta 新 UI 的语义色。命名沿用 shadcn/ui，数值来自 Fluent UI v9 token。
 * 浅色/深色只换同一组角色，组件不允许直接写色值。
 */
@Immutable
data class EtaColors(
    val background: Color,
    val foreground: Color,
    val card: Color,
    val cardForeground: Color,
    val popover: Color,
    val popoverForeground: Color,
    val primary: Color,
    val primaryHover: Color,
    val primaryPressed: Color,
    val primaryForeground: Color,
    val primarySubtle: Color,
    val primarySubtleForeground: Color,
    val brandForeground: Color,
    val brandCompound: Color,
    val onCompound: Color,
    val secondary: Color,
    val secondaryForeground: Color,
    val muted: Color,
    val mutedForeground: Color,
    val accent: Color,
    val accentForeground: Color,
    val destructive: Color,
    val destructiveForeground: Color,
    val destructiveSubtle: Color,
    val destructiveBorder: Color,
    val success: Color,
    val successSubtle: Color,
    val warning: Color,
    val warningSubtle: Color,
    val border: Color,
    val borderSubtle: Color,
    /** 弱化分隔线：默认 α=0.55，避免 1dp 线在密集卡片里形成明显网格。 */
    val divider: Color = borderSubtle.copy(alpha = EtaAlpha.divider),
    val input: Color,
    val ring: Color,
    val disabled: Color,
    /** 禁用态描边：只表达"当前不可操作"，不承担文字对比度。 */
    val disabledBorder: Color,
    val disabledBackground: Color,
    /** 玻璃/亚克力表面：浅色半透明白，深色半透明抬升面。 */
    val glass: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    /** 浮层遮罩：浅色 32% 黑、深色 60% 黑，保证焦点切换而不压死内容。 */
    val scrim: Color,
    val isDark: Boolean,
) {
    companion object {
        private val Light = EtaColors(
            background = Color(0xFFF5F5F5),
            foreground = Color(0xFF242424),
            card = Color(0xFFFFFFFF),
            cardForeground = Color(0xFF242424),
            popover = Color(0xFFFFFFFF),
            popoverForeground = Color(0xFF242424),
            primary = Color(0xFF44515E),
            primaryHover = Color(0xFF37424D),
            primaryPressed = Color(0xFF2A333C),
            primaryForeground = Color(0xFFFFFFFF),
            primarySubtle = Color(0xFFEDEFF1),
            primarySubtleForeground = Color(0xFF44515E),
            brandForeground = Color(0xFF44515E),
            brandCompound = Color(0xFF44515E),
            onCompound = Color(0xFFFFFFFF),
            secondary = Color(0xFFF0F0F0),
            secondaryForeground = Color(0xFF242424),
            muted = Color(0xFFF0F0F0),
            mutedForeground = Color(0xFF616161),
            accent = Color(0xFFF0F0F0),
            accentForeground = Color(0xFF242424),
            destructive = Color(0xFF8C4444),
            destructiveForeground = Color(0xFFFFFFFF),
            destructiveSubtle = Color(0xFFF6EFEF),
            destructiveBorder = Color(0xFFC7AFAF),
            success = Color(0xFF4C6B57),
            successSubtle = Color(0xFFEFF3F0),
            warning = Color(0xFF7A6440),
            warningSubtle = Color(0xFFF4F1EA),
            border = Color(0xFFE0E0E0),
            borderSubtle = Color(0xFFF0F0F0),
            input = Color(0xFF8A8A8A),
            ring = Color(0xFF5A6875),
            disabled = Color(0xFF6B6B6B),
            disabledBorder = Color(0xFFC4C4C4),
            disabledBackground = Color(0xFFF0F0F0),
            glass = Color(0xB8FFFFFF),
            glassBorder = Color(0x26000000),
            glassHighlight = Color(0xB3FFFFFF),
            scrim = Color(0x52000000),
            isDark = false,
        )

        private val Dark = EtaColors(
            background = Color(0xFF1F1F1F),
            foreground = Color(0xFFFFFFFF),
            card = Color(0xFF292929),
            cardForeground = Color(0xFFFFFFFF),
            popover = Color(0xFF333333),
            popoverForeground = Color(0xFFFFFFFF),
            primary = Color(0xFF5C6975),
            primaryHover = Color(0xFF67747F),
            primaryPressed = Color(0xFF4A545D),
            primaryForeground = Color(0xFFFFFFFF),
            primarySubtle = Color(0xFF23282D),
            primarySubtleForeground = Color(0xFFB6C2CC),
            brandForeground = Color(0xFFB6C2CC),
            brandCompound = Color(0xFF9AA8B4),
            onCompound = Color(0xFF242424),
            secondary = Color(0xFF333333),
            secondaryForeground = Color(0xFFFFFFFF),
            muted = Color(0xFF333333),
            mutedForeground = Color(0xFFADADAD),
            accent = Color(0xFF333333),
            accentForeground = Color(0xFFFFFFFF),
            destructive = Color(0xFFC99A9A),
            destructiveForeground = Color(0xFF1A1212),
            destructiveSubtle = Color(0xFF2A1E1E),
            destructiveBorder = Color(0xFF6A4A4A),
            success = Color(0xFF9BB6A4),
            successSubtle = Color(0xFF1D2620),
            warning = Color(0xFFC2AE86),
            warningSubtle = Color(0xFF2A2519),
            border = Color(0xFF525252),
            borderSubtle = Color(0xFF3D3D3D),
            input = Color(0xFF8A8A8A),
            ring = Color(0xFF9AA8B4),
            disabled = Color(0xFFA3A3A3),
            disabledBorder = Color(0xFF5A5A5A),
            disabledBackground = Color(0xFF333333),
            glass = Color(0xB3292929),
            glassBorder = Color(0x2EFFFFFF),
            glassHighlight = Color(0x24FFFFFF),
            scrim = Color(0x99000000),
            isDark = true,
        )

        internal fun create(dark: Boolean, accentSeed: Color, pureBlack: Boolean): EtaColors {
            val base = if (dark) Dark else Light
            val accent = EtaAccentPalette.fromSeed(accentSeed, dark)
            val themed = base.copy(
                primary = accent.primary,
                primaryHover = accent.primaryHover,
                primaryPressed = accent.primaryPressed,
                primaryForeground = accent.primaryForeground,
                primarySubtle = accent.primarySubtle,
                primarySubtleForeground = accent.primarySubtleForeground,
                brandForeground = accent.brandForeground,
                brandCompound = accent.brandCompound,
                onCompound = accent.onCompound,
                ring = accent.ring,
            )
            if (!dark || !pureBlack) return themed
            return themed.copy(
                background = Color.Black,
                card = Color(0xFF111111),
                popover = Color(0xFF181818),
                border = Color(0xFF333333),
                borderSubtle = Color(0xFF242424),
                divider = Color(0xFF242424).copy(alpha = EtaAlpha.divider),
                input = Color(0xFF8A8A8A),
                glass = Color(0xB3121212),
            )
        }
    }
}

@Immutable
class EtaTypography {
    val title2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.2f).sp,
    )
    val title3 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.2f).sp,
    )
    val subtitle1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    )
    val subtitle2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    )
    val body2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    )
    val body1Strong = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val body1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val caption1Strong = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val caption1 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val caption2 = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 10.sp,
        lineHeight = 14.sp,
    )
    val button = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val code = TextStyle(
        fontFamily = EtaMonospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    )
}

@Immutable
internal data class EtaAccentPalette(
    val primary: Color,
    val primaryHover: Color,
    val primaryPressed: Color,
    val primaryForeground: Color,
    val primarySubtle: Color,
    val primarySubtleForeground: Color,
    val brandForeground: Color,
    val brandCompound: Color,
    val onCompound: Color,
    val ring: Color,
) {
    companion object {
        private val DefaultBrand = Color(0xFF44515E)

        fun fromSeed(seed: Color, dark: Boolean): EtaAccentPalette {
            if (isDefaultBrand(seed)) return default(dark)
            // 用户偏好中性低饱和：把任意强调色向灰阶压 55%，保留色相但不刺眼。
            val seed = desaturate(seed, 0.55f)
            val surface = if (dark) Color(0xFF292929) else Color(0xFFFFFFFF)
            val canvas = if (dark) Color(0xFF1F1F1F) else Color(0xFFF5F5F5)
            val primary = ensureContrast(seed, Color.White, 4.5f, towardWhite = false)
            // 浅色画布比卡片更深、深色画布比卡片更暗，取对文字更不利的那个底色兜底。
            val foregroundBackground = if (dark) surface else canvas
            val brandForeground = ensureContrast(seed, foregroundBackground, 4.5f, towardWhite = dark)
            val compound = ensureContrast(seed, surface, 3.0f, towardWhite = dark)
            val onCompound = if (contrast(Color.White, compound) >= 4.5f) Color.White else Color(0xFF242424)
            val subtle = if (dark) mix(canvas, seed, 0.18f) else mix(Color.White, seed, 0.12f)
            val subtleForeground = ensureContrast(seed, subtle, 4.5f, towardWhite = dark)
            val hover = if (dark) mix(primary, Color.White, 0.12f) else mix(primary, Color.Black, 0.10f)
            val pressed = mix(primary, Color.Black, 0.22f)
            return EtaAccentPalette(
                primary = primary,
                primaryHover = hover,
                primaryPressed = pressed,
                primaryForeground = Color.White,
                primarySubtle = subtle,
                primarySubtleForeground = subtleForeground,
                brandForeground = brandForeground,
                brandCompound = compound,
                onCompound = onCompound,
                ring = brandForeground,
            )
        }

        fun default(dark: Boolean): EtaAccentPalette = if (dark) {
            EtaAccentPalette(
                primary = Color(0xFF5C6975),
                primaryHover = Color(0xFF67747F),
                primaryPressed = Color(0xFF4A545D),
                primaryForeground = Color(0xFFFFFFFF),
                primarySubtle = Color(0xFF23282D),
                primarySubtleForeground = Color(0xFFB6C2CC),
                brandForeground = Color(0xFFB6C2CC),
                brandCompound = Color(0xFF9AA8B4),
                onCompound = Color(0xFF14181C),
                ring = Color(0xFF9AA8B4),
            )
        } else {
            EtaAccentPalette(
                primary = Color(0xFF44515E),
                primaryHover = Color(0xFF37424D),
                primaryPressed = Color(0xFF2A333C),
                primaryForeground = Color.White,
                primarySubtle = Color(0xFFEDEFF1),
                primarySubtleForeground = Color(0xFF44515E),
                brandForeground = Color(0xFF44515E),
                brandCompound = Color(0xFF44515E),
                onCompound = Color.White,
                ring = Color(0xFF5A6875),
            )
        }

        private fun desaturate(color: Color, amount: Float): Color {
            val gray = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
            return Color(
                red = color.red + (gray - color.red) * amount,
                green = color.green + (gray - color.green) * amount,
                blue = color.blue + (gray - color.blue) * amount,
                alpha = color.alpha,
            )
        }

        private fun isDefaultBrand(color: Color): Boolean {
            val r = color.red - DefaultBrand.red
            val g = color.green - DefaultBrand.green
            val b = color.blue - DefaultBrand.blue
            return r * r + g * g + b * b < 0.0004f
        }
    }
}

internal fun contrast(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val hi = max(la, lb)
    val lo = min(la, lb)
    return (hi + 0.05f) / (lo + 0.05f)
}

private fun relativeLuminance(color: Color): Float {
    fun channel(value: Float): Float =
        if (value <= 0.03928f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)

    return 0.2126f * channel(color.red) +
        0.7152f * channel(color.green) +
        0.0722f * channel(color.blue)
}

private fun ensureContrast(
    color: Color,
    background: Color,
    minContrast: Float,
    towardWhite: Boolean,
): Color {
    if (contrast(color, background) >= minContrast) return color
    val target = if (towardWhite) Color.White else Color.Black
    var current = color
    repeat(20) {
        current = mix(current, target, 0.08f)
        if (contrast(current, background) >= minContrast) return current
    }
    return current
}

private fun mix(a: Color, b: Color, amount: Float): Color {
    val t = amount.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = a.alpha + (b.alpha - a.alpha) * t,
    )
}

object EtaShapes {
    val small = RoundedCornerShape(4.dp)
    val medium = RoundedCornerShape(6.dp)
    val large = RoundedCornerShape(8.dp)
    val xlarge = RoundedCornerShape(12.dp)
    val sheetTop = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val full = RoundedCornerShape(percent = 50)
}

object EtaSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 6.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
}

object EtaDimens {
    val zero = 0.dp
    val border = 1.dp
    val hairline = 0.5.dp
    val focusRing = 2.dp
    val topBarHeight = 52.dp
    val touchTarget = 48.dp
    val icon = 20.dp
    val iconSmall = 16.dp
    val iconSmallButton = 18.dp
    val itemMinHeight = 52.dp
    val itemMinHeightTwoLine = 64.dp
    val controlHeight = 32.dp
    val segmentedControlWidth = 156.dp
    val dropdownValueMaxWidth = 128.dp
    val switchWidth = 40.dp
    val switchHeight = 20.dp
    val switchThumb = 18.dp
    val switchTravel = 20.dp
    val dialogMaxWidth = 340.dp
    val selectMaxHeight = 420.dp
    val dialogShadow = 16.dp
    val cardShadow = 2.dp
    val glassBlur = 18.dp
    val sheetHandleWidth = 32.dp
    val sheetHandleHeight = 4.dp
    val badgeHeight = 20.dp
    val emptyIconSize = 48.dp
    val emptyIconGlyph = 24.dp
    val progressSize = 20.dp
    val progressStroke = 2.dp
    val progressTrackHeight = 6.dp
    val checkboxSize = 16.dp
    val checkboxGlyph = 12.dp
    val textAreaMinHeight = 72.dp
    val textAreaMaxHeight = 180.dp
}

/**
 * Eta 动效 token（motion-design skill：LottieFiles Motion Design + Smoothy Animation Compose 配方）。
 * 只做 transform/opacity/color；小东西用 easeBack，大表面用 easeOut，关闭用 easeIn 且更快。
 */
object EtaMotion {
    const val fast = 150
    const val normal = 200
    const val progressMs = 900
    const val colorMs = 150
    const val pressMs = 220
    const val hoverMs = 250
    const val pageMs = 280
    const val popMs = 350
    const val openMs = 420
    const val closeMs = 160
    const val staggerMs = 28
    val ease = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
    val decelerate = CubicBezierEasing(0.1f, 0.9f, 0.2f, 1f)
    val easeBack = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
    val easeOut = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)
    val easeIn = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)

    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.56f, stiffness = 320f)
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 320f)
    fun <T> layout(): SpringSpec<T> = spring(dampingRatio = 0.88f, stiffness = 420f)
}

internal val LocalEtaColors = staticCompositionLocalOf<EtaColors> {
    error("EtaTheme 未提供，Eta 组件必须在 EtaTheme 内使用")
}

internal val LocalEtaTypography = staticCompositionLocalOf<EtaTypography> {
    error("EtaTheme 未提供，Eta 组件必须在 EtaTheme 内使用")
}

object Eta {
    val colors: EtaColors
        @Composable
        @ReadOnlyComposable
        get() = LocalEtaColors.current

    val typography: EtaTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalEtaTypography.current
}

/**
 * 新 UI 的 token 入口。挂在 AgentAppTheme 的 MiuixTheme 内层，旧页面继续用 Miuix，
 * 新页面/新组件只读这里的 token。
 */
@Composable
fun EtaTheme(
    dark: Boolean,
    accentSeed: Color,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = remember(dark, accentSeed, pureBlack) {
        EtaColors.create(dark = dark, accentSeed = accentSeed, pureBlack = pureBlack)
    }
    val typography = remember { EtaTypography() }
    CompositionLocalProvider(
        LocalEtaColors provides colors,
        LocalEtaTypography provides typography,
        content = content,
    )
}
