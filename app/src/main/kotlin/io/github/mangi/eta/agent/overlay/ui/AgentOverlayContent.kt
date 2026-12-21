package io.github.mangi.eta.agent.overlay.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.virtualdisplay.VirtualDisplaySnapshot
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.mangi.eta.agent.overlay.AgentOverlayPhase
import io.github.mangi.eta.agent.overlay.AgentOverlayState
import io.github.mangi.eta.agent.overlay.localizedText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.min

/**
 * 边缘流光只取主题前景色，靠 alpha 阶梯区分强弱；多色相扫光会和 neutral 主界面割裂。
 * 返回 ARGB 供底层 Paint 直接消费，避免每帧重组时重复分配 Compose Color 列表。
 */
@Composable
private fun rememberEdgeLightColors(): IntArray {
    val glow = Eta.colors.foreground
    return remember(glow) {
        listOf(
            glow.copy(alpha = 0f),
            glow.copy(alpha = 0.28f),
            glow.copy(alpha = 0.52f),
            glow.copy(alpha = 0.78f),
            glow.copy(alpha = 0f),
        ).map { it.toArgb() }.toIntArray()
    }
}

/**
 * Miuix 的 squircle 曲线只用于绘制屏幕边缘光带；这里按同样的连续曲率半径自己画，
 * 避免浮层窗口为了一个 Path 扩展继续依赖整套 Miuix。控制点系数 0.75 比圆弧（0.5523）
 * 更饱满，转角处贴住屏幕圆角而不是内缩。
 */
private fun Path.addSquircleRect(width: Float, height: Float, cornerRadius: Float) {
    val r = cornerRadius.coerceAtLeast(0f).coerceAtMost(min(width, height) / 2f)
    val k = r * 0.75f
    moveTo(r, 0f)
    lineTo(width - r, 0f)
    cubicTo(width - r + k, 0f, width, k, width, r)
    lineTo(width, height - r)
    cubicTo(width, height - r + k, width - r + k, height, width - r, height)
    lineTo(r, height)
    cubicTo(r - k, height, 0f, height - r + k, 0f, height - r)
    lineTo(0f, r)
    cubicTo(0f, r - k, r - k, 0f, r, 0f)
    close()
}

@Composable
internal fun overlayPhaseAccent(phase: AgentOverlayPhase): Color = when (phase) {
    AgentOverlayPhase.RUNNING -> Eta.colors.brandForeground
    AgentOverlayPhase.PAUSED -> Eta.colors.warning
    AgentOverlayPhase.FINISHED -> Eta.colors.success
    AgentOverlayPhase.FAILED -> Eta.colors.destructive
}

/**
 * 屏幕圆角半径（像素）。Display 只按圆弧上报一个半径，实际面板是连续曲率的圆角；
 * 光带用同一半径画连续曲线，转角处比圆弧更饱满，贴住屏幕边缘而不是在角上内缩一截。
 */
@Immutable
internal data class ScreenCornerRadii(val topLeft: Float, val topRight: Float, val bottomRight: Float, val bottomLeft: Float) {
    /** 四角在主流机型上一致；取最大值作为连续曲线的转角尺寸，不让任何一角露出直边。 */
    val radius: Float get() = maxOf(topLeft, topRight, bottomRight, bottomLeft)
}

/**
 * 屏幕边缘光窗口：全屏触摸穿透（FLAG_NOT_TOUCHABLE），不压暗页面，不挡操作。
 * 窗口类型 TYPE_ACCESSIBILITY_OVERLAY，截图时被 takeScreenshotOfWindow 过滤，对 Agent 透明。
 * - RUNNING：沿屏幕圆角边缘流动的细光带，外侧一层柔光；告诉用户手机正被接管。
 * - PAUSED：静止的淡色描边，提示任务仍在、控制权暂回用户。
 * - FINISHED / FAILED：不绘制。
 */
