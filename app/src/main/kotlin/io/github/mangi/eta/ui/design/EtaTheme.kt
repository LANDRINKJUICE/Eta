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
    const val pressed = 0.08f
    const val skeletonMin = 0.45f
    const val skeletonMax = 0.80f
    /** 次级/三级正文文字不透明度（思考行等），深浅主题共用。 */
    const val textSecondary = 0.56f
    const val textTertiary = 0.52f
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
    val secondaryPressed: Color,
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
    val successBorder: Color,
    val warning: Color,
    val warningSubtle: Color,
    val warningBorder: Color,
    val border: Color,
    val borderSubtle: Color,
    /** 弱化分隔线：默认 α=0.55，避免 1dp 线在密集卡片里形成明显网格。 */
    val divider: Color = borderSubtle.copy(alpha = EtaAlpha.divider),
    val input: Color,
    /** 描边按钮的边框：比 input 更深，深色下也要能一眼看出按钮边界。 */
    val outlineBorder: Color,
    val ring: Color,
    val disabled: Color,
    /** 禁用态描边：只表达"当前不可操作"，不承担文字对比度。 */
    val disabledBorder: Color,
    val disabledBackground: Color,
    /** 浮层遮罩：浅色 40% 黑、深色 60% 黑，保证焦点切换而不压死内容。 */
    val scrim: Color,
    /**
     * 图片上的颜色由图片亮度决定，不随 App 主题反转；浅/深两套保持同值，
     * 避免切换主题时同一张图上的文字与遮罩突然跳变。
     */
    /** Haze 模糊层上的低透明 tint（深色压黑、浅色提白），不要硬编码 0x 颜色。 */
    val hazeTint: Color,
    val imageScrim: Color,
    val imageOnSurface: Color,
    val imageOnSurfaceMuted: Color,
    val isDark: Boolean,
) {
    companion object {
        // 配色抄 shadcn/ui 的 neutral 主题（oklch → sRGB）：纯中性灰阶，不掺蓝绿。
        private val Light = EtaColors(
            background = Color(0xFFFFFFFF),
            foreground = Color(0xFF0A0A0A),
            card = Color(0xFFFFFFFF),
            cardForeground = Color(0xFF0A0A0A),
            popover = Color(0xFFFFFFFF),
            popoverForeground = Color(0xFF0A0A0A),
            primary = Color(0xFF171717),
            primaryHover = Color(0xFF2E2E2E),
            primaryPressed = Color(0xFF0A0A0A),
            primaryForeground = Color(0xFFFAFAFA),
            primarySubtle = Color(0xFFF5F5F5),
            primarySubtleForeground = Color(0xFF171717),
            brandForeground = Color(0xFF171717),
            brandCompound = Color(0xFF171717),
            onCompound = Color(0xFFFAFAFA),
            secondary = Color(0xFFF5F5F5),
            secondaryPressed = Color(0xFFE5E5E5),
            secondaryForeground = Color(0xFF171717),
            muted = Color(0xFFF5F5F5),
            mutedForeground = Color(0xFF737373),
            accent = Color(0xFFF5F5F5),
            accentForeground = Color(0xFF171717),
            destructive = Color(0xFFB42318),
            destructiveForeground = Color(0xFFFAFAFA),
            destructiveSubtle = Color(0xFFFEF3F2),
            destructiveBorder = Color(0xFFF3C6C3),
            success = Color(0xFF1F6B4A),
            successSubtle = Color(0xFFF1F7F4),
            successBorder = Color(0xFFC3E0D2),
            warning = Color(0xFF8A6516),
            warningSubtle = Color(0xFFFBF6E9),
            warningBorder = Color(0xFFE8D9B0),
            border = Color(0xFFE5E5E5),
            borderSubtle = Color(0xFFEDEDED),
            input = Color(0xFFD4D4D4),
            outlineBorder = Color(0xFFA3A3A3),
            ring = Color(0xFF737373),
            disabled = Color(0xFF8A8A8A),
            disabledBorder = Color(0xFFE5E5E5),
            disabledBackground = Color(0xFFF5F5F5),
            scrim = Color(0x66000000),
            hazeTint = Color(0x33FFFFFF),
            imageScrim = Color.Black.copy(alpha = 0.38f),
            imageOnSurface = Color.White,
            imageOnSurfaceMuted = Color.White.copy(alpha = 0.92f),
            isDark = false,
        )

        private val Dark = EtaColors(
            background = Color(0xFF0A0A0A),
            foreground = Color(0xFFFAFAFA),
            card = Color(0xFF171717),
            cardForeground = Color(0xFFFAFAFA),
            popover = Color(0xFF171717),
            popoverForeground = Color(0xFFFAFAFA),
            primary = Color(0xFFE5E5E5),
            primaryHover = Color(0xFFF5F5F5),
            primaryPressed = Color(0xFFD4D4D4),
            primaryForeground = Color(0xFF171717),
            primarySubtle = Color(0xFF262626),
            primarySubtleForeground = Color(0xFFFAFAFA),
            brandForeground = Color(0xFFFAFAFA),
            brandCompound = Color(0xFFE5E5E5),
            onCompound = Color(0xFF171717),
            secondary = Color(0xFF262626),
            secondaryPressed = Color(0xFF3F3F3F),
            secondaryForeground = Color(0xFFFAFAFA),
            muted = Color(0xFF262626),
            mutedForeground = Color(0xFFA1A1A1),
            accent = Color(0xFF262626),
            accentForeground = Color(0xFFFAFAFA),
            destructive = Color(0xFFF97066),
            destructiveForeground = Color(0xFF171717),
            destructiveSubtle = Color(0xFF2A1616),
            destructiveBorder = Color(0xFF5A2A26),
            success = Color(0xFF6ECFA3),
            successSubtle = Color(0xFF12241C),
            successBorder = Color(0xFF24543C),
            warning = Color(0xFFE0B65A),
            warningSubtle = Color(0xFF2A2213),
            warningBorder = Color(0xFF5A4A1F),
            border = Color(0x1FFFFFFF),
            borderSubtle = Color(0x14FFFFFF),
            input = Color(0x26FFFFFF),
            outlineBorder = Color(0xFF737373),
            ring = Color(0xFF737373),
            disabled = Color(0xFF7A7A7A),
            disabledBorder = Color(0x1FFFFFFF),
            disabledBackground = Color(0xFF262626),
            scrim = Color(0x99000000),
            hazeTint = Color(0x38171717),
            imageScrim = Color.Black.copy(alpha = 0.38f),
            imageOnSurface = Color.White,
            imageOnSurfaceMuted = Color.White.copy(alpha = 0.92f),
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
                border = Color(0x24FFFFFF),
                borderSubtle = Color(0x14FFFFFF),
                divider = Color(0x14FFFFFF),
                input = Color(0x2EFFFFFF),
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
        // 默认就是 shadcn neutral：纯灰阶，不把颜色“调低饱和”当审美。
        private val DefaultBrand = Color(0xFF171717)

        fun fromSeed(seed: Color, dark: Boolean): EtaAccentPalette {
            if (isDefaultBrand(seed)) return default(dark)
            val surface = if (dark) Color(0xFF171717) else Color(0xFFFFFFFF)
            val canvas = if (dark) Color(0xFF0A0A0A) else Color(0xFFFFFFFF)
            val primaryForeground = if (dark) Color(0xFF171717) else Color(0xFFFAFAFA)
            // 直接用用户选的 seed，只在对比度不够时朝黑/白走最小步长——上一版先混 60-78%
            // 白/黑，等于又把强调色洗成灰（和“降饱和”是同一个错）。
            val primary = ensureContrast(seed, primaryForeground, 4.5f, towardWhite = dark)
            val brandForeground = ensureContrast(seed, if (dark) surface else canvas, 4.5f, towardWhite = dark)
            val compound = ensureContrast(seed, surface, 3.0f, towardWhite = dark)
            val onCompound = if (contrast(Color(0xFFFAFAFA), compound) >= 3.0f) Color(0xFFFAFAFA) else Color(0xFF171717)
            val subtle = if (dark) mix(canvas, seed, 0.16f) else mix(Color.White, seed, 0.08f)
            val subtleForeground = ensureContrast(seed, subtle, 4.5f, towardWhite = dark)
            val hover = if (dark) mix(primary, Color.White, 0.10f) else mix(primary, Color.White, 0.12f)
            val pressed = if (dark) mix(primary, Color.Black, 0.12f) else mix(primary, Color.Black, 0.14f)
            return EtaAccentPalette(
                primary = primary,
                primaryHover = hover,
                primaryPressed = pressed,
                primaryForeground = primaryForeground,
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
                primary = Color(0xFFE5E5E5),
                primaryHover = Color(0xFFF5F5F5),
                primaryPressed = Color(0xFFD4D4D4),
                primaryForeground = Color(0xFF171717),
                primarySubtle = Color(0xFF262626),
                primarySubtleForeground = Color(0xFFFAFAFA),
                brandForeground = Color(0xFFFAFAFA),
                brandCompound = Color(0xFFE5E5E5),
                onCompound = Color(0xFF171717),
                ring = Color(0xFFA1A1A1),
            )
        } else {
            EtaAccentPalette(
                primary = Color(0xFF171717),
                primaryHover = Color(0xFF2E2E2E),
                primaryPressed = Color(0xFF0A0A0A),
                primaryForeground = Color(0xFFFAFAFA),
                primarySubtle = Color(0xFFF5F5F5),
                primarySubtleForeground = Color(0xFF171717),
                brandForeground = Color(0xFF171717),
                brandCompound = Color(0xFF171717),
                onCompound = Color(0xFFFAFAFA),
                ring = Color(0xFF737373),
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
    // shadcn radius 0.625rem = 10dp；按钮/输入 8dp、卡片 10dp、浮层 14dp。
    val small = RoundedCornerShape(4.dp)
    val medium = RoundedCornerShape(8.dp)
    val large = RoundedCornerShape(10.dp)
    val xlarge = RoundedCornerShape(14.dp)
    val sheetTop = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
    /** 用户消息气泡：14dp 圆角 + 右下 4dp 收角，与输入胶囊/卡片同一套形状语言。 */
    val chatBubble = RoundedCornerShape(
        topStart = 14.dp,
        topEnd = 14.dp,
        bottomEnd = 4.dp,
        bottomStart = 14.dp,
    )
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
    val iconSmallButton = 16.dp
    val itemMinHeight = 52.dp
    val itemMinHeightTwoLine = 64.dp
    val controlHeight = 32.dp
    val segmentedControlWidth = 156.dp
    val dropdownValueMaxWidth = 128.dp
    /** 锚定溢出菜单的面板宽度（shadcn DropdownMenuContent 的 240px 手机折算）。 */
    val menuWidth = 240.dp
    val switchWidth = 40.dp
    val switchHeight = 20.dp
    val switchThumb = 18.dp
    val switchTravel = 20.dp
    val dialogMaxWidth = 340.dp
    /** 输入玻璃整体（含 16dp 内缩）的宽度上限；与 dialogMaxWidth 同 340dp 网格，宽屏居中。 */
    val composerMaxWidth = dialogMaxWidth
    val selectMaxHeight = 420.dp
    /** 卡片内自定义内容（表单/动作区）的统一内边距，避免各页 12/16 漂移。 */
    val cardContentPadding = 16.dp
    /** 列表卡/分组块到屏幕边缘的统一外边距（与 SectionHeader 文本起点同网格）。 */
    val pageHorizontalPadding = 16.dp
    val dialogShadow = 16.dp
    val cardShadow = 2.dp
    val glassBlur = 18.dp
    /** 系统 Dialog 窗口背后模糊半径（独立于 Haze 的玻璃模糊）。 */
    val sheetBlurRadius = 24.dp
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
    // Emil Kowalski 动效律：交互反馈 100-200ms、浮层 200-300ms、退出比进入快、不做弹跳过冲。
    const val fast = 150
    const val normal = 200
    const val progressMs = 900
    const val colorMs = 150
    const val pressMs = 120
    const val hoverMs = 150
    const val pageMs = 260
    const val popMs = 220
    const val openMs = 300
    const val closeMs = 150
    const val staggerMs = 30
    val ease = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)
    val decelerate = CubicBezierEasing(0.1f, 0.9f, 0.2f, 1f)
    /** UI 出现的强 ease-out（Emil 的 cubic-bezier(0.23, 1, 0.32, 1)）。 */
    val easeOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    /** 退出用短 ease-in，让关闭比打开更快。 */
    val easeIn = CubicBezierEasing(0.4f, 0f, 1f, 1f)
    val easeBack = easeOut

    // ---- 以下为 shadcn/ui 原文数值（Tailwind v4 theme + tw-animate-css）----
    /** Tailwind 默认 transition 曲线：cubic-bezier(0.4, 0, 0.2, 1)。 */
    val cssDefault = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
    /** tw-animate-css 的 animate-in/out 默认 ease：cubic-bezier(0.25, 0.1, 0.25, 1)。 */
    val cssEase = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
    /** shadcn Sheet 的 ease-in-out：cubic-bezier(0.42, 0, 0.58, 1)。 */
    val cssEaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** shadcn Dialog：进入/退出各 200ms（dialog.tsx `duration-200`）。 */
    const val dialogMs = 200
    /** shadcn Sheet：进入 500ms、退出 300ms（sheet.tsx `duration-500` / `duration-300`）。 */
    const val sheetOpenMs = 500
    const val sheetCloseMs = 300
    /** shadcn Accordion：展开/收起 200ms ease-out（accordion.tsx / tw-animate-css）。 */
    const val accordionMs = 200
    /** shadcn Skeleton：`animate-pulse` 2000ms 循环（tailwind theme.css）。 */
    const val skeletonMs = 2000

    /** 按压缩放用无过冲弹簧，避免“果冻”AI 感。 */
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 600f)
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 320f)
    fun <T> layout(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 420f)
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
