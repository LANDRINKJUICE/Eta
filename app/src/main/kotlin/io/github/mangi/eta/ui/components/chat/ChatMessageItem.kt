package io.github.mangi.eta.ui.components.chat
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaRichTooltip
import io.github.mangi.eta.ui.design.components.EtaTooltipBox
import io.github.mangi.eta.ui.design.components.rememberEtaTooltipState
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.etaSubtleSurface
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.design.components.etaMotionMs

import android.graphics.BitmapFactory
import kotlin.math.roundToInt
import android.graphics.ImageDecoder
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.ImageGenToolCatalog
import io.github.mangi.eta.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.eta.agent.overlay.toolDisplayName
import io.github.mangi.eta.ui.markdown.EditorialLineHeightStyle
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.StaticMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdown
import io.github.mangi.eta.ui.markdown.StreamingMarkdownState
import io.github.mangi.eta.ui.markdown.THINKING_LINE_HEIGHT_SP
import io.github.mangi.eta.ui.model.AgentChatMessageUi
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.RunTraceMessageUi
import io.github.mangi.eta.ui.model.SuggestionChipsMessageUi
import io.github.mangi.eta.ui.model.SystemNoticeCode
import io.github.mangi.eta.ui.model.SystemNoticeMessageUi
import io.github.mangi.eta.ui.model.ThinkingMessageUi
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolSummaryMessageUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.components.SpeechReadAloudButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import io.github.mangi.eta.ui.components.ChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.iconForTool
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private val chatImageBitmapCache = object : LruCache<String, ImageBitmap>(
    ((Runtime.getRuntime().maxMemory() / 8).coerceIn(48L * 1024 * 1024, 160L * 1024 * 1024)).toInt(),
) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        (value.width * value.height * 4).coerceAtLeast(1)
}

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? =
    rememberChatImageBitmap(source = dataUrl, maxDimensionPx = 1600)

/**
 * 统一聊天图片解码器：
 * - `data:image/...;base64,...` 同步命中/写入 LRU 缓存，保持现有用户预览图零首帧闪烁；
 * - 本地原图文件（含 AI 生图 1K~4K 高清图）在 IO 线程按 [maxDimensionPx] 采样解码，避免主线程卡顿与 OOM。
 */
@Composable
internal fun rememberChatImageBitmap(
    source: String,
    maxDimensionPx: Int = 1600,
): ImageBitmap? {
    val cacheKey = remember(source, maxDimensionPx) { "$maxDimensionPx|$source" }
    val cached = remember(cacheKey) {
        chatImageBitmapCache.get(cacheKey)
            ?: if (source.startsWith("data:", ignoreCase = true)) {
                decodeDataUrlBitmap(source)?.also { chatImageBitmapCache.put(cacheKey, it) }
            } else {
                null
            }
    }
    var asyncBitmap by remember(cacheKey) { mutableStateOf(cached) }
    LaunchedEffect(cacheKey) {
        if (asyncBitmap != null || source.isBlank() || source.startsWith("data:", ignoreCase = true)) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            decodeLocalFileBitmap(source, maxDimensionPx)?.also {
                val cost = System.currentTimeMillis() - startedAt
                if (cost >= 120) {
                    io.github.mangi.eta.core.AndroidAgentLogger.warnThrottled("chat_image_decode_slow") {
                        "图片解码偏慢 ${cost}ms（目标 ${maxDimensionPx}px）：${source.take(120)}"
                    }
                }
            }
        }
        if (decoded != null) {
            chatImageBitmapCache.put(cacheKey, decoded)
            asyncBitmap = decoded
        }
    }
    return asyncBitmap
}

internal fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun decodeLocalFileBitmap(source: String, maxDimensionPx: Int): ImageBitmap? {
    val file = File(source.removePrefix("file://").trim())
    if (!file.isFile) return null
    val limit = maxDimensionPx.coerceAtLeast(256)
    // ImageDecoder 一次解到目标尺寸（硬件加速、双线性缩放），比 BitmapFactory 的
    // inSampleSize（2 的幂，常把整张 1200² 全解出来）省一半以上内存和时间。
    return runCatching { decodeWithImageDecoder(file, limit) }
        .recoverCatching { decodeWithBitmapFactory(file, limit) }
        .getOrNull()
}

private fun decodeWithImageDecoder(file: File, limit: Int): ImageBitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        val w = info.size.width
        val h = info.size.height
        val longest = maxOf(w, h)
        if (longest > limit) {
            val scale = limit.toFloat() / longest
            decoder.setTargetSize(
                (w * scale).roundToInt().coerceAtLeast(1),
                (h * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }.asImageBitmap()

private fun decodeWithBitmapFactory(file: File, limit: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while ((w / sample) > limit || (h / sample) > limit) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )?.asImageBitmap()
}

/**
 * 等待首个文本片段时的轻量反馈。
 */
@Composable
fun AITypingIndicator(modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "dots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val delay = index * EtaMotion.fast
            // 动画值只在绘制阶段读取：写进组合会让这三个点每帧重组一次。
            val dotAlpha = infiniteTransition.animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = etaMotionMs(EtaMotion.progressMs),
                        delayMillis = delay,
                        easing = EtaMotion.ease,
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "alpha"
            )
            Box(
                modifier = Modifier
                    .size(EtaSpacing.xxs * 3)
                    .graphicsLayer { alpha = dotAlpha.value }
                    .background(Eta.colors.mutedForeground, CircleShape)
            )
        }
    }
}

