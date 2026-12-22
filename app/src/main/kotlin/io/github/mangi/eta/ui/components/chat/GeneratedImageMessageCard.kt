package io.github.mangi.eta.ui.components.chat
import androidx.compose.foundation.border
import androidx.compose.material.icons.rounded.Image
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.GeneratedImageActivityPayload
import io.github.mangi.eta.agent.imagegen.GeneratedImageStore
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.components.ChatImagePreviewer
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 聊天流中的原生 AI 生图卡片（脱离工作过程折叠条，直接展示在对话正文）。
 *
 * - Running: 按比例自适应的呼吸加载占位卡片 + 实时计时与提示词预览；
 * - Success: 单图自适应比例 / 多图 2 列紧凑画廊 + 点击 120Hz 原位全屏预览 + 保存/分享/继续编辑；
 * - Failed: 清晰可读的错误卡片。
 */
@Composable
internal fun GeneratedImageMessageCard(
    message: ToolActivityMessageUi,
    assistantOverlay: Boolean = false,
    onEditImage: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val payload = remember(message.command) { GeneratedImageActivityPayload.decode(message.command) }
    val horizontalPad = if (assistantOverlay) EtaSpacing.xxs * 7 else EtaSpacing.xxs * 10

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = EtaSpacing.xxs * 3),
    ) {
        when (message.status) {
            ToolActivityStatusUi.Running -> {
                GeneratingPlaceholderCard(
                    messageId = message.id,
                    payload = payload,
                    assistantOverlay = assistantOverlay,
                )
            }

            ToolActivityStatusUi.Success -> {
                val images = payload?.images.orEmpty()
                if (images.isNotEmpty()) {
                    GeneratedImagesGalleryCard(
                        messageId = message.id,
                        payload = payload!!,
                        assistantOverlay = assistantOverlay,
                        onEditImage = onEditImage,
                    )
                } else {
                    GeneratedImageStatusNotice(
                        isError = false,
                        title = message.resultSummary ?: stringResource(R.string.imagegen_card_completed),
                        detail = payload?.prompt,
                    )
                }
            }

            ToolActivityStatusUi.Failed, ToolActivityStatusUi.Unknown -> {
                val failedTitle = stringResource(R.string.imagegen_card_failed)
                val detail = payload?.errorMessage
                    ?: message.outcomeLine()
                    ?: message.resultSummary
                    ?: failedTitle
                GeneratedImageStatusNotice(
                    isError = true,
                    title = failedTitle,
                    detail = detail,
                )
            }
        }
    }
}

@Composable
private fun GeneratingPlaceholderCard(
    messageId: String,
    payload: GeneratedImageActivityPayload?,
    assistantOverlay: Boolean,
) {
    var elapsedSeconds by remember(messageId) { mutableIntStateOf(0) }
    LaunchedEffect(messageId) {
        while (true) {
            delay(1_000L)
            elapsedSeconds += 1
        }
    }
    val transition = rememberInfiniteTransition(label = "gen_img_shimmer")
    // 呼吸值只在绘制/图层阶段读取：写进组合会让整张卡片每帧重组一次（含下面的文字与图标）。
    val pulse = transition.animateFloat(
        initialValue = 0.36f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(etaMotionMs(EtaMotion.progressMs), easing = EtaMotion.ease),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "gen_img_pulse",
    )

    val aspectRatio = remember(payload?.aspectRatio) { parsePlaceholderRatio(payload?.aspectRatio) }
    val surfaceBg = Eta.colors.muted
    val accent = Eta.colors.brandForeground
    val titleColor = Eta.colors.foreground
    val summaryColor = Eta.colors.mutedForeground
    val maxCardWidth = if (assistantOverlay) EtaSpacing.xxs * 130 else EtaSpacing.xxs * 150
    val shimmerBrush = remember(accent) {
        Brush.linearGradient(
            colors = listOf(
                accent.copy(alpha = EtaAlpha.skeletonMin),
                accent.copy(alpha = EtaAlpha.skeletonMax),
                accent.copy(alpha = EtaAlpha.skeletonMin),
            ),
        )
    }

    Column(
        modifier = Modifier
            .widthIn(max = maxCardWidth)
            .fillMaxWidth()
            .clip(EtaShapes.large).background(color = surfaceBg)
            .border(EtaDimens.border, Eta.colors.borderSubtle, EtaShapes.large),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio)
                .drawBehind {
                    drawRect(
                        brush = shimmerBrush,
                        alpha = pulse.value,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
                modifier = Modifier.padding(EtaSpacing.xxs * 10),
            ) {
                Box(
                    modifier = Modifier
                        .size(EtaSpacing.xxs * 22)
                        .clip(CircleShape)
                        .background(Eta.colors.primarySubtle),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaIcon(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier
                            .size(EtaSpacing.xxs * 11)
                            .graphicsLayer { alpha = pulse.value },
                    )
                }
                val requestedCount = payload?.requestedCount ?: 1
                val isEditing = (payload?.referenceCount ?: 0) > 0
                val actionLabel = when {
                    isEditing && requestedCount > 1 -> stringResource(R.string.imagegen_card_editing_multiple, requestedCount)
                    isEditing -> stringResource(R.string.imagegen_card_editing)
                    requestedCount > 1 -> stringResource(R.string.imagegen_card_generating_multiple, requestedCount)
                    else -> stringResource(R.string.imagegen_card_generating)
                }
                EtaText(
                    text = actionLabel,
                    fontSize = Eta.typography.body1.fontSize,
                    color = titleColor,
                )
                EtaText(
                    text = if (elapsedSeconds > 0) {
                        stringResource(R.string.imagegen_card_elapsed_seconds, elapsedSeconds)
                    } else {
                        stringResource(R.string.imagegen_card_please_wait)
                    },
                    fontSize = Eta.typography.caption1.fontSize,
                    color = summaryColor,
                )
            }
        }
        val promptPreview = payload?.prompt?.trim().orEmpty()
        if (promptPreview.isNotEmpty()) {
            EtaText(
                text = promptPreview,
                fontSize = Eta.typography.caption1.fontSize,
                lineHeight = Eta.typography.code.lineHeight,
                color = summaryColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 5),
            )
        }
    }
}

