package io.github.mangi.eta.ui.design.components

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import kotlin.math.roundToInt

/**
 * 系统动画缩放的窗口级单一来源，由 AgentAppTheme 提供一次。
 *
 * 按压反馈几乎每个可点控件都要读这个值，早先每个组合实例各注册一个 ContentObserver：
 * 一次 registerContentObserver 就是一次 binder 调用 + 一个常驻 observer，聊天列表里
 * 几十上百个实例会明显拖慢首帧与页面切换。
 * 用 compositionLocalOf 而不是 static 版本：值极少变（用户改系统动画时长），
 * 但变了只需重组真正读过它的控件，不必整棵树重组。
 */
internal val LocalEtaMotionScale = compositionLocalOf<Float?> { null }

/** 读取系统动画时长缩放（0 表示关闭动画）；0.5 这类半速也要按比例缩短，不能只看是否等于 0。 */
@Composable
internal fun rememberEtaMotionScale(): Float =
    LocalEtaMotionScale.current ?: rememberSystemEtaMotionScale()

/**
 * 直接订阅系统设置的兜底实现：只给没有主题包裹的预览/测试用，
 * 生产路径由 AgentAppTheme 提供 [LocalEtaMotionScale]，组件不再各自注册 observer。
 */
@Composable
internal fun rememberSystemEtaMotionScale(): Float {
    val context = LocalContext.current
    var scale by remember(context) {
        mutableFloatStateOf(
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ).coerceIn(0f, 10f),
        )
    }
    // 用户可能在系统设置里改“动画时长”（0.5x / 关闭）：只读一次会一直用旧值。
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale = Settings.Global.getFloat(
                    resolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ).coerceIn(0f, 10f)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return scale
}

/** 是否允许动画：缩放为 0 时直接落到终态，但仍保留颜色/边框反馈。 */
@Composable
internal fun rememberEtaMotionEnabled(): Boolean = rememberEtaMotionScale() > 0f

/** 把基础时长按系统动画缩放换算成实际毫秒数。 */
@Composable
internal fun etaMotionMs(baseMs: Int): Int {
    val scale = rememberEtaMotionScale()
    return (baseMs * scale).roundToInt()
}

/**
 * 按压反馈的统一缩放：0.97 配 snappy 弹簧，关动画时锁 1。
 * 调用方要把它放在 clickable/selectable **之后**（内层），这样只缩视觉、不缩 48dp 热区。
 */
@Composable
internal fun rememberEtaPressScale(
    pressed: Boolean,
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
): Float {
    val motionEnabled = rememberEtaMotionEnabled()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) pressedScale else 1f,
        animationSpec = EtaMotion.snappy(),
        label = "eta_press_scale",
    )
    return scale
}

/**
 * 按压背景色的统一过渡：150ms ease-out，不瞬变；关动画时直接落终态。
 * 颜色变化本身也是反馈的一部分，直接切换会显得“跳”。
 */
@Composable
internal fun rememberEtaPressedColor(
    pressed: Boolean,
    resting: Color,
    pressedColor: Color,
    enabled: Boolean = true,
): Color = animateColorAsState(
    targetValue = if (pressed && enabled) pressedColor else resting,
    animationSpec = tween(durationMillis = etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.cssDefault),
    label = "eta_pressed_color",
).value

/**
 * 焦点环画在控件边界**外侧**（向外扩一圈），不占布局尺寸、也不盖住 1dp 描边与文字。
 * 早先用同 bounds 的 border，2dp 环会压在内侧，看起来像边框变粗而不是焦点提示。
 */
@Composable
fun Modifier.etaFocusRing(
    focused: Boolean,
    shape: Shape = RectangleShape,
): Modifier {
    if (!focused) return this
    val color = Eta.colors.ring
    val stroke = EtaDimens.focusRing
    return drawWithContent {
        drawContent()
        val strokePx = stroke.toPx()
        if (size.width <= 0f || size.height <= 0f) return@drawWithContent
        val outline = shape.createOutline(size, layoutDirection, this)
        // 把轮廓按 (size + 2*stroke)/size 放大，让 2dp 环落在边界外侧。
        scale(
            scaleX = (size.width + strokePx * 2f) / size.width,
            scaleY = (size.height + strokePx * 2f) / size.height,
            pivot = center,
        ) {
            drawOutline(outline, color, style = Stroke(width = strokePx))
        }
    }
}

/**
 * 浮层表面（菜单/抽屉/提示）：实底 popover + 1px 发丝描边。
 * 早先的“半透明 + 渐变洗光”在深色下会发灰发脏，已弃用；真正的模糊交给 [etaHazeBlur]。
 * [background] 给独立 window 的 popup 用：它够不到 Haze（模糊只能同窗口），
 * 传一层带 α 的 popover 让背后内容透出来当玻璃感；默认实底不透明。
 */
@Composable
fun Modifier.etaPopoverSurface(
    shape: Shape,
    shadow: Dp? = null,
    background: Color = Color.Unspecified,
): Modifier {
    val colors = Eta.colors
    var surface = this
    // 阴影要在裁切前画，否则圆角外的阴影会被同形裁掉；默认无阴影，避免所有浮层都抬高。
    if (shadow != null) {
        surface = surface.dropShadow(
            shape = shape,
            shadow = Shadow(radius = shadow, color = Color.Black, alpha = 0.16f),
        )
    }
    return surface
        .clip(shape)
        .background(if (background == Color.Unspecified) colors.popover else background)
        .border(EtaDimens.border, colors.border, shape)
}

/** 行内容器（思考块、工具 chip、建议 chip）：muted 底 + 弱描边，不抬升到浮层层级。 */
@Composable
fun Modifier.etaSubtleSurface(shape: Shape): Modifier {
    val colors = Eta.colors
    return this
        .clip(shape)
        .background(colors.muted)
        .border(EtaDimens.border, colors.borderSubtle, shape)
}

/**
 * 真实背景模糊（Haze）：给同一窗口内的浮层（顶栏、输入栏、悬浮面板）用。
 * 调用方必须把被模糊的内容标记为 `Modifier.hazeSource(state)`；内容层与浮层要在同一个 Box 里，
 * 且内容先绘制、浮层后绘制。
 */
@Composable
fun Modifier.etaHazeBlur(
    state: HazeState,
    shape: Shape = RectangleShape,
    blurRadius: Dp = EtaDimens.glassBlur,
): Modifier {
    val colors = Eta.colors
    // 只做低不透明度的 tint（20-22%），否则会把模糊层盖死成“灰块”；取值来自 token。
    val tint = colors.hazeTint
    val style = remember(tint, blurRadius) {
        HazeBlurStyle {
            blurRadius(blurRadius)
            noiseFactor(0f)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
        }
    }
    return this
        .clip(shape)
        .hazeBlur(input = HazeInput.Sources(state), style = style)
}