/**
 * 只有正在执行的状态才持有无限动画。历史思考和工具条目保持静态，避免长会话里
 * 每个已完成节点都持续产生帧时钟与状态更新。
 * 返回 State 而不是 Float：调用方在 graphicsLayer 里读值，帧间只失效绘制，不触发重组。
 */
@Composable
internal fun rememberActivePulse(
    active: Boolean,
    label: String,
): State<Float>? {
    if (!active) return null
    val transition = rememberInfiniteTransition(label = label)
    return transition.animateFloat(
        initialValue = 0.58f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(etaMotionMs(EtaMotion.progressMs), easing = EtaMotion.ease),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "${label}_alpha",
    )
}

@Composable
internal fun ChatMessageItem(
    message: AgentChatMessageUi,
    onSuggestionClick: (String) -> Unit,
    onRunTraceClick: () -> Unit,
    onOpenBrowser: () -> Unit,
    showBrowserShortcut: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState? = null,
    showCopyAction: Boolean = true,
    showMessageActions: Boolean = false,
    showBranchAction: Boolean = false,
    messageActionsEnabled: Boolean = true,
    isEditing: Boolean = false,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    onBranchMessage: (String) -> Unit = {},
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    onEditGeneratedImage: ((String) -> Unit)? = null,
) {
    when (message) {
        is UserMessageUi -> UserMessageBubble(
            message = message,
            assistantOverlay = assistantOverlay,
            actionsEnabled = messageActionsEnabled,
            isEditing = isEditing,
            onEdit = { onEditMessage(message.id) },
            onDelete = { onDeleteMessage(message.id) },
            modifier = modifier,
        )
        is AgentMessageUi -> AgentMessageBlock(
            message = message,
            allowSpeech = true,
            assistantOverlay = assistantOverlay,
            retainedStreamingState = retainedStreamingState,
            showCopyAction = showCopyAction,
            showMessageActions = showMessageActions,
            showBranchAction = showBranchAction,
            onBranch = { onBranchMessage(message.id) },
            messageActionsEnabled = messageActionsEnabled,
            onDelete = { onDeleteMessage(message.id) },
            onRegenerate = { onRegenerateMessage(message.id) },
            onEdit = { onEditMessage(message.id) },
            onSelectCandidate = { onSelectReplyCandidate(message.id, it) },
            modifier = modifier,
        )
        is SystemNoticeMessageUi -> if (message.code == SystemNoticeCode.ContextCompaction) {
            ContextCompactionMarker(message = message, modifier = modifier)
        } else {
            AgentMessageBlock(
                message = AgentMessageUi(
                    id = message.id,
                    content = buildString {
                        append(
                            stringResource(
                                when (message.code) {
                                    SystemNoticeCode.Stopped -> R.string.system_notice_stopped
                                    SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
                                    SystemNoticeCode.ContextCompaction -> R.string.context_compaction
                                    SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
                                    SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
                                    SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
                                },
                            ),
                        )
                        message.detail?.takeIf(String::isNotBlank)?.let { detail ->
                            append("\n\n")
                            append(detail)
                        }
                    },
                    renderMarkdown = false,
                ),
                assistantOverlay = false,
                retainedStreamingState = null,
                showCopyAction = showCopyAction,
                showMessageActions = showMessageActions,
                messageActionsEnabled = messageActionsEnabled,
                onDelete = { onDeleteMessage(message.id) },
                onRegenerate = { onRegenerateMessage(message.id) },
                modifier = modifier,
            )
        }
        is ThinkingMessageUi -> ThinkingRow(
            message = message,
            retainedStreamingState = retainedStreamingState,
            modifier = modifier,
            compact = compact,
        )
        is RunTraceMessageUi -> RunTraceRow(message = message, onClick = onRunTraceClick, modifier = modifier)
        is ToolActivityMessageUi -> if (message.toolName == ImageGenToolCatalog.TOOL_NAME) {
            GeneratedImageMessageCard(
                message = message,
                assistantOverlay = assistantOverlay,
                onEditImage = onEditGeneratedImage,
                modifier = modifier,
            )
        } else if (message.isSiteCard()) {
            SiteCardMessageCard(message = message, modifier = modifier)
        } else {
            ToolActivityInline(
                message = message,
                onOpenBrowser = onOpenBrowser,
                showBrowserShortcut = showBrowserShortcut,
                modifier = modifier,
                compact = compact,
            )
        }
        is ToolSummaryMessageUi -> ToolSummaryInline(message = message, modifier = modifier, compact = compact)
        is SuggestionChipsMessageUi -> SuggestionChipsRow(message = message, onSuggestionClick = onSuggestionClick, modifier = modifier)
    }
}