@Composable
internal fun AgentOverlayGlow(
    state: AgentOverlayState,
    corners: ScreenCornerRadii,
    virtualDisplay: VirtualDisplaySnapshot = VirtualDisplaySnapshot.Inactive,
) {
    if (virtualDisplay.materializingToMain) {
        VirtualDisplayMaterializeOverlay(snapshot = virtualDisplay, corners = corners)
        return
    }
    // 后台虚拟屏激活时，物理屏幕属于用户，不绘制四边流光。
    if (virtualDisplay.active) return
    val phase = state.phase
    if (phase != AgentOverlayPhase.RUNNING && phase != AgentOverlayPhase.PAUSED) return
    val running = phase == AgentOverlayPhase.RUNNING
    val pausedAccent = overlayPhaseAccent(AgentOverlayPhase.PAUSED)
    val edgeLightColors = rememberEdgeLightColors()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val reveal by animateFloatAsState(if (shown) 1f else 0f, tween(420), label = "edge_reveal")

    // 旋转是常驻帧时钟：用 State 而不是 .value，只在 drawBehind 里读——写进组合会让整块
    // 边缘光每帧重组一次，而 running 期间这段动画一直在跑。
    val edgeRotation: State<Float>? = if (running) {
        val transition = rememberInfiniteTransition(label = "edge_light")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
            label = "edge_rotation",
        )
    } else null

    Box(
        modifier = Modifier.fillMaxSize().drawBehind {
            val density = this.density
            val inset = 1.5f * density
            val rotation = edgeRotation?.value ?: 0f
            // 光带沿屏幕轮廓的连续曲线走：路径向内收 inset，转角同步减小，保证与屏幕边缘等距。
            val edge = Path().apply {
                addSquircleRect(
                    width = size.width - inset * 2,
                    height = size.height - inset * 2,
                    cornerRadius = (corners.radius - inset).coerceAtLeast(0f),
                )
                translate(Offset(inset, inset))
            }.asAndroidPath()
            drawIntoCanvas { canvas ->
                if (!running) {
                    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 3f * density
                        color = pausedAccent.copy(alpha = 0.55f * reveal).toArgb()
                    }
                    canvas.nativeCanvas.drawPath(edge, paint)
                    return@drawIntoCanvas
                }
                val shader = android.graphics.SweepGradient(
                    size.width / 2f, size.height / 2f, edgeLightColors, null,
                ).apply {
                    setLocalMatrix(android.graphics.Matrix().apply { setRotate(rotation, size.width / 2f, size.height / 2f) })
                }
                // 外层柔光与内层亮线共用同一个旋转渐变，光带看起来是一体流动的。
                val halo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 14f * density
                    maskFilter = android.graphics.BlurMaskFilter(12f * density, android.graphics.BlurMaskFilter.Blur.NORMAL)
                    this.shader = shader
                    alpha = (0.55f * reveal * 255).toInt()
                }
                val line = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 3f * density
                    this.shader = shader
                    alpha = (0.95f * reveal * 255).toInt()
                }
                canvas.nativeCanvas.drawPath(edge, halo)
                canvas.nativeCanvas.drawPath(edge, line)
            }
        }
    )
}

@Composable
internal fun OverlaySupplementInput(
    state: TextFieldState,
    onCancel: () -> Unit,
    onSend: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val textColor = Eta.colors.foreground
    val fieldBg = Eta.colors.muted

    LaunchedEffect(Unit) {
        delay(180)
        focusRequester.requestFocus()
        keyboard?.show()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.s + EtaSpacing.xs),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SupplementInputMinHeight, max = SupplementInputMaxHeight)
                .clip(RoundedCornerShape(SupplementInputCorner))
                .background(fieldBg)
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
            contentAlignment = Alignment.TopStart,
        ) {
            if (state.text.isBlank()) {
                EtaText(
                    text = stringResource(R.string.overlay_supplement_hint),
                    color = textColor.copy(alpha = 0.45f),
                    fontSize = SupplementTextSize,
                    lineHeight = SupplementTextLineHeight,
                )
            }
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                textStyle = TextStyle(
                    color = textColor,
                    fontSize = SupplementTextSize,
                    lineHeight = SupplementTextLineHeight,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                cursorBrush = SolidColor(Eta.colors.brandCompound),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaTextButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            EtaTextButton(
                text = stringResource(R.string.overlay_send),
                onClick = onSend,
                enabled = state.text.isNotBlank(),
            )
        }
    }
}

