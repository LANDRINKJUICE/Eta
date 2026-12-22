package io.github.mangi.eta.agent.overlay.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.virtualdisplay.VirtualDisplaySnapshot
import io.github.mangi.eta.agent.virtualdisplay.VirtualTouchEffect
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import kotlin.math.hypot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 镶嵌在收起态顶部胶囊右侧的 18×32.dp 实时微缩取景器（Micro-Lens）。
 *
 * 平时安静展示虚拟屏缩略画面；当虚拟屏内发生点击或滑动时，外圈泛起柔和的呼吸微光。
 */
@Composable
internal fun VirtualDisplayMicroLens(
    snapshot: VirtualDisplaySnapshot,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(snapshot.touchEffect?.sequence) {
        if (snapshot.touchEffect != null) {
            pulse.snapTo(1f)
            pulse.animateTo(0f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
    }

    val borderColor = androidx.compose.ui.graphics.lerp(
        Eta.colors.foreground.copy(alpha = 0.14f),
        accent.copy(alpha = 0.78f),
        pulse.value,
    )
    val lensShape = RoundedCornerShape(MicroLensCorner)

    Box(
        modifier = modifier
            .size(width = MicroLensWidth, height = MicroLensHeight)
            .graphicsLayer {
                val scale = 1f + 0.06f * pulse.value
                scaleX = scale
                scaleY = scale
            }
            .clip(lensShape)
            .background(Eta.colors.muted)
            .border(width = MicroLensBorderWidth, color = borderColor, shape = lensShape),
        contentAlignment = Alignment.Center,
    ) {
        val frame = snapshot.frame
        if (frame != null) {
            Image(
                bitmap = frame,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(MicroLensPlaceholderSize)
                    .clip(RoundedCornerShape(MicroLensPlaceholderCorner))
                    .background(accent.copy(alpha = 0.55f)),
            )
        }
        val effect = snapshot.touchEffect
        if (effect != null && pulse.value > 0.02f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val (nx, ny) = when (effect) {
                    is VirtualTouchEffect.Tap -> effect.normalizedX to effect.normalizedY
                    is VirtualTouchEffect.Swipe -> effect.endX to effect.endY
                }
                val center = Offset(nx * size.width, ny * size.height)
                drawCircle(
                    color = accent.copy(alpha = 0.85f * pulse.value),
                    radius = MicroLensTouchRadius.toPx(),
                    center = center,
                )
            }
        }
    }
}

/**
 * 画廊装裱式虚拟屏视窗（Gallery Matte Stage）。
 *
 * 采用外框 28.dp + 10.dp 留白衬底 + 内画框 18.dp 的同心圆角装裱设计，
 * 支持用户手指直接在画布上点按/滑动接管，以及一键全屏投射至物理主屏。
 */
@Composable
internal fun VirtualDisplayStageSection(
    snapshot: VirtualDisplaySnapshot,
    accent: Color,
    isPaused: Boolean,
    onTakeOver: () -> Unit,
    onResumeAuto: () -> Unit,
    onFullscreen: () -> Unit,
    onTapCanvas: (Float, Float, Boolean) -> Unit,
    onSwipeCanvas: (Float, Float, Float, Float, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frameShape = RoundedCornerShape(StageCanvasCorner)
    val borderColor = if (snapshot.userControlling || isPaused) {
        accent.copy(alpha = 0.42f)
    } else {
        Eta.colors.foreground.copy(alpha = 0.08f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = StageMattePadding, vertical = EtaSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // ── 画廊留白内衬画布（Concentric 18.dp Corner） ────────────────────
        Box(
            modifier = Modifier
                .height(StageCanvasHeight)
                .aspectRatio(snapshot.aspectRatio, matchHeightConstraintsFirst = true)
                .clip(frameShape)
                .background(Eta.colors.muted)
                .border(width = StageCanvasBorderWidth, color = borderColor, shape = frameShape)
                .pointerInput(snapshot.displayId, snapshot.userControlling, isPaused) {
                    val touchSlopPx = viewConfiguration.touchSlop
                    val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val startPos = down.position
                        val downAt = SystemClock.uptimeMillis()
                        var lastPos = startPos
                        var dragged = false

                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change != null) {
                                lastPos = change.position
                                if (hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) > touchSlopPx) {
                                    dragged = true
                                }
                                change.consume()
                            }
                        } while (event.changes.any { it.pressed })

                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        if (!snapshot.userControlling && !isPaused) {
                            onTakeOver()
                        }
                        val elapsed = (SystemClock.uptimeMillis() - downAt).toInt()
                        if (dragged) {
                            onSwipeCanvas(
                                (startPos.x / w).coerceIn(0f, 1f),
                                (startPos.y / h).coerceIn(0f, 1f),
                                (lastPos.x / w).coerceIn(0f, 1f),
                                (lastPos.y / h).coerceIn(0f, 1f),
                                elapsed.coerceIn(180, 900),
                            )
                        } else {
                            onTapCanvas(
                                (lastPos.x / w).coerceIn(0f, 1f),
                                (lastPos.y / h).coerceIn(0f, 1f),
                                elapsed >= longPressTimeoutMs,
                            )
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val frame = snapshot.frame
            if (frame != null) {
                Image(
                    bitmap = frame,
                    contentDescription = snapshot.appName.ifBlank {
                        stringResource(R.string.overlay_virtual_canvas_auto)
                    },
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                EtaText(
                    text = snapshot.appName.ifBlank {
                        stringResource(R.string.overlay_virtual_canvas_auto)
                    },
                    color = Eta.colors.mutedForeground.copy(alpha = 0.6f),
                    fontSize = StagePlaceholderSize,
                )
            }

            VirtualTouchEffectOverlay(
                effect = snapshot.touchEffect,
                accent = accent,
            )
        }

        Spacer(Modifier.height(EtaSpacing.s + EtaSpacing.xs))

        // ── 极简画廊信息与接管栏 ───────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EtaSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val modeLabel = stringResource(
                if (snapshot.userControlling || isPaused) {
                    R.string.overlay_virtual_canvas_takeover
                } else {
                    R.string.overlay_virtual_canvas_auto
                },
            )
            val footerTitle = if (snapshot.appName.isNotBlank()) {
                "${snapshot.appName} · $modeLabel"
            } else {
                modeLabel
            }
            EtaText(
                text = footerTitle,
                color = Eta.colors.mutedForeground,
                fontSize = StageFooterSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(EtaSpacing.s))
            StagePillButton(
                label = stringResource(
                    if (snapshot.userControlling || isPaused) {
                        R.string.overlay_virtual_continue
                    } else {
                        R.string.overlay_virtual_takeover
                    },
                ),
                highlighted = snapshot.userControlling || isPaused,
                accent = accent,
                onClick = {
                    if (snapshot.userControlling || isPaused) onResumeAuto() else onTakeOver()
                },
            )
            Spacer(Modifier.width(EtaSpacing.sm))
            StagePillButton(
                label = stringResource(R.string.overlay_virtual_fullscreen),
                highlighted = false,
                accent = accent,
                onClick = onFullscreen,
            )
        }
    }
}

@Composable
private fun StagePillButton(
    label: String,
    highlighted: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val bg = if (highlighted) {
        accent.copy(alpha = 0.16f)
    } else {
        Eta.colors.muted
    }
    val textColor = if (highlighted) {
        accent
    } else {
        Eta.colors.foreground
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = rememberEtaPressScale(pressed)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = bg,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    // 27dp 视觉高只够当胶囊；外层给 48dp 热区，缩放放在内层，热区不跟着缩。
    Box(
        modifier = Modifier
            .heightIn(min = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(StagePillHeight)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(StagePillCorner))
                .background(background)
                .padding(horizontal = StagePillHorizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            EtaText(
                text = label,
                color = textColor,
                fontSize = StagePillTextSize,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * 画布内生微距触控光效：点击呈现双层阻尼水波纹，滑动呈现流光尾迹。
 */
@Composable
private fun VirtualTouchEffectOverlay(
    effect: VirtualTouchEffect?,
    accent: Color,
) {
    if (effect == null) return
    val progress = remember(effect.sequence) { Animatable(0f) }
    LaunchedEffect(effect.sequence) {
        val duration = when (effect) {
            is VirtualTouchEffect.Tap -> if (effect.longPress) 540 else 380
            is VirtualTouchEffect.Swipe -> effect.durationMs.coerceIn(240, 900)
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = duration,
                easing = if (effect is VirtualTouchEffect.Tap) FastOutSlowInEasing else LinearEasing,
            ),
        )
    }

    val p = progress.value
    if (p >= 0.99f) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        when (effect) {
            is VirtualTouchEffect.Tap -> {
                val cx = effect.normalizedX * size.width
                val cy = effect.normalizedY * size.height
                val center = Offset(cx, cy)
                val maxRadius = (if (effect.longPress) LongPressRippleMaxRadius else TapRippleMaxRadius).toPx()
                val minRadius = RippleMinRadius.toPx()
                val radius = lerp(minRadius, maxRadius, p)
                val fade = (1f - p).coerceIn(0f, 1f)

                drawCircle(
                    color = accent.copy(alpha = 0.18f * fade),
                    radius = radius,
                    center = center,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.88f * fade),
                    radius = radius,
                    center = center,
                    style = Stroke(width = RippleStroke.toPx()),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.92f * (1f - p * 0.7f)),
                    radius = RippleCoreRadius.toPx(),
                    center = center,
                )
            }

            is VirtualTouchEffect.Swipe -> {
                val sx = effect.startX * size.width
                val sy = effect.startY * size.height
                val ex = effect.endX * size.width
                val ey = effect.endY * size.height
                val curX = lerp(sx, ex, p)
                val curY = lerp(sy, ey, p)
                val fade = if (p < 0.75f) 1f else (1f - (p - 0.75f) / 0.25f).coerceIn(0f, 1f)

                drawLine(
                    color = accent.copy(alpha = 0.55f * fade),
                    start = Offset(sx, sy),
                    end = Offset(curX, curY),
                    strokeWidth = SwipeStroke.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.9f * fade),
                    radius = SwipeHeadRadius.toPx(),
                    center = Offset(curX, curY),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.36f * fade),
                    radius = SwipeHaloRadius.toPx(),
                    center = Offset(curX, curY),
                    style = Stroke(width = SwipeHaloStroke.toPx()),
                )
            }
        }
    }
}