// ── 用户消息：轻盈美观气泡 ──────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessageBubble(
    message: UserMessageUi,
    assistantOverlay: Boolean,
    actionsEnabled: Boolean,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val tooltipState = rememberEtaTooltipState(isPersistent = true)
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(actionsEnabled) {
        if (!actionsEnabled) {
            tooltipState.dismiss()
        }
    }
    LaunchedEffect(tooltipState) {
        snapshotFlow { tooltipState.isVisible }.collect { visible ->
            if (visible) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val visiblePrompt = remember(message.content) {
        AgentFileReferencePromptCodec.parse(message.content)
    }
    // 浮层气泡在浅色下 card 与 background 同为白、又没描边，气泡会直接消失；统一用 muted。
    val overlayBubbleColor = Eta.colors.muted
    val imagePreviewer = LocalChatImagePreviewer.current
    val hasTextBubble = visiblePrompt.references.isNotEmpty() || visiblePrompt.request.isNotBlank()
    val canCopy = message.content.isNotBlank()
    val bubbleContent: @Composable () -> Unit = {
        if (visiblePrompt.references.isNotEmpty()) {
            SentFileReferenceFlow(
                references = visiblePrompt.references,
                modifier = Modifier.padding(
                    bottom = if (visiblePrompt.request.isNotBlank()) EtaSpacing.xxs * 4 else EtaDimens.zero,
                ),
            )
        }
        if (visiblePrompt.request.isNotBlank()) {
            SelectionContainer {
                EtaText(
                    text = visiblePrompt.request,
                    style = Eta.typography.body1.copy(
                        lineHeight = Eta.typography.body2.lineHeight,
                        lineHeightStyle = EditorialLineHeightStyle,
                    ),
                    color = Eta.colors.foreground,
                )
            }
        }
        if (message.isEdited) {
            EtaText(
                text = stringResource(R.string.ui_edited_c36776),
                style = Eta.typography.body2,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(top = EtaSpacing.xxs * 2),
            )
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (assistantOverlay) EtaSpacing.xxs * 8 else EtaSpacing.xxs * 10,
                end = if (assistantOverlay) EtaSpacing.xxs * 8 else EtaSpacing.xxs * 10,
                top = if (assistantOverlay) EtaSpacing.xxs * 2 else EtaSpacing.xxs * 8,
                bottom = if (assistantOverlay) EtaSpacing.xxs * 2 else EtaSpacing.xxs * 3,
            ),
        horizontalArrangement = Arrangement.End,
    ) {
        EtaTooltipBox(
            state = tooltipState,
            tooltip = {
                EtaRichTooltip(insideMargin = PaddingValues(horizontal = EtaSpacing.xxs * 4, vertical = EtaSpacing.xxs * 3)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 1)) {
                        if (canCopy) {
                            MessageTooltipAction(
                                icon = Icons.Rounded.ContentCopy,
                                label = stringResource(R.string.ui_copy_4edd1d),
                                onClick = {
                                    @Suppress("DEPRECATION")
                                    clipboardManager.setText(AnnotatedString(message.content))
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    tooltipState.dismiss()
                                },
                            )
                        }
                        MessageTooltipAction(
                            icon = Icons.Rounded.Edit,
                            label = stringResource(R.string.ui_edit_a7f814),
                            onClick = {
                                tooltipState.dismiss()
                                onEdit()
                            },
                        )
                        MessageTooltipAction(
                            icon = Icons.Rounded.Delete,
                            label = stringResource(R.string.ui_delete_3755f5),
                            onClick = {
                                tooltipState.dismiss()
                                onDelete()
                            },
                        )
                    }
                }
            },
            focusable = true,
            enableUserInput = actionsEnabled,
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
            ) {
                if (message.images.isNotEmpty()) {
                    UserMessageImages(
                        messageId = message.id,
                        images = message.images,
                        assistantOverlay = assistantOverlay,
                        highlightBorder = isEditing && !hasTextBubble,
                        highlightColor = Eta.colors.brandForeground,
                        previewer = imagePreviewer.takeUnless { assistantOverlay },
                    )
                }
                if (hasTextBubble) {
                    val bubbleShape = if (assistantOverlay) OverlayUserBubbleShape else UserBubbleShape
                    Column(
                        modifier = Modifier
                            .widthIn(max = EtaSpacing.xxs * 158)
                            .clip(bubbleShape)
                            .background(
                                color = if (assistantOverlay) {
                                    overlayBubbleColor
                                } else {
                                    Eta.colors.muted
                                },
                                shape = bubbleShape,
                            )
                            .then(
                                if (isEditing) {
                                    Modifier.border(
                                        width = EtaDimens.border,
                                        color = Eta.colors.brandForeground,
                                        shape = bubbleShape,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .padding(
                                horizontal = if (assistantOverlay) EtaSpacing.m else EtaSpacing.l,
                                vertical = EtaSpacing.s,
                            ),
                    ) {
                        bubbleContent()
                    }
                } else if (message.isEdited) {
                    EtaText(
                        text = stringResource(R.string.ui_edited_c36776),
                        style = Eta.typography.caption2,
                        color = Eta.colors.mutedForeground,
                    )
                }
            }
        }
    }
}

/** 用户消息气泡：与全站同一套 14dp 圆角 + 右下 4dp 收角。 */
private val UserBubbleShape = EtaShapes.chatBubble

/** 语音浮层里空间更紧，收一档到 10dp，收角保持 4dp。 */
private val OverlayUserBubbleShape = RoundedCornerShape(
    topStart = EtaSpacing.l - EtaSpacing.xs,
    topEnd = EtaSpacing.l - EtaSpacing.xs,
    bottomEnd = EtaSpacing.xs,
    bottomStart = EtaSpacing.l - EtaSpacing.xs,
)

/**
 * 用户消息的图片附件独立于文字气泡右对齐排布，避免单张缩略图撑在宽文字气泡左上角留出大片空白。
 * 单图按原图比例自适应尺寸，多图采用紧凑圆角图组，点击进入全屏预览。
 */
@Composable
private fun UserMessageImages(
    messageId: String,
    images: List<String>,
    assistantOverlay: Boolean,
    highlightBorder: Boolean,
    highlightColor: Color,
    previewer: ChatImagePreviewer?,
) {
    val outlineColor = Eta.colors.divider
    val borderWidth = if (highlightBorder) EtaDimens.border else EtaDimens.hairline
    val borderColor = if (highlightBorder) highlightColor else outlineColor
    val single = images.size == 1
    val cornerRadius = when {
        assistantOverlay -> EtaSpacing.xxs * 5
        single -> EtaSpacing.xxs * 8
        else -> EtaSpacing.xxs * 7
    }
    // 普通 HashMap 只在点击瞬间或飞行绘制时读取，列表滚动更新坐标不触发任何组合状态写入。
    val itemBounds = remember(messageId) { HashMap<Int, Rect>() }

    if (single) {
        val bitmap = rememberDataUrlBitmap(images[0]) ?: return
        val rawRatio = bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f)
        val ratio = rawRatio.coerceIn(0.54f, 1.85f)
        val maxW = when {
            assistantOverlay -> EtaSpacing.xxs * 76
            ratio > 1.15f -> EtaSpacing.xxs * 102
            else -> EtaSpacing.xxs * 88
        }
        val maxH = if (assistantOverlay) EtaSpacing.xxs * 88 else EtaSpacing.xxs * 108
        val (cardW, cardH) = if (maxW / ratio <= maxH) {
            maxW to (maxW / ratio)
        } else {
            (maxH * ratio) to maxH
        }
        UserMessageImageCard(
            bitmap = bitmap,
            width = cardW,
            height = cardH,
            cornerRadius = cornerRadius,
            assistantOverlay = assistantOverlay,
            borderWidth = borderWidth,
            borderColor = borderColor,
            isHiddenInViewer = { previewer?.isPresenting(messageId, 0) == true },
            onBoundsChanged = { itemBounds[0] = it },
            onClick = previewer?.let { viewer ->
                {
                    viewer.open(
                        images = images,
                        initialIndex = 0,
                        groupKey = messageId,
                        sourceBoundsProvider = { itemBounds[it] },
                        sourceCornerRadius = cornerRadius,
                    )
                }
            },
        )
        return
    }

    val twoUp = images.size == 2
    val cardW = when {
        assistantOverlay && twoUp -> EtaSpacing.xxs * 47
        assistantOverlay -> EtaSpacing.xxs * 40
        twoUp -> EtaSpacing.xxs * 59
        else -> EtaSpacing.xxs * 49
    }
    val cardH = when {
        assistantOverlay && twoUp -> EtaSpacing.xxs * 59
        assistantOverlay -> EtaSpacing.xxs * 50
        twoUp -> EtaSpacing.xxs * 74
        else -> EtaSpacing.xxs * 62
    }
    val rowModifier = if (images.size > 2) {
        Modifier
            .widthIn(max = if (assistantOverlay) EtaSpacing.xxs * 124 else EtaSpacing.xxs * 158)
            .horizontalScroll(rememberScrollState())
    } else {
        Modifier
    }
    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
    ) {
        images.forEachIndexed { index, dataUrl ->
            val bitmap = rememberDataUrlBitmap(dataUrl) ?: return@forEachIndexed
            UserMessageImageCard(
                bitmap = bitmap,
                width = cardW,
                height = cardH,
                cornerRadius = cornerRadius,
                assistantOverlay = assistantOverlay,
                borderWidth = borderWidth,
                borderColor = borderColor,
                isHiddenInViewer = { previewer?.isPresenting(messageId, index) == true },
                onBoundsChanged = { itemBounds[index] = it },
                onClick = previewer?.let { viewer ->
                    {
                        viewer.open(
                            images = images,
                            initialIndex = index,
                            groupKey = messageId,
                            sourceBoundsProvider = { itemBounds[it] },
                            sourceCornerRadius = cornerRadius,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun UserMessageImageCard(
    bitmap: ImageBitmap,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    assistantOverlay: Boolean,
    borderWidth: Dp,
    borderColor: Color,
    isHiddenInViewer: () -> Boolean,
    onBoundsChanged: (Rect) -> Unit,
    onClick: (() -> Unit)?,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed, enabled = onClick != null)
    val pressedBg = rememberEtaPressedColor(
        pressed = pressed,
        resting = Eta.colors.muted,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = onClick != null,
    )
    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClick = onClick,
        )
    } else Modifier
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) onBoundsChanged(coords.boundsInWindow())
            }
            .graphicsLayer {
                alpha = if (isHiddenInViewer()) 0f else 1f
            }
            .then(
                if (assistantOverlay) {
                    val shape = RoundedCornerShape(cornerRadius)
                    Modifier
                        .clip(shape)
                        .background(pressedBg, shape)
                        .border(borderWidth, borderColor, shape)
                } else {
                    Modifier.clip(EtaShapes.large).background(color = pressedBg)
                },
            )
            .then(clickModifier),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(
                if (onClick != null) R.string.chat_view_image else R.string.chat_image_attachment,
            ),
            contentScale = ContentScale.Crop,
            // 缩放放在内层视觉节点：外层 clickable 的热区不跟着缩。
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
        )
        if (!assistantOverlay) {
            // 边框置于前景层才能叠在位图之上收边。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                    .border(width = borderWidth, color = borderColor, EtaShapes.large),
            )
        }
    }
}

