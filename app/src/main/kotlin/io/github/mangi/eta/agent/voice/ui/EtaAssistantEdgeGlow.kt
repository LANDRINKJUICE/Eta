package io.github.mangi.eta.agent.voice.ui

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.RoundedCorner
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.isActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private const val POWER_BUTTON_HEIGHT_RATIO = 0.355f
private const val POWER_HALO_HOLD_SECONDS = 0.06f
private const val POWER_HALO_MOVE_SECONDS = 0.46f
private const val POWER_HALO_END_SECONDS = 0.64f
private const val STREAMER_START_SECONDS = 0.05f
internal const val ASSISTANT_EDGE_ARRIVAL_MS = 220L
private const val BOTTOM_REVEAL_SECONDS = 0.20f
private const val STREAMER_SETTLE_SECONDS = 0.48f

private val edgeArrivalSeconds = ASSISTANT_EDGE_ARRIVAL_MS / 1000f
private val bottomRevealEndSeconds = edgeArrivalSeconds + BOTTOM_REVEAL_SECONDS
private val wakeHandoffSeconds = bottomRevealEndSeconds
private val entranceDurationSeconds = max(POWER_HALO_END_SECONDS, STREAMER_SETTLE_SECONDS)

private val haloEasing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private val streamerEasing = CubicBezierEasing(0.20f, 0f, 0.12f, 1f)
private val bottomRevealEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val StreamerGradientPositions = floatArrayOf(0f, 0.25f, 0.62f, 0.86f, 1f)
private val RimGradientPositions = floatArrayOf(0f, 0.18f, 0.42f, 0.64f, 0.84f, 1f)
private val BottomLobeRadiiRatio = floatArrayOf(0.32f, 0.38f, 0.36f, 0.30f)

/**
 * 光色取当前主题的前景色：浅色主题是近黑、深色主题是近白。
 * 界面已是 shadcn neutral 纯灰阶，之前那套蓝紫粉极光渐变会和主界面直接割裂，
 * 所以全部亮部只用同一个颜色，靠 alpha 阶梯区分强弱。
 */
private fun glowStreamerGradient(glow: Color): IntArray = intArrayOf(
    glow.copy(alpha = 0f).toArgb(),
    glow.copy(alpha = 0.45f).toArgb(),
    glow.copy(alpha = 0.72f).toArgb(),
    glow.copy(alpha = 0.92f).toArgb(),
    glow.toArgb(),
)

private fun glowRimGradient(glow: Color): IntArray = intArrayOf(
    glow.copy(alpha = 0f).toArgb(),
    glow.copy(alpha = 0.40f).toArgb(),
    glow.copy(alpha = 0.68f).toArgb(),
    glow.copy(alpha = 0.68f).toArgb(),
    glow.copy(alpha = 0.40f).toArgb(),
    glow.copy(alpha = 0f).toArgb(),
)

private fun glowLobePalettes(glow: Color): List<List<Color>> = listOf(
    listOf(glow.copy(alpha = 0.40f), Color.Transparent),
    listOf(glow.copy(alpha = 0.32f), Color.Transparent),
    listOf(glow.copy(alpha = 0.36f), Color.Transparent),
    listOf(glow.copy(alpha = 0.28f), Color.Transparent),
)

@Composable
private fun rememberBottomCornerRadiiPx(): Pair<Float, Float> {
    val context = LocalContext.current
    val fallbackPx = with(LocalDensity.current) { 36.dp.toPx() }
    return remember(context, fallbackPx) {
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        val bottomLeft = display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
            ?.radius?.takeIf { it > 0 }?.toFloat() ?: fallbackPx
        val bottomRight = display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT)
            ?.radius?.takeIf { it > 0 }?.toFloat() ?: fallbackPx
        bottomLeft to bottomRight
    }
}

/**
 * 初次唤醒从右侧电源键激发极光光晕，沿真实屏幕圆角连续包覆滑入底部声场；
 * 聆听期间底部流光与两侧圆角余晖随语音音量柔和呼吸，手动切回语音时直接恢复底部光场。
 */