/**
 * 破壁移交全屏放大过渡层（Seamless Materialize Overlay）。
 *
 * 当虚拟屏画面移交物理主屏时，画面从居中画廊视窗比例以弹簧曲线平滑放大贴合至物理全屏，
 * 圆角同步过渡到手机真实屏幕圆角，消除切屏闪烁与割裂感。
 */
@Composable
internal fun VirtualDisplayMaterializeOverlay(
    snapshot: VirtualDisplaySnapshot,
    corners: ScreenCornerRadii,
) {
    val frame = snapshot.frame ?: return
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }

    val expandProgress = animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(
            durationMillis = 280,
            easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
        ),
        label = "vd_materialize_expand",
    )
    val materializeShape = remember(corners.radius) {
        val animatedCorner = object : CornerSize {
            override fun toPx(shapeSize: Size, density: Density): Float = lerp(
                with(density) { StageCanvasCorner.toPx() },
                corners.radius,
                expandProgress.value,
            )
        }
        RoundedCornerShape(animatedCorner, animatedCorner, animatedCorner, animatedCorner)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = frame,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = expandProgress.value
                    val scale = lerp(0.68f, 1f, progress)
                    scaleX = scale
                    scaleY = scale
                    alpha = if (progress < 0.82f) {
                        1f
                    } else {
                        (1f - (progress - 0.82f) / 0.18f).coerceIn(0f, 1f)
                    }
                }
                .clip(materializeShape),
        )
    }
}