@Composable
private fun MessageTooltipAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed)
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.accent,
    )
    // 外层 48dp 热区承载点击，内层才缩放：热区不能跟着缩。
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
        Column(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.medium)
                .background(pressedBackground)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs),
        ) {
            EtaIcon(
                icon = icon,
                // 下方文字已经命名该操作，图标不再重复朗读。
                contentDescription = null,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = Eta.colors.foreground,
            )
            EtaText(
                text = label,
                style = Eta.typography.body2,
                color = Eta.colors.foreground,
            )
        }
    }
}

// ── 上下文压缩：时间线中的轻量胶囊标记 ─────────────────────────────────

/**
 * 压缩不是一轮对话结果，而是上下文维护事件；用居中胶囊标记与助手正文区分，
 * 进行中通过图标脉冲反馈，结束后保留压缩前后的 token 信息。
 */
@Composable
private fun ContextCompactionMarker(
    message: SystemNoticeMessageUi,
    modifier: Modifier = Modifier,
) {
    val pulseAlpha = rememberActivePulse(active = message.running, label = "compaction_pulse")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xl, vertical = EtaSpacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(percent = 50))
                .background(Eta.colors.card)
                .border(
                    EtaDimens.hairline,
                    Eta.colors.divider,
                    RoundedCornerShape(percent = 50),
                )
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIcon(
                icon = Icons.Rounded.Compress,
                contentDescription = null,
                modifier = Modifier
                    .size(EtaDimens.iconSmall)
                    .graphicsLayer { alpha = pulseAlpha?.value ?: 1f },
                tint = if (message.running) {
                    Eta.colors.brandForeground
                } else {
                    Eta.colors.mutedForeground
                },
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            EtaText(
                text = message.detail?.takeIf(String::isNotBlank)
                    ?: stringResource(R.string.context_compaction),
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ── Agent 结果 ───────────────────────────────────────────────────────

@Composable
private fun AgentMessageBlock(
    message: AgentMessageUi,
    allowSpeech: Boolean = false,
    assistantOverlay: Boolean = false,
    retainedStreamingState: StreamingMarkdownState?,
    showCopyAction: Boolean,
    showMessageActions: Boolean,
    showBranchAction: Boolean = false,
    onBranch: () -> Unit = {},
    messageActionsEnabled: Boolean,
    onDelete: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit = {},
    onSelectCandidate: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var copied by remember(message.id) { mutableStateOf(false) }
    val keepStreamingMarkdown = remember(message.id) { message.isStreaming }
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    var streamingRevealComplete by remember(message.id) {
        mutableStateOf(!keepStreamingMarkdown)
    }
    // 渲染会话由列表层按 message.id 持有，item 滚出视口被销毁后滑回时复用同一
    // 会话；没有外部持有者时（如嵌套条目）退回组合内 remember，行为与之前一致。
    val localStreamingState = remember(message.id) { StreamingMarkdownState() }
    val streamingState = if (keepStreamingMarkdown) {
        retainedStreamingState ?: localStreamingState
    } else {
        null
    }
    val completedDocument = (streamingState ?: retainedStreamingState)
        ?.snapshot?.completedDocumentFor(message.content)
    val revealComplete = streamingRevealComplete && !message.isStreaming &&
        (streamingState == null || completedDocument != null)
    LaunchedEffect(retainedStreamingState, revealComplete, message.content) {
        retainedStreamingState?.revealedContent = message.content.takeIf { revealComplete }
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_400)
            copied = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (assistantOverlay) EtaSpacing.xxs * 8 else EtaSpacing.xxs * 10,
                end = if (assistantOverlay) EtaSpacing.xxs * 8 else EtaSpacing.xxs * 10,
                top = EtaSpacing.xxs * 2,
                bottom = EtaSpacing.xxs * 3,
            ),
    ) {
        when {
            message.content.isBlank() && message.isStreaming -> {
                AITypingIndicator(
                    modifier = Modifier.padding(top = EtaSpacing.xxs * 2)
                )
            }
            streamingState != null && !revealComplete -> {
                StreamingMarkdown(
                    state = streamingState,
                    content = message.content,
                    isStreaming = message.isStreaming,
                    tone = MarkdownTone.Answer,
                    onRevealCompleteChange = { streamingRevealComplete = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            message.renderMarkdown -> {
                SelectionContainer {
                    StaticMarkdown(
                        content = message.content,
                        tone = MarkdownTone.Answer,
                        parsed = completedDocument,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            message.content.isNotBlank() -> {
                SelectionContainer {
                    EtaText(
                        text = message.content,
                        style = Eta.typography.body1.copy(
                            lineHeight = Eta.typography.title3.fontSize,
                            lineHeightStyle = EditorialLineHeightStyle,
                        ),
                        color = Eta.colors.foreground,
                    )
                }
            }
        }

        message.searchSuggestionsHtml.forEach { html ->
            SearchSuggestionsView(html = html, modifier = Modifier.padding(top = EtaSpacing.xxs * 4))
        }

        // 回答显现完成后才出现操作行；淡入展开避免贴底滚动时整页突然跳动一行高度。
        AnimatedVisibility(
            visible = showCopyAction &&
                !message.isStreaming &&
                message.content.isNotBlank() &&
                revealComplete,
            enter = fadeIn(tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut)) +
                expandVertically(
                    tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut),
                    expandFrom = Alignment.Top,
                ),
            exit = fadeOut(tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeIn)) +
                shrinkVertically(
                    tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeIn),
                    shrinkTowards = Alignment.Top,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // 抵消首个按钮的内部水平留白，使图标与上方正文及工作过程图标共用左侧中心线。
                    .offset(x = -AnswerActionCenterOffset)
                    .padding(top = EtaSpacing.xxs * 2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 1),
            ) {
                AnswerActionButton(
                    icon = if (copied) ChatActionIcons.Check else ChatActionIcons.Copy,
                    contentDescription = stringResource(
                        if (copied) R.string.copy_copied else R.string.copy_answer,
                    ),
                    onClick = {
                        @Suppress("DEPRECATION")
                        clipboardManager.setText(AnnotatedString(message.content))
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        copied = true
                    },
                    tint = if (copied) Eta.colors.brandForeground else null,
                )
                if (allowSpeech) SpeechReadAloudButton(message.id, message.content)
                if (showMessageActions) {
                    if (message.characterEditable) {
                        EtaTooltipBox(
                            text = stringResource(R.string.chat_edit_character_reply),
                            enabled = messageActionsEnabled,
                        ) {
                            AnswerActionButton(
                                icon = ChatActionIcons.Edit,
                                contentDescription = stringResource(R.string.chat_edit_character_reply),
                                onClick = onEdit,
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    EtaTooltipBox(text = stringResource(R.string.ui_regenerate_2e1905), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = ChatActionIcons.Refresh,
                            contentDescription = stringResource(R.string.ui_regenerate_reply_84a7d9),
                            onClick = onRegenerate,
                            enabled = messageActionsEnabled,
                        )
                    }
                    EtaTooltipBox(text = stringResource(R.string.ui_delete_3755f5), enabled = messageActionsEnabled) {
                        AnswerActionButton(
                            icon = ChatActionIcons.Trash,
                            contentDescription = stringResource(R.string.ui_delete_this_conversation_3f351b),
                            onClick = onDelete,
                            enabled = messageActionsEnabled,
                        )
                    }
                    if (showBranchAction) {
                        EtaTooltipBox(text = stringResource(R.string.conversation_branch)) {
                            AnswerActionButton(
                                icon = ChatActionIcons.Branch,
                                contentDescription = stringResource(R.string.conversation_branch),
                                onClick = onBranch,
                                enabled = messageActionsEnabled,
                            )
                        }
                    }
                    if (!assistantOverlay && message.usage != null && message.usage.hasPerformanceStats) {
                        TurnStatsPill(
                            usage = message.usage,
                            modifier = Modifier.padding(start = EtaSpacing.xxs * 2),
                        )
                    }
                    if (message.characterEditable && message.candidateCount > 1) {
                        Spacer(Modifier.weight(1f))
                        CandidateSwitcher(
                            selected = message.selectedCandidate,
                            count = message.candidateCount,
                            enabled = messageActionsEnabled,
                            onSelect = onSelectCandidate,
                        )
                    }
                }
            }
        }
    }
}

/** 回答操作按钮用 48dp 热区承载 16dp 图标；行整体左移对齐正文左边缘。 */
internal val AnswerActionSize = EtaDimens.touchTarget
private val AnswerActionCenterOffset = EtaSpacing.xxs * 3

/** 回答下方的轻量操作：图标显式着色，因此禁用态需要自己换成禁用色，否则看起来仍可点。 */
@Composable
internal fun AnswerActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val focused by interactionSource.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed, enabled)
    // 按压底色走 150ms 过渡，和按钮/列表项同一节奏。
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.accent,
        enabled = enabled,
    )
    Box(
        modifier = Modifier
            .size(AnswerActionSize)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(AnswerActionSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.medium)
                .background(pressedBackground)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium)),
            contentAlignment = Alignment.Center,
        ) {
            EtaIcon(
                icon = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = when {
                    !enabled -> Eta.colors.disabled
                    tint != null -> tint
                    else -> Eta.colors.mutedForeground.copy(alpha = 0.72f)
                },
            )
        }
    }
}