@Composable
private fun GeneratedImagesGalleryCard(
    messageId: String,
    payload: GeneratedImageActivityPayload,
    assistantOverlay: Boolean,
    onEditImage: ((String) -> Unit)?,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val previewer = LocalChatImagePreviewer.current.takeUnless { assistantOverlay }
    val imageBounds = remember(messageId) { mutableStateMapOf<Int, Rect>() }
    val imagePaths = remember(payload.images) { payload.images.map { it.filePath } }
    var promptExpanded by rememberSaveable(messageId) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }

    val surfaceBg = Eta.colors.muted
    val titleColor = Eta.colors.foreground
    val summaryColor = Eta.colors.mutedForeground
    val borderColor = Eta.colors.borderSubtle
    val maxWidth = if (assistantOverlay) EtaSpacing.xxs * 138 else EtaSpacing.xxs * 162

    val openPreviewAt: (Int) -> Unit = { idx ->
        previewer?.open(
            images = imagePaths,
            initialIndex = idx,
            groupKey = messageId,
            sourceBoundsProvider = { page -> imageBounds[page] },
            sourceCornerRadius = EtaSpacing.l,
            onEditImage = onEditImage?.let { editCb ->
                { path -> editCb(toAttachableUri(path)) }
            },
        )
    }

    Column(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
    ) {
        if (payload.images.size == 1) {
            val item = payload.images.first()
            val ratio = if (item.width > 0 && item.height > 0) {
                (item.width.toFloat() / item.height.toFloat()).coerceIn(0.62f, 1.85f)
            } else {
                parsePlaceholderRatio(payload.aspectRatio)
            }
            GeneratedImageTile(
                filePath = item.filePath,
                groupKey = messageId,
                index = 0,
                previewer = previewer,
                surfaceBg = surfaceBg,
                borderColor = borderColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio),
                onBoundsChanged = { rect -> imageBounds[0] = rect },
                onClick = { openPreviewAt(0) },
            )
        } else {
            val rows = payload.images.chunked(2)
            Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3)) {
                rows.forEachIndexed { rowIdx, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
                    ) {
                        rowItems.forEachIndexed { colIdx, item ->
                            val globalIdx = rowIdx * 2 + colIdx
                            GeneratedImageTile(
                                filePath = item.filePath,
                                groupKey = messageId,
                                index = globalIdx,
                                previewer = previewer,
                                surfaceBg = surfaceBg,
                                borderColor = borderColor,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                                onBoundsChanged = { rect -> imageBounds[globalIdx] = rect },
                                onClick = { openPreviewAt(globalIdx) },
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 图片下方轻巧操作栏（单图或多图首图快捷保存/分享/继续编辑 + 提示词折叠）
        if (!assistantOverlay) {
            val firstPath = payload.images.first().filePath
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ImageCardChipButton(
                    icon = Icons.Rounded.Download,
                    label = when {
                        saving -> stringResource(R.string.imagegen_card_saving)
                        payload.images.size > 1 -> stringResource(R.string.imagegen_card_save_all)
                        else -> stringResource(R.string.action_save)
                    },
                    enabled = !saving,
                    loading = saving,
                    surfaceBg = surfaceBg,
                    contentColor = titleColor,
                    onClick = {
                        if (saving) return@ImageCardChipButton
                        saving = true
                        scope.launch {
                            var okCount = 0
                            try {
                                okCount = withContext(Dispatchers.IO) {
                                    payload.images.count { img ->
                                        GeneratedImageStore.saveToSystemGallery(context, img.filePath).isSuccess
                                    }
                                }
                            } finally {
                                saving = false
                            }
                            if (okCount > 0) {
                                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                val msg = if (okCount == 1) {
                                    resources.getString(R.string.imagegen_card_saved_single)
                                } else {
                                    resources.getString(R.string.imagegen_card_saved_multiple, okCount)
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.imagegen_card_save_failed),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
                ImageCardChipButton(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.imagegen_card_action_share),
                    enabled = !sharing,
                    loading = sharing,
                    surfaceBg = surfaceBg,
                    contentColor = titleColor,
                    onClick = {
                        if (sharing) return@ImageCardChipButton
                        sharing = true
                        scope.launch {
                            var failed = false
                            try {
                                failed = withContext(Dispatchers.IO) {
                                    GeneratedImageStore.shareImage(context, firstPath).isFailure
                                }
                            } finally {
                                sharing = false
                            }
                            if (failed) {
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.imagegen_card_share_failed),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
                if (onEditImage != null) {
                    ImageCardChipButton(
                        icon = Icons.Rounded.AutoFixHigh,
                        label = stringResource(R.string.imagegen_card_action_edit),
                        surfaceBg = surfaceBg,
                        contentColor = titleColor,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onEditImage(toAttachableUri(firstPath))
                            Toast.makeText(
                                context,
                                resources.getString(R.string.imagegen_card_edit_loaded_hint),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (payload.prompt.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { promptExpanded = !promptExpanded }
                            .padding(horizontal = EtaSpacing.xxs * 3, vertical = EtaSpacing.xxs * 2),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 1),
                    ) {
                        EtaText(
                            text = stringResource(R.string.imagegen_card_prompt_label),
                            fontSize = Eta.typography.caption2.fontSize,
                            color = summaryColor,
                        )
                        EtaIcon(
                            icon = if (promptExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = summaryColor,
                            modifier = Modifier.size(EtaSpacing.xxs * 7),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = promptExpanded,
                enter = ExpandDownEnter(),
                exit = CollapseUpExit(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(EtaSpacing.xxs * 6))
                        .background(surfaceBg)
                        .padding(horizontal = EtaSpacing.xxs * 6, vertical = EtaSpacing.xxs * 9 / 2),
                    verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
                ) {
                    if (payload.model.isNotBlank()) {
                        val meta = buildString {
                            append(payload.model)
                            payload.images.firstOrNull()?.takeIf { it.width > 0 && it.height > 0 }?.let {
                                append(" · ${it.width}×${it.height}")
                            }
                        }
                        EtaText(
                            text = meta,
                            fontSize = Eta.typography.caption2.fontSize,
                            color = summaryColor,
                        )
                    }
                    EtaText(
                        text = payload.prompt,
                        fontSize = Eta.typography.caption1.fontSize,
                        lineHeight = Eta.typography.code.lineHeight,
                        color = titleColor.copy(alpha = 0.88f),
                    )
                }
            }
        }
    }
}

@Composable
private fun GeneratedImageTile(
    filePath: String,
    groupKey: Any,
    index: Int,
    previewer: ChatImagePreviewer?,
    surfaceBg: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
    onBoundsChanged: (Rect) -> Unit,
    onClick: () -> Unit,
) {
    val bitmap = rememberChatImageBitmap(source = filePath, maxDimensionPx = 1600)
    val fileMissing = remember(filePath, bitmap) { bitmap == null && !File(filePath.removePrefix("file://")).isFile }
    val interactive = bitmap != null && previewer != null
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed, enabled = interactive)
    val pressedBg = rememberEtaPressedColor(
        pressed = pressed,
        resting = surfaceBg,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = interactive,
    )

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                if (coords.isAttached) onBoundsChanged(coords.boundsInWindow())
            }
            .graphicsLayer {
                alpha = if (previewer?.isPresenting(groupKey, index) == true) 0f else 1f
            }
            .clip(EtaShapes.large).background(color = pressedBg)
            .border(EtaDimens.border, borderColor, EtaShapes.large)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = interactive,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 缩放放在内层视觉节点：外层 clickable 的热区与 border 不跟着缩。
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
            contentAlignment = Alignment.Center,
        ) {
            when {
                bitmap != null -> {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.imagegen_generated_image_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                fileMissing -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
                        modifier = Modifier.padding(EtaSpacing.xxs * 6),
                    ) {
                        EtaIcon(
                            icon = Icons.Rounded.BrokenImage,
                            contentDescription = null,
                            tint = Eta.colors.mutedForeground,
                            modifier = Modifier.size(EtaSpacing.xxs * 11),
                        )
                        EtaText(
                            text = stringResource(R.string.imagegen_card_image_missing),
                            fontSize = Eta.typography.caption2.fontSize,
                            color = Eta.colors.mutedForeground,
                        )
                    }
                }
                else -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EtaProgressIndicator(size = EtaDimens.progressSize)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImageCardChipButton(
    icon: ImageVector,
    label: String,
    surfaceBg: Color,
    contentColor: Color,
    enabled: Boolean = true,
    loading: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = rememberEtaPressScale(pressed, enabled)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = surfaceBg,
        pressedColor = Eta.colors.accent,
        enabled = enabled,
    )
    val interactive = enabled && !loading
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = interactive,
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 缩放/内边距放到内层节点：外层 clickable 命中区不缩。
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .padding(horizontal = EtaSpacing.xxs * 5, vertical = EtaSpacing.xxs * 3),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                EtaProgressIndicator(size = EtaDimens.iconSmall)
            } else {
                EtaIcon(
                    icon = icon,
                    contentDescription = label,
                    tint = if (interactive) contentColor else Eta.colors.disabled,
                    modifier = Modifier.size(EtaDimens.iconSmall),
                )
            }
            EtaText(
                text = label,
                fontSize = Eta.typography.caption1.fontSize,
                color = if (interactive) contentColor else Eta.colors.disabled,
            )
        }
    }
}

@Composable
private fun GeneratedImageStatusNotice(
    isError: Boolean,
    title: String,
    detail: String?,
) {
    val bg = if (isError) {
        Eta.colors.destructiveSubtle
    } else {
        Eta.colors.muted
    }
    val tint = if (isError) Eta.colors.destructive else Eta.colors.brandForeground
    val titleColor = Eta.colors.foreground
    val summaryColor = Eta.colors.mutedForeground

    Row(
        modifier = Modifier
            .widthIn(max = EtaSpacing.xxs * 162)
            .fillMaxWidth()
            .clip(RoundedCornerShape(EtaSpacing.xxs * 7))
            .background(bg)
            .padding(horizontal = EtaSpacing.xxs * 13 / 2, vertical = EtaSpacing.xxs * 11 / 2),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 5),
        verticalAlignment = Alignment.Top,
    ) {
        EtaIcon(
            icon = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = EtaDimens.border)
                .size(EtaSpacing.xxs * 9),
        )
        Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 3 / 2)) {
            EtaText(
                text = title,
                fontSize = Eta.typography.body1.fontSize,
                color = titleColor,
            )
            if (!detail.isNullOrBlank()) {
                EtaText(
                    text = detail,
                    fontSize = Eta.typography.caption1.fontSize,
                    lineHeight = Eta.typography.code.lineHeight,
                    color = summaryColor,
                )
            }
        }
    }
}

private fun toAttachableUri(path: String): String =
    if (path.startsWith("data:", ignoreCase = true) || path.startsWith("file://", ignoreCase = true) || path.startsWith("content://", ignoreCase = true)) {
        path
    } else {
        File(path).toURI().toString()
    }

private fun parsePlaceholderRatio(ratio: String?): Float = when (ratio?.trim()) {
    "16:9" -> 16f / 9f
    "9:16" -> 9f / 16f
    "4:3" -> 4f / 3f
    "3:4" -> 3f / 4f
    "3:2" -> 3f / 2f
    "2:3" -> 2f / 3f
    else -> 1f
}