private val MicroLensCorner = 6.dp
private val MicroLensWidth = 18.dp
private val MicroLensHeight = 32.dp
private val MicroLensBorderWidth = 0.85.dp
private val MicroLensPlaceholderSize = 4.dp
private val MicroLensPlaceholderCorner = 2.dp
private val MicroLensTouchRadius = 2.2.dp
private val StagePillHeight = 27.dp
private val StagePillCorner = 13.5.dp
private val StagePillHorizontalPadding = 11.dp
private val StagePillTextSize = 11.5.sp
private val StageFooterSize = 11.5.sp
private val StagePlaceholderSize = 12.sp
private val LongPressRippleMaxRadius = 20.dp
private val TapRippleMaxRadius = 15.dp
private val RippleMinRadius = 3.5.dp
private val RippleStroke = 1.6.dp
private val RippleCoreRadius = 2.8.dp
private val SwipeStroke = 2.2.dp
private val SwipeHeadRadius = 4.2.dp
private val SwipeHaloRadius = 8.5.dp
private val SwipeHaloStroke = 1.2.dp
private val StageCanvasBorderWidth = 0.75.dp
private val StageMattePadding = 10.dp
private val StageCanvasCorner = 18.dp
internal val StageCanvasHeight = 336.dp
internal val StageCapsuleWidth = 296.dp
internal val MicroLensCapsuleWidth = 264.dp
internal val DefaultCapsuleWidth = 248.dp