@Composable
private fun CandidateSwitcher(
    selected: Int,
    count: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(Eta.colors.muted)
            .padding(horizontal = EtaSpacing.xxs * 1),
    ) {
        AnswerActionButton(
            icon = Icons.Rounded.ChevronLeft,
            contentDescription = stringResource(R.string.chat_previous_candidate),
            onClick = { onSelect(selected - 1) },
            enabled = enabled && selected > 0,
            tint = Eta.colors.mutedForeground,
        )
        EtaText(
            text = "${selected + 1}/$count",
            style = Eta.typography.caption1,
            color = Eta.colors.mutedForeground,
            modifier = Modifier.widthIn(min = EtaSpacing.xxs * 14),
        )
        AnswerActionButton(
            icon = Icons.Rounded.ChevronRight,
            contentDescription = stringResource(R.string.chat_next_candidate),
            onClick = { onSelect(selected + 1) },
            enabled = enabled && selected < count - 1,
            tint = Eta.colors.mutedForeground,
        )
    }
}

// ── 思考过程 ─────────────────────────────────────────────────────────

@Composable
internal fun ThinkingRow(
    message: ThinkingMessageUi,
    retainedStreamingState: StreamingMarkdownState?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    DisposableEffect(retainedStreamingState) {
        retainedStreamingState?.attachContent()
        onDispose { retainedStreamingState?.detachContent() }
    }
    // null 表示跟随思考生命周期；用户点过之后只认手动选择。
    var manualExpanded by rememberSaveable(message.id) { mutableStateOf<Boolean?>(null) }
    val onExpandItem = LocalOnChatItemExpand.current
    // remember 必须无条件调用：条件分支里 remember 会让 slot table 与调用位置错位。
    val localStreamingState = remember(message.id) { StreamingMarkdownState() }
    val streamingState = retainedStreamingState ?: if (message.isStreaming) {
        localStreamingState
    } else {
        null
    }
    val completedDocument = streamingState?.snapshot?.completedDocumentFor(message.content)
    // 展开态必须在组合期同步推导：若经 LaunchedEffect 晚一帧收起，思考结束的那一帧尾部窗口
    // 已解除而正文仍展开，会以全文高度闪现一帧，再从该高度执行收起动画。
    val expanded = manualExpanded ?: message.isStreaming
    // 自动模式下高度上限覆盖到收起动画结束，退出过程不会先撑开再收拢。
    val tailWindow = manualExpanded == null

    val pulseAlpha = rememberActivePulse(
        active = message.isStreaming,
        label = "thinking_pulse",
    )

    // compact 模式渲染在工作过程时间线内，节点徽章已承担图标，这里只保留文字与展开控制。
    val containerModifier = if (compact) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xl, vertical = EtaSpacing.xxs)
            .etaSubtleSurface(EtaShapes.large)
    }

    val headerInteraction = remember { MutableInteractionSource() }
    val headerPressed by headerInteraction.collectIsPressedAsState()
    val headerFocused by headerInteraction.collectIsFocusedAsState()
    val headerScale = rememberEtaPressScale(headerPressed)
    val headerBackground = rememberEtaPressedColor(
        pressed = headerPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )

    Column(modifier = containerModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EtaDimens.touchTarget)
                .clip(EtaShapes.large)
                .clickable(
                    interactionSource = headerInteraction,
                    indication = null,
                    role = Role.Button,
                ) {
                    // 尾部窗口下点击视为要看全文，保持展开并放开高度限制。
                    val expanding = (tailWindow && expanded) || !expanded
                    if (expanding) onExpandItem()
                    manualExpanded = expanding
                }
                .graphicsLayer { scaleX = headerScale; scaleY = headerScale }
                .background(headerBackground)
                .then(Modifier.etaFocusRing(headerFocused, EtaShapes.medium))
                .then(
                    if (compact) {
                        Modifier.heightIn(min = WorkRowHeight)
                    } else {
                        Modifier.padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s)
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) {
                EtaIcon(
                    icon = Icons.Rounded.Lightbulb,
                    contentDescription = null,
                    modifier = Modifier
                        .size(EtaDimens.iconSmall)
                        .graphicsLayer { alpha = pulseAlpha?.value ?: 1f },
                    tint = if (message.isStreaming) {
                        Eta.colors.brandForeground
                    } else {
                        Eta.colors.mutedForeground
                    },
                )
                Spacer(modifier = Modifier.width(EtaSpacing.s))
            }
            ShimmerText(
                active = message.isStreaming,
                text = if (message.isStreaming) {
                    stringResource(R.string.reasoning_in_progress)
                } else {
                    message.elapsedSeconds?.takeIf { it > 0 }?.let { seconds ->
                        pluralStringResource(
                            R.plurals.reasoning_completed_seconds,
                            seconds,
                            seconds,
                        )
                    } ?: stringResource(R.string.reasoning_completed)
                },
                style = Eta.typography.body1,
                color = if (message.isStreaming) {
                    Eta.colors.foreground
                } else {
                    val dark = Eta.colors.card.luminance() < 0.5f
                    Eta.colors.foreground.copy(
                        alpha = if (dark) EtaAlpha.textSecondary else EtaAlpha.textTertiary,
                    )
                },
                modifier = Modifier.weight(1f, fill = !compact),
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.reasoning_collapse else R.string.reasoning_expand,
                ),
                modifier = Modifier.padding(start = EtaSpacing.xs, end = if (compact) EtaSpacing.xs else EtaDimens.zero),
            )
        }

        AnimatedVisibility(
            visible = expanded && message.content.isNotBlank(),
            enter = ThinkingExpandEnter(),
            exit = ThinkingCollapseExit(),
        ) {
            Column {
                if (!compact) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaSpacing.m)
                            .height(EtaDimens.hairline)
                            .background(Eta.colors.divider),
                    )
                }
                val contentModifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (compact) EtaDimens.zero else EtaSpacing.m,
                        end = if (compact) EtaSpacing.xs else EtaSpacing.m,
                        top = if (compact) EtaSpacing.xxs * 3 / 2 else EtaSpacing.xxs * 4,
                        bottom = if (compact) EtaSpacing.xxs * 5 else EtaSpacing.xxs * 6,
                    )
                if (streamingState != null && (message.isStreaming || completedDocument == null)) {
                    ThinkingTailWindow(
                        enabled = tailWindow,
                        modifier = contentModifier,
                    ) {
                        StreamingMarkdown(
                            state = streamingState,
                            content = message.content,
                            isStreaming = message.isStreaming,
                            tone = MarkdownTone.Thinking,
                        )
                    }
                } else {
                    StaticMarkdown(
                        content = message.content,
                        tone = MarkdownTone.Thinking,
                        parsed = completedDocument,
                        modifier = contentModifier,
                    )
                }
            }
        }
    }
}

