package io.github.mangi.eta.ui.app

import android.content.pm.ApplicationInfo
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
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
    // 只给绘制期读：普通 var 不是快照状态，写它不会触发重组，值在下一帧 graphicsLayer 里直接可见。
    private var swipeEdge: Int = BackEventCompat.EDGE_NONE

    fun value(): Float = progress.value

    /** 手势起点的屏幕边缘；非边缘手势（返回键）为 [BackEventCompat.EDGE_NONE]。 */
    fun edge(): Int = swipeEdge

    internal fun updateEdge(edge: Int) {
        swipeEdge = edge
    }

    /** 转场结束后归零，让下一次手势从 0 起算；不能在提交帧归零，否则画面会闪回原位。 */
    internal suspend fun reset() {
        progress.snapTo(0f)
    }

    /**
     * 全屏侧滑的跟手入口：先记下这次滑动的方向边（决定 translationX 朝哪边、模糊/缩放/底板同源），
     * 再把 progress 归零——上一次手势停在终值，直接 dragTo 会从旧值跳变。
     */
    internal suspend fun beginDrag(edge: Int) {
        updateEdge(edge)
        progress.snapTo(0f)
    }

    /** 全屏侧滑跟手：progress = 横移距离折算值，直接写同一个 Animatable，系统边缘手势那套变换会自动跟上。 */
    internal suspend fun dragTo(value: Float) {
        progress.snapTo(value.coerceIn(0f, 1f))
    }

    /** 全屏侧滑松手后的收尾：提交补到 1 或回弹到 0，都走 [progress] 自己的动画（和边缘手势同一条）。 */
    internal suspend fun animateProgressTo(target: Float, spec: AnimationSpec<Float>) {
        progress.animateTo(target.coerceIn(0f, 1f), spec)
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
    // 页面级返回要「手到哪、页面跟到哪」：进度改由手指位移 / 屏宽算（而不是系统给的归一化
    // progress，那个到提交阈值就是 1，页面只走 4% 位移看起来完全不跟手）。弹层微交互保持
    // 原来的 progress 语义（它们按 0..1 缩放/滑出已经是对的手感）。
    followTouchDistance: Boolean = false,
): EtaDismissProgressState {
    val motionEnabled = rememberEtaMotionEnabled()
    // 松手提交时把跟手进度补到 1 的时长：手势停在 0.7 直接 dismiss 会让画面跳变。
    val commitMs = etaMotionMs(EtaMotion.closeMs)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val state = remember { EtaDismissProgressState(progress) }
    // 真实窗口宽（px）：跟手进度 = 手指位移 / 窗口宽，translationX = 宽 * p 才是 1:1 像素。
    // 用 containerSize 而不是 screenWidthDp * density：后者在界面缩放下会算成 真实宽*缩放。
    val containerWidth = LocalWindowInfo.current.containerSize.width
    val fallbackWidth = LocalConfiguration.current.screenWidthDp * LocalDensity.current.density
    val screenWidthPx = if (containerWidth > 0) containerWidth.toFloat() else fallbackWidth
    // 重新打开/重新进入可返回状态时归零；关闭过程中不能归零，否则消费方的 `1 - progress`
    // 会瞬间回满，画面从“已跟手退出”弹回全开再播退出动画。
    LaunchedEffect(enabled, resetKey) { if (enabled) progress.snapTo(0f) }
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            // 每次新手势从 0 起算：上一次提交后进度停在终值，直接 collect 会从旧值跳变。
            progress.snapTo(0f)
            var startTouchX = Float.NaN
            events.collect { event ->
                // 首帧就记下边缘：手势开始后 translationX 立刻朝手指方向，不等下一次事件。
                state.updateEdge(event.swipeEdge)
                if (followTouchDistance && screenWidthPx > 0f) {
                    // 手指位移（像素）→ 进度：屏宽为 1.0，translationX = 屏宽 * progress 就是 1:1 跟手。
                    if (startTouchX.isNaN()) startTouchX = event.touchX
                    val sign = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
                    val dragged = (event.touchX - startTouchX) * sign
                    progress.snapTo((dragged / screenWidthPx).coerceIn(0f, 1f))
                } else {
                    progress.snapTo(event.progress.coerceIn(0f, 1f))
                }
            }
            // 松手提交：先把手势补到终态再 dismiss，消费方的 `1 - progress` 才能连续落到 0。
            if (progress.value < 1f) {
                progress.animateTo(1f, tween(commitMs, easing = EtaMotion.easeOut))
            }
            currentOnDismiss()
        } catch (cancelled: CancellationException) {
            // 手势取消：起一个独立协程做回弹。必须在当前协程里 rethrow，
            // 否则 PredictiveBackHandler 会认为手势正常结束。
            scope.launch {
                // 取消回弹带一点过冲（snappy 的 damping<1）：用户说的「小回弹」就是手势松手后
                // 页面回到原位时轻轻弹一下，而不是死板地匀速贴回去。
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = if (motionEnabled) EtaMotion.snappy() else tween(0),
                )
            }
            throw cancelled
        }
    }
    return state
}
