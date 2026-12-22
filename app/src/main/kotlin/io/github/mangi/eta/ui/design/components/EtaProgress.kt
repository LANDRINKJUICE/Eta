package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes

/** Fluent ProgressRing 的确定性等待态：线宽 2dp、270° 弧、匀速旋转。 */
@Composable
fun EtaProgressIndicator(
    modifier: Modifier = Modifier,
    size: Dp = EtaDimens.progressSize,
    color: Color = Eta.colors.brandCompound,
) {
    val motionEnabled = rememberEtaMotionEnabled()
    val transition = rememberInfiniteTransition(label = "eta_progress")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (motionEnabled) 360f else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (motionEnabled) EtaMotion.progressMs else 1,
                easing = LinearEasing,
            ),
        ),
        label = "eta_progress_rotation",
    )
    val loadingDescription = stringResource(R.string.preset_loading)
    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = rotation }
            .semantics { contentDescription = loadingDescription },
    ) {
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 270f,
            useCenter = false,
            style = Stroke(width = EtaDimens.progressStroke.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** 确定进度：shadcn Progress 的 6dp 轨道 + 品牌色填充（indicator 用 translateX 150ms 过渡，不重排）。 */
@Composable
fun EtaProgress(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val value = progress.coerceIn(0f, 1f)
    val animated = animateFloatAsState(
        targetValue = value,
        animationSpec = tween(durationMillis = etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.cssDefault),
        label = "eta_progress_value",
    )
    Box(
        modifier = modifier
            .heightIn(min = EtaDimens.progressTrackHeight)
            .clip(EtaShapes.full)
            .background(Eta.colors.muted),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.progressTrackHeight)
                .graphicsLayer { translationX = -(1f - animated.value) * size.width }
                .clip(EtaShapes.full)
                .background(Eta.colors.brandCompound),
        )
    }
}

/**
 * Fluent ProgressRing 的确定进度态：轨道 + 从 12 点起顺时针的圆弧。
 * 解剖照 compose-fluent ProgressRing（startAngle = -90f、sweepAngle = progress * 360f、StrokeCap.Round），
 * 轨道取 Fluent colorNeutralBackground6 对应的 Eta.colors.input；progress 为 null 时只画静态空环，不旋转。
 */
@Composable
fun EtaProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = EtaDimens.progressSize,
    strokeWidth: Dp = EtaDimens.progressStroke,
    color: Color = Eta.colors.brandCompound,
    trackColor: Color = Eta.colors.input,
) {
    val value = progress?.coerceIn(0f, 1f)
    // Fluent useProgressBarStyles：接近 0 时不做动画，避免清零时反向扫一圈。
    val animated = animateFloatAsState(
        targetValue = value ?: 0f,
        animationSpec = tween(
            durationMillis = if (value == null || value <= 0.01f) 0 else etaMotionMs(EtaMotion.colorMs),
            easing = EtaMotion.cssDefault,
        ),
        label = "eta_progress_ring_value",
    )
    Canvas(modifier = modifier.size(size)) {
        val arcSize = this.size
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            size = arcSize,
            style = Stroke(width = strokeWidth.toPx()),
        )
        if (value != null && animated.value > 0f) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = animated.value * 360f,
                useCenter = false,
                size = arcSize,
                style = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}


/**
 * 短暂 loading 不闪转圈：只有 loading 持续超过 [delayMs] 才返回 true。
 *
 * 进入页面/返回时状态对象必然重建，先 `loaded=false` 一帧再变成 true（读盘通常 <50ms），
 * 直接画 EtaProgressIndicator 就变成「一瞬间的转圈」。延迟一小段再显示，快加载根本不会出现。
 */
@Composable
fun rememberEtaDelayedLoading(loading: Boolean, delayMs: Long = 180L): Boolean {
    var visible by remember(loading) { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) {
            delay(delayMs)
            visible = true
        } else {
            visible = false
        }
    }
    return visible
}