/** 思考块展开/收起在组合期读取系统动画缩放；顶层 val 读不到 @Composable 的 etaMotionMs。 */
@Composable
private fun ThinkingExpandEnter(): EnterTransition =
    fadeIn(tween(etaMotionMs(EtaMotion.fast), easing = EtaMotion.easeOut)) +
        expandVertically(EtaMotion.settle(), expandFrom = Alignment.Top)

@Composable
private fun ThinkingCollapseExit(): ExitTransition =
    fadeOut(tween(etaMotionMs(EtaMotion.closeMs), easing = EtaMotion.easeIn)) +
        shrinkVertically(EtaMotion.settle(), shrinkTowards = Alignment.Top)

/**
 * 进行中的思考只露出最近几行：内容按底部对齐超出部分向上裁掉，顶部渐隐提示还有更早内容。
 * 高度封顶后增量不再推高工作过程卡片，列表也不必随每次思考快照重新跟底。
 */
@Composable
private fun ThinkingTailWindow(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val maxHeight = with(LocalDensity.current) {
        (THINKING_TAIL_WINDOW_LINES * THINKING_LINE_HEIGHT_SP).sp.toDp()
    }
    // 渐隐遮罩是固定色，按组合缓存一次：流式期间这块区域每帧重绘，逐帧新建 Brush 是白给的分配。
    val tailFadeBrush = remember {
        Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black)
    }
    Box(
        modifier = modifier
            .heightIn(max = maxHeight)
            .clipToBounds()
            // 离屏合成只覆盖这块有界区域，用于让渐隐遮罩作用在文字 alpha 上。
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (size.height >= maxHeight.toPx() - 1f) {
                    drawRect(
                        brush = tailFadeBrush,
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(align = Alignment.Bottom, unbounded = true),
        ) {
            content()
        }
    }
}