/**
 * 任务结束后的结果卡片：底部浮起的圆角面板，顶部抓手提示可下滑关闭。
 * 关闭途径：无交互自动收起、下滑、系统返回（由 Service 注册）、底部"完成"按钮；
 * 次要操作"复制"放在同一行，正文可滚动，过长时底部渐隐提示还有内容。
 */
@Composable
internal fun AgentResultCard(
    state: AgentOverlayState,
    onClose: () -> Unit,
    onOpenEta: () -> Unit,
    hasVirtualDisplayApp: Boolean = false,
    onOpenVirtualApp: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val scope = rememberCoroutineScope()
    fun close() {
        if (!visible) return
        visible = false
        // 等退场动画结束再移除窗口，避免卡片被瞬间抽走。
        scope.launch {
            delay(ResultCardExitMs.toLong())
            onClose()
        }
    }

    val isFailed = state.phase == AgentOverlayPhase.FAILED
    val accent = overlayPhaseAccent(state.phase)
    val statusLabel = stringResource(
        if (isFailed) R.string.overlay_substatus_failed else R.string.overlay_substatus_finished,
    )
    val content = state.detailText.ifBlank { state.status.localizedText() }
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var touching by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    val interacting = touching || scroll.isScrollInProgress || dragOffset > 0f
    LaunchedEffect(visible, interacting, interactionTick) {
        if (!visible || interacting) return@LaunchedEffect
        delay(ResultCardAutoDismissMs)
        close()
    }
    val settledOffset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "result_drag",
    )
    val dismissThreshold = with(density) { ResultCardDismissThreshold.toPx() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(start = EtaSpacing.s, end = EtaSpacing.s, bottom = EtaSpacing.s),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(durationMillis = 260, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) { it } +
                fadeIn(tween(200)),
            exit = slideOutVertically(tween(ResultCardExitMs)) { it } + fadeOut(tween(ResultCardExitMs)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val cardShape = EtaShapes.xlarge
            val cardBg = Eta.colors.popover
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = ResultCardMaxHeight)
                    .graphicsLayer { translationY = settledOffset }
                    .shadow(
                        elevation = EtaDimens.dialogShadow,
                        shape = cardShape,
                        ambientColor = Color.Black.copy(alpha = 0.18f),
                    )
                    .clip(cardShape)
                    .background(cardBg, cardShape)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touching = true
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                            } while (event.changes.any { it.pressed })
                            touching = false
                            interactionTick++
                        }
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (dragOffset > dismissThreshold) close() else dragOffset = 0f },
                            onDragCancel = { dragOffset = 0f },
                        ) { change, amount ->
                            change.consume()
                            // 只允许向下拖；向上带阻尼，避免卡片被拖离底边。
                            dragOffset = (dragOffset + amount).coerceAtLeast(0f)
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = EtaSpacing.s)
                        .align(Alignment.CenterHorizontally)
                        .size(width = ResultCardHandleWidth, height = ResultCardHandleHeight)
                        .clip(CircleShape)
                        .background(Eta.colors.mutedForeground.copy(alpha = 0.3f)),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = EtaSpacing.xl, end = EtaSpacing.xl, top = EtaSpacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(StatusBadgeSize)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaIcon(
                            icon = if (isFailed) Icons.Rounded.Close else Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(StatusBadgeIconSize),
                            tint = accent,
                        )
                    }
                    Spacer(Modifier.width(EtaSpacing.s))
                    EtaText(
                        text = statusLabel,
                        color = Eta.colors.foreground,
                        fontSize = ResultCardStatusSize,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Box(modifier = Modifier.weight(1f, fill = false)) {
                    StaticMarkdown(
                        content = content,
                        tone = MarkdownTone.Answer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(scroll)
                            .padding(start = EtaSpacing.xl, end = EtaSpacing.xl, top = EtaSpacing.s, bottom = EtaSpacing.m),
                    )
                    if (scroll.canScrollForward) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(ResultCardFadeHeight)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, cardBg),
                                    ),
                                ),
                        )
                    }
                }

                ResultCardActions(
                    content = content,
                    onOpenEta = onOpenEta,
                    onDone = ::close,
                    hasVirtualDisplayApp = hasVirtualDisplayApp,
                    onOpenVirtualApp = onOpenVirtualApp,
                )
            }
        }
    }
}