@Composable
internal fun EtaAssistantEdgeGlow(
    active: Boolean,
    onEntranceFinished: () -> Unit,
    modifier: Modifier = Modifier,
    level: () -> Float = { 0f },
) {
    var entranceNotified by remember { mutableStateOf(false) }
    var firstWakeComplete by remember { mutableStateOf(false) }
    val entranceFinished by rememberUpdatedState(onEntranceFinished)
    val currentLevel by rememberUpdatedState(level)
    val (bottomLeftRadiusPx, bottomRightRadiusPx) = rememberBottomCornerRadiiPx()
    val glow = Eta.colors.foreground
    val powerAuroraCore = remember(glow) { glow.copy(alpha = 0.30f) }
    val powerAuroraMid = remember(glow) { glow.copy(alpha = 0.14f) }
    val streamerGradientArgb = remember(glow) { glowStreamerGradient(glow) }
    val bottomRimGradientArgb = remember(glow) { glowRimGradient(glow) }
    val bottomLobePalettes = remember(glow) { glowLobePalettes(glow) }
    val powerAuroraBrush = remember(powerAuroraCore, powerAuroraMid) {
        Brush.radialGradient(
            colorStops = arrayOf(
                0f to powerAuroraCore,
                0.46f to powerAuroraMid,
                1f to Color.Transparent,
            ),
            center = Offset.Zero,
            radius = 1f,
        )
    }
    val streamerHeadBrush = remember(glow) {
        Brush.radialGradient(
            colors = listOf(glow, glow.copy(alpha = 0.50f), Color.Transparent),
            center = Offset.Zero,
            radius = 1f,
        )
    }
    val bottomLobeBrushes = remember(bottomLobePalettes) {
        bottomLobePalettes.map { palette ->
            Brush.radialGradient(
                colors = palette,
                center = Offset.Zero,
                radius = 1f,
            )
        }
    }
    val motionEnabled = rememberEtaMotionEnabled()

    val opacity by animateFloatAsState(
        targetValue = if (active || !firstWakeComplete) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (active || !firstWakeComplete) 140 else 260,
            easing = FastOutSlowInEasing,
        ),
        label = "assistant_edge_glow",
    )
    var seconds by remember { mutableFloatStateOf(0f) }
    var voiceEnvelope by remember { mutableFloatStateOf(0f) }
    val clock = remember { longArrayOf(0L) }

    val fullTrackPath = remember { Path() }
    val segmentPath = remember { Path() }
    val cradleRimPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }
    val headPos = remember { FloatArray(2) }
    val tailPos = remember { FloatArray(2) }
    val bottomLobeCentersX = remember { FloatArray(4) }
    val haloStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }
    val coreStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    }

    LaunchedEffect(active, motionEnabled) {
        if (!active && firstWakeComplete) return@LaunchedEffect
        if (!motionEnabled) {
            // 关动画时直接补齐入场终值与回调，避免依赖帧循环通知“已进入”。
            seconds = entranceDurationSeconds
            voiceEnvelope = if (active) currentLevel().coerceIn(0f, 1f) else 0f
            if (!entranceNotified) {
                entranceNotified = true
                entranceFinished()
            }
            if (!firstWakeComplete) firstWakeComplete = true
            return@LaunchedEffect
        }
        while (isActive) {
            withFrameNanos { now ->
                if (clock[0] == 0L) clock[0] = now
                seconds = (now - clock[0]) / 1_000_000_000f
                val targetEnergy = if (active) currentLevel().coerceIn(0f, 1f) else 0f
                val smoothing = if (targetEnergy > voiceEnvelope) 0.26f else 0.08f
                voiceEnvelope += (targetEnergy - voiceEnvelope) * smoothing
                if (!entranceNotified && seconds >= wakeHandoffSeconds) {
                    entranceNotified = true
                    entranceFinished()
                }
                if (!firstWakeComplete && seconds >= entranceDurationSeconds) {
                    firstWakeComplete = true
                }
            }
            if (!active && firstWakeComplete && opacity <= 0.01f) break
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val alpha = opacity
        if (alpha <= 0f || size.width <= 0f || size.height <= 0f) return@Canvas
        val width = size.width
        val height = size.height
        val hardware = drawContext.canvas.nativeCanvas.isHardwareAccelerated
        val wakeEntry = !firstWakeComplete && height > width
        val powerY = height * POWER_BUTTON_HEIGHT_RATIO
        val inset = 1.5f * density
        val cornerR = (bottomRightRadiusPx - inset).coerceIn(12f * density, minOf(width, height) * 0.22f)
        val cornerL = (bottomLeftRadiusPx - inset).coerceIn(12f * density, minOf(width, height) * 0.22f)

        // 1. 电源键极光呼吸点亮。
        if (wakeEntry && seconds < POWER_HALO_END_SECONDS) {
            val early = (seconds / POWER_HALO_HOLD_SECONDS).coerceIn(0f, 1f)
            val late = haloEasing.transform(
                ((seconds - POWER_HALO_HOLD_SECONDS) /
                    (POWER_HALO_END_SECONDS - POWER_HALO_HOLD_SECONDS)).coerceIn(0f, 1f),
            )
            val radiusScale = density / 3f
            val radius = ((240f + 560f * early) + 880f * late) * radiusScale
            val driftY = haloEasing.transform((seconds / POWER_HALO_MOVE_SECONDS).coerceIn(0f, 1f))
            val center = Offset(
                width * 1.24f,
                powerY + (height * 0.62f - powerY) * 0.55f * driftY,
            )
            val haloFade = if (seconds < POWER_HALO_HOLD_SECONDS) early else (1f - late)
            val safeRadius = radius.coerceAtLeast(1f)
            withTransform({
                translate(center.x, center.y)
                scale(safeRadius, safeRadius, pivot = Offset.Zero)
            }) {
                drawCircle(
                    brush = powerAuroraBrush,
                    center = Offset.Zero,
                    radius = 1f,
                    alpha = alpha * haloFade,
                )
            }
        }

        // 2. 沿右侧边框经右下真实圆角包覆滑入底边的流光拖尾。
        if (wakeEntry && seconds >= STREAMER_START_SECONDS && seconds < STREAMER_SETTLE_SECONDS) {
            val rawProgress = ((seconds - STREAMER_START_SECONDS) /
                (bottomRevealEndSeconds - STREAMER_START_SECONDS)).coerceIn(0f, 1f)
            val travel = streamerEasing.transform(rawProgress)
            val fadeOut = (1f - ((seconds - bottomRevealEndSeconds) /
                (STREAMER_SETTLE_SECONDS - bottomRevealEndSeconds)).coerceIn(0f, 1f))

            fullTrackPath.reset()
            fullTrackPath.moveTo(width - inset, powerY)
            fullTrackPath.lineTo(width - inset, height - inset - cornerR)
            fullTrackPath.arcTo(
                width - inset - cornerR * 2f,
                height - inset - cornerR * 2f,
                width - inset,
                height - inset,
                0f,
                90f,
                false,
            )
            fullTrackPath.lineTo(inset + cornerL, height - inset)
            fullTrackPath.arcTo(
                inset,
                height - inset - cornerL * 2f,
                inset + cornerL * 2f,
                height - inset,
                90f,
                72f,
                false,
            )

            pathMeasure.setPath(fullTrackPath, false)
            val totalLength = pathMeasure.length
            if (totalLength > 1f) {
                val headDist = totalLength * travel
                val tailSpan = totalLength * (0.34f + 0.18f * sin(travel * Math.PI).toFloat())
                val tailDist = (headDist - tailSpan).coerceAtLeast(0f)
                segmentPath.reset()
                if (headDist > tailDist + 1f && pathMeasure.getSegment(tailDist, headDist, segmentPath, true)) {
                    pathMeasure.getPosTan(headDist, headPos, null)
                    pathMeasure.getPosTan(tailDist, tailPos, null)

                    val ribbonShader = LinearGradient(
                        tailPos[0],
                        tailPos[1],
                        headPos[0] + 0.5f,
                        headPos[1] + 0.5f,
                        streamerGradientArgb,
                        StreamerGradientPositions,
                        Shader.TileMode.CLAMP,
                    )
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        haloStrokePaint.shader = ribbonShader
                        haloStrokePaint.strokeWidth = 16f * density
                        haloStrokePaint.maskFilter = if (hardware) {
                            BlurMaskFilter(11f * density, BlurMaskFilter.Blur.NORMAL)
                        } else {
                            null
                        }
                        haloStrokePaint.alpha = (alpha * fadeOut * (if (hardware) 0.62f else 0.24f) * 255f).toInt()
                        native.drawPath(segmentPath, haloStrokePaint)

                        coreStrokePaint.shader = ribbonShader
                        coreStrokePaint.strokeWidth = 3.2f * density
                        coreStrokePaint.alpha = (alpha * fadeOut * 0.92f * 255f).toInt()
                        native.drawPath(segmentPath, coreStrokePaint)
                    }

                    val headCenter = Offset(headPos[0], headPos[1])
                    val headRadius = 20f * density
                    withTransform({
                        translate(headCenter.x, headCenter.y)
                        scale(headRadius, headRadius, pivot = Offset.Zero)
                    }) {
                        drawCircle(
                            brush = streamerHeadBrush,
                            center = Offset.Zero,
                            radius = 1f,
                            alpha = alpha * fadeOut * 0.72f,
                        )
                    }
                }
            }
        }

        // 3. 底部流光温床与双侧圆角柔光托底。
        val bottomEntry = if (wakeEntry) {
            bottomRevealEasing.transform(
                ((seconds - edgeArrivalSeconds * 0.78f) / (BOTTOM_REVEAL_SECONDS * 1.15f)).coerceIn(0f, 1f),
            )
        } else {
            1f
        }
        if (bottomEntry <= 0f) return@Canvas

        val slowDrift = sin(seconds * 0.95f) * 0.045f
        val secondaryDrift = cos(seconds * 0.68f) * 0.03f
        val voiceLift = voiceEnvelope * 0.38f
        val glowHeight = (88f + 34f * voiceEnvelope) * density * (0.72f + 0.28f * bottomEntry)

        bottomLobeCentersX[0] = (0.12f + slowDrift) * width
        bottomLobeCentersX[1] = (0.39f - secondaryDrift) * width
        bottomLobeCentersX[2] = (0.66f + secondaryDrift) * width
        bottomLobeCentersX[3] = (0.88f - slowDrift * 0.8f) * width
        val safeGlowHeight = glowHeight.coerceAtLeast(1f)

        for (index in bottomLobePalettes.indices) {
            val centerX = bottomLobeCentersX[index]
            val centerY = height + glowHeight * 0.12f
            val horizontalRadius = (width * BottomLobeRadiiRatio[index]).coerceAtLeast(glowHeight)
            val lobeAlpha = (alpha * bottomEntry * (0.78f + voiceLift)).coerceIn(0f, 1f)
            withTransform({
                translate(centerX, centerY)
                scale(horizontalRadius, safeGlowHeight, pivot = Offset.Zero)
            }) {
                drawCircle(
                    brush = bottomLobeBrushes[index],
                    center = Offset.Zero,
                    radius = 1f,
                    alpha = lobeAlpha,
                )
            }
        }

        // 贴合底部与左右圆角的细腻呼吸边光。
        val rimClimb = (22f + 26f * voiceEnvelope) * density * bottomEntry
        cradleRimPath.reset()
        cradleRimPath.moveTo(inset, height - inset - cornerL - rimClimb)
        cradleRimPath.lineTo(inset, height - inset - cornerL)
        cradleRimPath.arcTo(
            inset,
            height - inset - cornerL * 2f,
            inset + cornerL * 2f,
            height - inset,
            180f,
            -90f,
            false,
        )
        cradleRimPath.lineTo(width - inset - cornerR, height - inset)
        cradleRimPath.arcTo(
            width - inset - cornerR * 2f,
            height - inset - cornerR * 2f,
            width - inset,
            height - inset,
            90f,
            -90f,
            false,
        )
        cradleRimPath.lineTo(width - inset, height - inset - cornerR - rimClimb)

        val shimmerShift = sin(seconds * 1.35f) * width * 0.12f
        val rimShader = LinearGradient(
            shimmerShift,
            height,
            width + shimmerShift,
            height,
            bottomRimGradientArgb,
            RimGradientPositions,
            Shader.TileMode.CLAMP,
        )
        val rimBreath = 0.46f + 0.12f * sin(seconds * 2.1f) + 0.34f * voiceEnvelope
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (hardware) {
                haloStrokePaint.shader = rimShader
                haloStrokePaint.strokeWidth = (8.5f + 4.5f * voiceEnvelope) * density
                haloStrokePaint.maskFilter = BlurMaskFilter(8f * density, BlurMaskFilter.Blur.NORMAL)
                haloStrokePaint.alpha = (alpha * bottomEntry * rimBreath * 0.65f * 255f).toInt().coerceIn(0, 255)
                native.drawPath(cradleRimPath, haloStrokePaint)
            }
            coreStrokePaint.shader = rimShader
            coreStrokePaint.strokeWidth = (2.2f + 0.9f * voiceEnvelope) * density
            coreStrokePaint.alpha = (alpha * bottomEntry * rimBreath * 0.88f * 255f).toInt().coerceIn(0, 255)
            native.drawPath(cradleRimPath, coreStrokePaint)
        }
    }
}