private const val THINKING_TAIL_WINDOW_LINES = 4

// ── Run trace：轻量入口行 ─────────────────────────────────────────────

@Composable
private fun RunTraceRow(
    message: RunTraceMessageUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed)
    val pressedBackground = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.accent,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 2)
            .etaSubtleSurface(EtaShapes.large)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = EtaDimens.touchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 缩放/底色/焦点环放到内层节点：外层 clickable 的命中区不缩。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .background(pressedBackground)
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIcon(
                icon = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = Eta.colors.brandCompound,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            EtaText(
                text = stringResource(R.string.ui_available_capacity_743337),
                style = Eta.typography.body2,
                color = Eta.colors.foreground,
                modifier = Modifier.weight(1f),
            )
            EtaIcon(
                icon = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = Eta.colors.mutedForeground.copy(alpha = 0.7f),
            )
        }
    }
}

// ── 工具摘要 ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolSummaryInline(
    message: ToolSummaryMessageUi,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) EtaSpacing.xxs * 5 else EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 2),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
    ) {
        message.tools.forEach { tool ->
            // 工具 chip 只是过程标签：不用边框，低透明底即可，避免和思考块/建议按钮同层。
            Row(
                modifier = Modifier
                    .clip(EtaShapes.medium)
                    .background(Eta.colors.foreground.copy(alpha = 0.05f))
                    .padding(horizontal = EtaSpacing.xxs * 5, vertical = EtaSpacing.xxs * 3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EtaIcon(
                    icon = iconForTool(tool),
                    contentDescription = null,
                    modifier = Modifier.size(EtaDimens.iconSmall),
                    tint = Eta.colors.brandForeground
                )
                Spacer(modifier = Modifier.width(EtaSpacing.s))
                EtaText(
                    text = toolDisplayName(tool),
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground
                )
            }
        }
    }
}

