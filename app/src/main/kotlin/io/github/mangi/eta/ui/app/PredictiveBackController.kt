package io.github.mangi.eta.ui.app

import android.content.pm.ApplicationInfo
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.rememberEtaMotionEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass

internal object PredictiveBackController {
    private const val METHOD_NAME = "setEnableOnBackInvokedCallback"

    fun apply(applicationInfo: ApplicationInfo, enabled: Boolean): Boolean {
        return runCatching {
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/content/pm/ApplicationInfo;->$METHOD_NAME",
            )
            ApplicationInfo::class.java.getDeclaredMethod(
                METHOD_NAME,
                Boolean::class.javaPrimitiveType,
            ).apply {
                isAccessible = true
                invoke(applicationInfo, enabled)
            }
        }.fold(
            onSuccess = { true },
            onFailure = {
                AndroidAgentLogger.warn("Predictive back setting could not be applied")
                false
            },
        )
    }
}

/**
 * 返回手势进度状态。用读取函数而不是 Float：在 graphicsLayer/drawBehind 里读，
 * 手势期间的更新只触发绘制，不触发整棵树重组（导航页尤其需要）。
 */
@Stable
internal class EtaDismissProgressState internal constructor(
    private val progress: Animatable<Float, AnimationVector1D>,
) {
    fun value(): Float = progress.value

    /** 转场结束后归零，让下一次手势从 0 起算；不能在提交帧归零，否则画面会闪回原位。 */
    internal suspend fun reset() {
        progress.snapTo(0f)
    }
}

/**
 * 所有可返回层共用的跟手进度：手势期间 1:1 跟手，松手提交 dismiss，取消时弹簧回弹。
 * 提交后不归零——归零会让消费方的 `1 - progress` 瞬间回满，画面从“已跟手退出”
 * 弹回全开再播退出动画；重置交给重新启用（enabled 变 true）或 [resetKey] 变化。
 */
@Composable
internal fun rememberEtaPredictiveDismissState(
    enabled: Boolean,
    onDismiss: () -> Unit,
    resetKey: Any? = null,
): EtaDismissProgressState {
    val motionEnabled = rememberEtaMotionEnabled()
    // 松手提交时把跟手进度补到 1 的时长：手势停在 0.7 直接 dismiss 会让画面跳变。
    val commitMs = etaMotionMs(EtaMotion.closeMs)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val state = remember { EtaDismissProgressState(progress) }
    // 重新打开/重新进入可返回状态时归零；关闭过程中不能归零，否则消费方的 `1 - progress`
    // 会瞬间回满，画面从“已跟手退出”弹回全开再播退出动画。
    LaunchedEffect(enabled, resetKey) { if (enabled) progress.snapTo(0f) }
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            // 每次新手势从 0 起算：上一次提交后进度停在终值，直接 collect 会从旧值跳变。
            progress.snapTo(0f)
            events.collect { event -> progress.snapTo(event.progress.coerceIn(0f, 1f)) }
            // 松手提交：先把手势补到终态再 dismiss，消费方的 `1 - progress` 才能连续落到 0。
            if (progress.value < 1f) {
                progress.animateTo(1f, tween(commitMs, easing = EtaMotion.easeOut))
            }
            currentOnDismiss()
        } catch (cancelled: CancellationException) {
            // 手势取消：起一个独立协程做回弹。必须在当前协程里 rethrow，
            // 否则 PredictiveBackHandler 会认为手势正常结束。
            scope.launch {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = if (motionEnabled) EtaMotion.settle() else tween(0),
                )
            }
            throw cancelled
        }
    }
    return state
}

/** 需要把进度当普通值读（组合内计算）时的便捷版本。 */
@Composable
internal fun rememberEtaPredictiveDismiss(
    enabled: Boolean,
    onDismiss: () -> Unit,
    resetKey: Any? = null,
): Float = rememberEtaPredictiveDismissState(enabled, onDismiss, resetKey).value()