@Composable
private fun ResultCardActions(
    content: String,
    onOpenEta: () -> Unit,
    onDone: () -> Unit,
    hasVirtualDisplayApp: Boolean = false,
    onOpenVirtualApp: (() -> Unit)? = null,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val copyInteraction = remember { MutableInteractionSource() }
    val copyPressed by copyInteraction.collectIsPressedAsState()
    val copyScale = rememberEtaPressScale(copyPressed)
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = EtaSpacing.l, end = EtaSpacing.l, top = EtaSpacing.xs, bottom = EtaSpacing.m),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s + EtaSpacing.xs),
    ) {
        // 复制是图标按钮，热区与两个文字按钮对齐到 48dp；缩放只作用在内层视觉上。
        Box(
            modifier = Modifier
                .size(EtaDimens.touchTarget)
                .clickable(
                    interactionSource = copyInteraction,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        clipboard.setText(AnnotatedString(content))
                        copied = true
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(ResultCardCopyButtonSize)
                    .graphicsLayer {
                        scaleX = copyScale
                        scaleY = copyScale
                    }
                    .clip(CircleShape)
                    .background(Eta.colors.secondary),
                contentAlignment = Alignment.Center,
            ) {
                EtaIcon(
                    icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(if (copied) R.string.copy_copied else R.string.ui_copy_4edd1d),
                    modifier = Modifier.size(ResultCardCopyIconSize),
                    tint = Eta.colors.mutedForeground,
                )
            }
        }
        val doneText = stringResource(R.string.overlay_result_done)
        val primaryText = if (hasVirtualDisplayApp && onOpenVirtualApp != null) {
            stringResource(R.string.overlay_result_open_virtual_app)
        } else {
            stringResource(R.string.overlay_result_open_eta)
        }
        val onPrimary = if (hasVirtualDisplayApp && onOpenVirtualApp != null) onOpenVirtualApp else onOpenEta
        EtaButton(
            text = doneText,
            onClick = onDone,
            variant = EtaButtonVariant.Ghost,
            modifier = Modifier.weight(1f),
        )
        EtaButton(
            text = primaryText,
            onClick = onPrimary,
            variant = EtaButtonVariant.Primary,
            modifier = Modifier.weight(1f),
        )
    }
}

private const val ResultCardExitMs = 200
private const val ResultCardAutoDismissMs = 8_000L
private val ResultCardMaxHeight = 420.dp
private val ResultCardHandleWidth = 36.dp
private val ResultCardHandleHeight = 4.dp
private val ResultCardDismissThreshold = 96.dp
private val ResultCardFadeHeight = 28.dp
private val ResultCardCopyButtonSize = 44.dp
private val ResultCardCopyIconSize = 18.dp
private val StatusBadgeSize = 20.dp
private val StatusBadgeIconSize = 13.dp
private val SupplementInputMinHeight = 44.dp
private val SupplementInputMaxHeight = 112.dp
private val SupplementInputCorner = 14.dp
private val SupplementTextSize = 14.sp
private val SupplementTextLineHeight = 18.sp
private val ResultCardStatusSize = 15.sp