/** 站点结果卡片：command 里带 `kind=site_card` 信封的才走卡片渲染。 */
private fun ToolActivityMessageUi.isSiteCard(): Boolean {
    val command = command ?: return false
    return runCatching { org.json.JSONObject(command).optString("kind") }
        .getOrNull() == io.github.mangi.eta.agent.site.SiteCardEnvelope.KIND
}

// ── 建议语 ────────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChipsRow(
    message: SuggestionChipsMessageUi,
    onSuggestionClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 3),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
    ) {
        message.prompts.forEach { prompt ->
            SuggestionChip(
                text = prompt,
                onClick = { onSuggestionClick(prompt) },
            )
        }
    }
}

/** 建议语 chip：card 底 + outlineBorder 描边（与不可点的过程 chip 区分），48dp 热区 + 按压反馈。 */
@Composable
private fun SuggestionChip(
    text: String,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale = rememberEtaPressScale(pressed)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = Eta.colors.card,
        pressedColor = Eta.colors.accent,
    )
    Row(
        modifier = Modifier
            .heightIn(min = EtaDimens.touchTarget)
            .clip(EtaShapes.medium)
            .background(background)
            .border(EtaDimens.border, Eta.colors.outlineBorder, EtaShapes.medium)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 缩放/焦点环/内边距放到内层节点：外层 clickable 的命中区不缩。
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(Modifier.etaFocusRing(focused, EtaShapes.medium))
                .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EtaIcon(
                icon = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(EtaDimens.iconSmall),
                tint = Eta.colors.brandForeground,
            )
            Spacer(modifier = Modifier.width(EtaSpacing.s))
            EtaText(
                text = text,
                style = Eta.typography.caption1,
                color = Eta.colors.foreground,
            )
        }
    }
}
