package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.layout.size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.etaFocusRing
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.model.QueuedMessageUi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.mangi.eta.ui.design.components.etaMotionMs

private val QueueExpandedMaxHeight = EtaSpacing.xxxl * 4 + EtaSpacing.l + EtaSpacing.xs
private val WHITESPACE_REGEX = Regex("\\s+")

/**
 * 悬浮在输入栏正上方的排队消息胶囊。
 *
 * - 单条时保持单行极简形态；多条时默认展示队首预览与计数，点击计数可展开管理全部条目。
 * - 点击任意排队消息正文即可将其撤回输入框继续修改，无需内嵌二次输入框。
 */
@Composable
internal fun AgentChatQueueStrip(
    queuedMessages: List<QueuedMessageUi>,
    isStreaming: Boolean,
    onSteer: (String) -> Unit,
    onRecall: (String) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (queuedMessages.isEmpty()) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    val hasMultiple = queuedMessages.size > 1
    val fastMs = etaMotionMs(EtaMotion.fast)
    val normalMs = etaMotionMs(EtaMotion.normal)
    LaunchedEffect(hasMultiple) {
        if (!hasMultiple) expanded = false
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(normalMs, easing = EtaMotion.easeOut),
        label = "queue_chevron",
    )
    val first = queuedMessages.first()
    // 只有多条时才可展开：单条不挂按压反馈，避免“按了却没反应”的假反馈。
    val headerInteraction = remember { MutableInteractionSource() }
    val headerPressed by headerInteraction.collectIsPressedAsState()
    val headerFocused by headerInteraction.collectIsFocusedAsState()
    val headerScale = rememberEtaPressScale(headerPressed, enabled = hasMultiple)
    val headerBackground = rememberEtaPressedColor(
        pressed = headerPressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
        enabled = hasMultiple,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(EtaShapes.xlarge)
            .background(Eta.colors.muted)
            .border(
                EtaDimens.border / 2f,
                Eta.colors.border.copy(alpha = 0.55f),
                EtaShapes.xlarge,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = EtaSpacing.m,
                    end = EtaSpacing.s,
                    top = EtaSpacing.xs,
                    bottom = EtaSpacing.xs,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(EtaShapes.large)
                    .then(
                        if (hasMultiple) {
                            Modifier.clickable(
                                interactionSource = headerInteraction,
                                indication = null,
                                role = Role.Button,
                                onClick = { expanded = !expanded },
                            )
                        } else {
                            Modifier
                        },
                    )
                    .graphicsLayer { scaleX = headerScale; scaleY = headerScale }
                    .background(headerBackground, EtaShapes.large)
                    .then(Modifier.etaFocusRing(headerFocused, EtaShapes.large))
                    .padding(horizontal = EtaSpacing.xxs, vertical = EtaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                        modifier = Modifier
                            .size(EtaSpacing.s)
                            .clip(CircleShape)
                            .background(Eta.colors.brandForeground),
                        )
                        Spacer(modifier = Modifier.width(EtaSpacing.s))
                        EtaText(
                            text = when {
                                first.immediateInterrupt -> stringResource(R.string.chat_queue_interrupting)
                                hasMultiple -> stringResource(R.string.chat_queue_status_count, queuedMessages.size)
                                else -> stringResource(R.string.chat_queue_status)
                            },
                            style = Eta.typography.caption1Strong,
                            color = Eta.colors.brandForeground,
                        )
                        if (hasMultiple) {
                            Spacer(modifier = Modifier.width(EtaSpacing.xxs))
                            EtaIcon(
                                icon = Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(EtaSpacing.m + EtaDimens.border)
                                    // 旋转放在图层里读：写在 Modifier 参数上会让整条队列在展开动画的每一帧重组。
                                    .graphicsLayer { rotationZ = chevronRotation },
                                tint = Eta.colors.brandForeground,
                            )
                        }
            }

            if (!expanded) {
                Spacer(modifier = Modifier.width(EtaSpacing.s))
                QueuedMessagePreviewText(
                    item = first,
                    onClick = { onRecall(first.id) },
                    modifier = Modifier.weight(1f),
                )
                QueuedMessageItemActions(
                    item = first,
                    isStreaming = isStreaming,
                    onSteer = { onSteer(first.id) },
                    onRemove = { onRemove(first.id) },
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
        }

        AnimatedVisibility(
            visible = expanded && hasMultiple,
            enter = fadeIn(tween(fastMs, easing = EtaMotion.easeOut)) +
                expandVertically(tween(normalMs, easing = EtaMotion.easeOut)),
            exit = fadeOut(tween(fastMs, easing = EtaMotion.easeIn)) +
                shrinkVertically(tween(fastMs, easing = EtaMotion.easeIn)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = QueueExpandedMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = EtaSpacing.xs),
            ) {
                queuedMessages.forEachIndexed { index, item ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = EtaSpacing.m)
                            .height(EtaDimens.border)
                            .background(Eta.colors.divider),
                    )
                    Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = EtaSpacing.m + EtaSpacing.xxs,
                                    end = EtaSpacing.s,
                                    top = EtaSpacing.xxs + EtaDimens.border,
                                    bottom = EtaSpacing.xxs + EtaDimens.border,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            EtaText(
                                text = "${index + 1}",
                                style = Eta.typography.caption2,
                                color = Eta.colors.mutedForeground,
                            )
                            Spacer(modifier = Modifier.width(EtaSpacing.s))
                        QueuedMessagePreviewText(
                            item = item,
                            onClick = { onRecall(item.id) },
                            modifier = Modifier.weight(1f),
                        )
                        QueuedMessageItemActions(
                            item = item,
                            isStreaming = isStreaming,
                            onSteer = { onSteer(item.id) },
                            onRemove = { onRemove(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuedMessagePreviewText(
    item: QueuedMessageUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val singleLine = item.content.replace(WHITESPACE_REGEX, " ").trim()
    val attachmentCount = item.pendingImages.size + item.pendingFileReferences.size
    val displayText = when {
        singleLine.isNotEmpty() -> singleLine
        item.pendingImages.isNotEmpty() -> stringResource(R.string.chat_queue_images_only, item.pendingImages.size)
        item.pendingFileReferences.isNotEmpty() -> stringResource(R.string.chat_queue_files_only, item.pendingFileReferences.size)
        else -> ""
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = rememberEtaPressScale(pressed)
    val background = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    Row(
        modifier = modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        // 缩放/底色放到内层节点：外层 clickable 的命中区不跟着缩。
        Row(
            modifier = Modifier
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(EtaShapes.medium)
                .background(background)
                .padding(horizontal = EtaSpacing.xs, vertical = EtaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            EtaText(
                text = displayText,
                style = Eta.typography.body2,
                color = Eta.colors.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (singleLine.isNotEmpty() && attachmentCount > 0) {
                Spacer(modifier = Modifier.width(EtaSpacing.xs))
                EtaText(
                    text = "+$attachmentCount",
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground,
                )
            }
        }
    }
}

@Composable
private fun QueuedMessageItemActions(
    item: QueuedMessageUi,
    isStreaming: Boolean,
    onSteer: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!item.immediateInterrupt) {
            EtaIconButton(
                icon = if (isStreaming) Icons.Rounded.Bolt else Icons.Rounded.ArrowUpward,
                contentDescription = stringResource(R.string.chat_queue_steer_now),
                onClick = onSteer,
            )
        }
        EtaIconButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.chat_queue_remove),
            onClick = onRemove,
        )
    }
}
