package io.github.mangi.eta.ui.components.chat
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaText

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.GeneratedImageStore
import io.github.mangi.eta.agent.site.SiteCardEnvelope
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.design.EtaAlpha
import io.github.mangi.eta.ui.design.components.etaMotionMs
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import io.github.mangi.eta.ui.design.components.rememberEtaPressedColor
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 站点结果卡片。
 *
 * 有图时按「图片卡片」渲染：大图 + 底部渐变里的标题/作者/热度，点图全屏、右下角一键保存——
 * 与生图卡片同一套视觉与交互；没有图时退化成文字行。
 */
@Composable
internal fun SiteCardMessageCard(
    message: ToolActivityMessageUi,
    modifier: Modifier = Modifier,
) {
    val envelope = remember(message.command) { decode(message.command) }
    val card = envelope?.optJSONObject("card")
    if (card == null) {
        Box(modifier = modifier.fillMaxWidth().padding(horizontal = EtaSpacing.xxs * 10, vertical = EtaSpacing.xxs * 3)) {
            EtaText(
                text = message.resultSummary ?: message.argumentsSummary.ifBlank { "站点结果" },
                style = Eta.typography.body2,
                color = if (message.status == ToolActivityStatusUi.Failed) {
                    Eta.colors.destructive
                } else {
                    Eta.colors.mutedForeground
                },
            )
        }
        return
    }

    // 列表卡片用 items[]；单图卡片（read_image）直接给一个 item 对象。
    val items = card.optJSONArray("items")
        ?: card.optJSONObject("item")?.let { single -> org.json.JSONArray().put(single) }
    val title = card.optString("title")
    val subtitle = card.optString("subtitle").takeIf { it.isNotBlank() }
    // 卡片形态由站点声明决定：gallery 只出图，其余只出文字。
    val kind = card.optString("kind", "list")

    // 把有本地图片的条目挑出来走图片卡片；没有图的条目退化成文字行。
    val visual = remember(message.command) {
        buildList {
            if (items != null) {
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    val path = item.optString("image").takeIf { it.isNotBlank() && File(it.removePrefix("file://")).isFile }
                    add(VisualItem(item = item, imagePath = path))
                }
            }
        }
    }
    val imagePaths = visual.mapNotNull { it.imagePath }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xxs * 8, vertical = EtaSpacing.xxs * 3),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 5),
    ) {
        // 标题不再裸露在卡片外：收进一个轻量 header，和下面的卡片成为一组。
        if (title.isNotBlank() || subtitle != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = EtaSpacing.xxs * 1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (title.isNotBlank()) {
                        EtaText(
                            text = title,
                            style = Eta.typography.subtitle2,
                            color = Eta.colors.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    subtitle?.let {
                        EtaText(
                            text = it,
                            style = Eta.typography.caption1,
                            color = Eta.colors.mutedForeground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 右侧显示总条数：让人知道这是"从 N 条里抽出来看"的，不是全部。
                val total = card.optInt("total", 0)
                if (total > 1) {
                    EtaText(
                        text = stringResource(R.string.sites_card_total, total),
                        style = Eta.typography.caption2,
                        color = Eta.colors.mutedForeground,
                    )
                }
            }
        }

        when {
            message.status == ToolActivityStatusUi.Failed -> EtaText(
                text = message.resultSummary ?: "站点请求失败",
                style = Eta.typography.body2,
                color = Eta.colors.destructive,
            )

            // 一张卡只走一种形态：gallery 只出图，其余只出文字。
            // 不做"一半图一半字"的混排——那种布局最容易乱，也看不出重点；
            // gallery 但一张图都没下到时退回文字，至少信息还在。
            kind == "gallery" && imagePaths.isNotEmpty() -> SiteGalleryCard(
                visual = visual.filter { it.imagePath != null },
                imagePaths = imagePaths,
                messageId = message.id,
            )

            // 图集卡一张图都没下到时，退回文字行；这里保持旧行为，不过滤空白条目。
            kind == "gallery" -> TextRows(visual, message, dropBlankRows = false)

            else -> TextRows(visual, message)
        }

        // 图片卡保持原来的缺图说明；文字卡不渲染任何引擎话术——
        // 那句话跟卡片数据没有绑定关系，纯文字卡片上必然误报（"0 条带本地高清图"）。
        if (kind == "gallery") {
            card.optString("image_note").takeIf { it.isNotBlank() }?.let { note ->
                EtaText(
                    text = note,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                )
            }
        }
    }
}

private data class VisualItem(val item: JSONObject, val imagePath: String?)

/**
 * 预览器把 sourceRect 当缩略图 Crop 矩形算回缩插值（cropScale = max(src/fit)），
 * 而本卡片主图是 ContentScale.Fit：若把整个 Pager 页框当 sourceRect，
 * 回缩终点会按整框铺开、大于实际可见的 Fit 图，表现为「图卡在画廊框外一下子」。
 * 所以只上报位图按 Fit 居中后的真实内容矩形；位图未解码时退回整框，避免上报空矩形。
 */
private fun fitContentRect(bounds: Rect, bitmap: ImageBitmap?): Rect {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || bounds.width <= 0f || bounds.height <= 0f) {
        return bounds
    }
    val imageAspect = bitmap.width.toFloat() / bitmap.height.toFloat()
    val boundsAspect = bounds.width / bounds.height
    return if (imageAspect > boundsAspect) {
        val contentHeight = bounds.width / imageAspect
        val top = bounds.top + (bounds.height - contentHeight) / 2f
        Rect(left = bounds.left, top = top, right = bounds.right, bottom = top + contentHeight)
    } else {
        val contentWidth = bounds.height * imageAspect
        val left = bounds.left + (bounds.width - contentWidth) / 2f
        Rect(left = left, top = bounds.top, right = left + contentWidth, bottom = bounds.bottom)
    }
}

/**
 * 站点图集卡片：一张主图 + 一条缩略胶片。
 *
 * 设计取舍：
 * - 主图固定 240dp：高度恒定，切换/翻页时卡片不跳，一条消息也不会被撑太长。
 * - 不裁切：主图用 `contain` 完整显示；竖图两侧用**同一张图裁切铺底再压暗**，不是死黑。
 * - 缩略条只解码到 160px：切换即时；当前页描边，滑动时自动滚到可见位置。
 * - 点主图进全屏预览，直接落在当前这张（沿用现有预览器的 initialIndex）。
 */
@Composable
private fun SiteGalleryCard(
    visual: List<VisualItem>,
    imagePaths: List<String>,
    messageId: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val previewer = LocalChatImagePreviewer.current
    val pagerState = rememberPagerState(pageCount = { imagePaths.size })
    val index = pagerState.currentPage.coerceIn(0, (imagePaths.size - 1).coerceAtLeast(0))
    val haptics = LocalHapticFeedback.current
    // 按屏幕密度算解码尺寸：够显示即可，避免固定 1024 在 3x 屏上多解 40%。
    val density = LocalDensity.current
    val heroPx = with(density) { (EtaSpacing.xxs * 120).roundToPx() }
    val thumbPx = with(density) { (EtaSpacing.xxs * 32).roundToPx() }
    // 反馈要在"滑过一张的瞬间"，不是松手后：currentPage 在中途越过中点时就会变。
    var lastHapticPage by remember(imagePaths.firstOrNull()) { mutableStateOf(-1) }
    LaunchedEffect(index) {
        if (imagePaths.size > 1 && index != lastHapticPage) {
            if (lastHapticPage >= 0) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            lastHapticPage = index
        }
    }
    val currentPath = imagePaths.getOrNull(index)

    val item = visual.firstOrNull { it.imagePath == currentPath }?.item
        ?: visual.firstOrNull()?.item
        ?: JSONObject()
    val title = item.optString("title")
    val subtitle = item.optString("subtitle")
    val meta = item.optString("meta")
    val metaLine = listOfNotNull(
        subtitle.takeIf { it.isNotBlank() },
        meta.takeIf { it.isNotBlank() },
    ).joinToString("  ·  ")
    val link = item.optString("link").takeIf { it.isNotBlank() }

    var saving by remember { mutableStateOf(false) }
    val imageBounds = remember(messageId) { HashMap<Int, Rect>() }
    val pageBoxBounds = remember(messageId) { HashMap<Int, Rect>() }

    val surfaceBg = Eta.colors.muted
    val frameBg = Eta.colors.muted
    val outline = Eta.colors.borderSubtle
    val titleColor = Eta.colors.foreground
    val metaColor = Eta.colors.mutedForeground
    val chipBg = Eta.colors.muted

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(EtaSpacing.xxs * 10))
            .background(surfaceBg)
            .border(width = EtaDimens.border, color = outline, shape = RoundedCornerShape(EtaSpacing.xxs * 10))
            .padding(EtaSpacing.xxs * 4),
    ) {
        Box {
            HorizontalPager(
                state = pagerState,
                // 全屏侧滑返回启用时禁用主图横滑；切图仍可点下方缩略轨。
                userScrollEnabled = !LocalAppearanceSettings.current.swipeDismissEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EtaSpacing.xxs * 120)
                    .clip(RoundedCornerShape(EtaSpacing.xxs * 7))
                    .background(frameBg),
                beyondViewportPageCount = 1,
            ) { page ->
                val path = imagePaths.getOrNull(page)
                val bitmap = rememberChatImageBitmap(path.orEmpty(), maxDimensionPx = heroPx)
                // 异步解码完成时页框尺寸没变，onGloballyPositioned 不一定重放，按记住的页框补算一次。
                LaunchedEffect(bitmap) {
                    pageBoxBounds[page]?.let { imageBounds[page] = fitContentRect(it, bitmap) }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached) {
                                val bounds = coords.boundsInWindow()
                                pageBoxBounds[page] = bounds
                                imageBounds[page] = fitContentRect(bounds, bitmap)
                            }
                        }
                        .clickable {
                            previewer?.open(
                                images = imagePaths,
                                initialIndex = page,
                                groupKey = messageId,
                                sourceBoundsProvider = { page -> imageBounds[page] },
                                sourceCornerRadius = EtaSpacing.xxs * 7,
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.38f,
                            modifier = Modifier.matchParentSize(),
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(Eta.colors.imageScrim),
                        )
                        Image(
                            bitmap = bitmap,
                            contentDescription = title.ifBlank { null },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        EtaIcon(
                            icon = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = metaColor,
                            modifier = Modifier.size(EtaSpacing.xxs * 15),
                        )
                    }
                }
            }
            if (imagePaths.size > 1) {
                EtaText(
                    text = "${index + 1} / ${imagePaths.size}",
                    style = Eta.typography.caption1,
                    color = Eta.colors.imageOnSurfaceMuted,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(EtaSpacing.xxs * 4)
                        .clip(RoundedCornerShape(50))
                        .background(Eta.colors.imageScrim)
                        .padding(horizontal = EtaSpacing.xxs * 9 / 2, vertical = EtaSpacing.xxs * 3 / 2),
                )
            }
        }

        if (title.isNotBlank() || metaLine.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 3, top = EtaSpacing.xxs * 5),
                verticalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 2),
            ) {
                if (title.isNotBlank()) {
                    EtaText(
                        text = title,
                        style = Eta.typography.body1,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (metaLine.isNotBlank()) {
                    EtaText(
                        text = metaLine,
                        style = Eta.typography.caption1,
                        color = metaColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (imagePaths.size > 1) {
            val strip = rememberLazyListState()
            // 防止"主图切→胶片滚→胶片滚又回写主图"的自激循环。
            // 用户滚（拖动 + 松手后的惯性）时：胶片 → 主图，实时；
            // 用户没滚时：主图 → 胶片，跟随。
            var userScrolledStrip by remember { mutableStateOf(false) }
            LaunchedEffect(strip) {
                strip.interactionSource.interactions.collect { interaction ->
                    if (interaction is androidx.compose.foundation.interaction.DragInteraction.Start) {
                        userScrolledStrip = true
                    }
                }
            }
            LaunchedEffect(strip) {
                snapshotFlow { strip.isScrollInProgress }.collect { scrolling ->
                    if (!scrolling) userScrolledStrip = false
                }
            }
            LaunchedEffect(strip.firstVisibleItemIndex) {
                if (!userScrolledStrip) return@LaunchedEffect
                // firstVisibleItemIndex 到不了最后一张，滚到头直接取首/尾。
                val page = when {
                    !strip.canScrollForward -> imagePaths.lastIndex
                    !strip.canScrollBackward -> 0
                    else -> strip.firstVisibleItemIndex
                }
                if (page != pagerState.currentPage) {
                    runCatching { pagerState.scrollToPage(page) }
                }
            }
            LaunchedEffect(index) {
                if (!userScrolledStrip && strip.firstVisibleItemIndex != index) {
                    runCatching { strip.animateScrollToItem(index) }
                }
            }
            LazyRow(
                state = strip,
                flingBehavior = rememberSnapFlingBehavior(lazyListState = strip),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = EtaSpacing.xxs * 5),
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
                contentPadding = PaddingValues(horizontal = EtaSpacing.xxs * 3, vertical = EtaDimens.border),
            ) {
                items(count = imagePaths.size) { position ->
                    val selectedThumb = position == index
                    val thumbBorder by animateColorAsState(
                        targetValue = if (selectedThumb) Eta.colors.brandCompound else outline,
                        animationSpec = tween(etaMotionMs(EtaMotion.colorMs), easing = EtaMotion.easeOut),
                    )
                    val thumb = rememberChatImageBitmap(imagePaths[position], maxDimensionPx = thumbPx)
                    Box(
                        modifier = Modifier
                            .size(width = EtaSpacing.xxs * 24, height = EtaSpacing.xxs * 32)
                            .clip(RoundedCornerShape(EtaSpacing.xxs * 5))
                            .background(frameBg)
                            .border(
                                width = if (selectedThumb) EtaDimens.border + EtaDimens.border / 2f else EtaDimens.border,
                                color = thumbBorder,
                                shape = RoundedCornerShape(EtaSpacing.xxs * 5),
                            )
                            .clickable { scope.launch { pagerState.animateScrollToPage(position) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize(),
                            )
                        } else {
                            EtaIcon(
                                icon = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = metaColor,
                                modifier = Modifier.size(EtaSpacing.xxs * 8),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.padding(start = EtaSpacing.xxs * 3, end = EtaSpacing.xxs * 3, top = EtaSpacing.xxs * 5, bottom = EtaSpacing.xxs * 2),
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.xxs * 4),
        ) {
            ImageCardChipButton(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.sites_image_save_short),
                surfaceBg = chipBg,
                contentColor = titleColor,
                enabled = !saving && currentPath != null,
                loading = saving,
                onClick = {
                    val path = currentPath
                    if (saving || path == null) return@ImageCardChipButton
                    saving = true
                    scope.launch {
                        var ok = false
                        try {
                            ok = withContext(Dispatchers.IO) {
                                GeneratedImageStore.saveToSystemGallery(context, path).isSuccess
                            }
                        } finally {
                            saving = false
                        }
                        Toast.makeText(
                            context,
                            context.getString(
                                if (ok) R.string.sites_image_saved else R.string.sites_image_save_failed,
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
            if (link != null) {
                ImageCardChipButton(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    label = stringResource(R.string.sites_image_open_short),
                    surfaceBg = chipBg,
                    contentColor = titleColor,
                    onClick = { openCardLink(context, link) },
                )
            }
        }
    }
}

/** 折叠前默认露出的条数：手机上一屏放不下太多行，先给三条，其余收起来。 */
private const val TEXT_CARD_PREVIEW = 3

/**
 * 无图条目：编号 / 标题 / 描述 / meta 四层，整行可点跳转。
 *
 * 硬约束：卡片里只放站点数据、计数和"展开/收起"这类操作词。
 * 不放引擎或模型生成的句子——那些字与当前结果没有绑定关系，换个站点就会变成误导。
 */
@Composable
private fun TextRows(
    visual: List<VisualItem>,
    message: ToolActivityMessageUi,
    modifier: Modifier = Modifier,
    dropBlankRows: Boolean = true,
) {
    // 只认有文字内容的条目：图集卡下载失败时会退到文字，别在这里画出空白行。
    val rows = if (dropBlankRows) {
        visual.filter { entry ->
            entry.item.optString("title").isNotBlank() ||
                entry.item.optString("subtitle").isNotBlank() ||
                entry.item.optString("meta").isNotBlank()
        }
    } else {
        visual
    }
    if (rows.isEmpty()) {
        EtaText(
            text = message.resultSummary ?: "没有结果",
            style = Eta.typography.body2,
            color = Eta.colors.mutedForeground,
        )
        return
    }
    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    val shown = if (expanded) rows else rows.take(TEXT_CARD_PREVIEW)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 展开/收起改变可见行数，不加布局动画会瞬跳。
            .animateContentSize(animationSpec = EtaMotion.layout())
            .clip(RoundedCornerShape(EtaSpacing.xxs * 10))
            .background(Eta.colors.muted)
            .border(
                width = EtaDimens.border,
                color = Eta.colors.borderSubtle,
                shape = RoundedCornerShape(EtaSpacing.xxs * 10),
            ),
    ) {
        shown.forEachIndexed { index, entry ->
            if (index > 0) CardRowDivider()
            CardTextRow(rank = index + 1, item = entry.item)
        }
        if (rows.size > TEXT_CARD_PREVIEW) {
            CardRowDivider()
            CardTextAction(
                expanded = expanded,
                remaining = rows.size - shown.size,
                onToggle = { expanded = !expanded },
            )
        }
    }
}

@Composable
private fun CardTextRow(rank: Int, item: JSONObject) {
    val context = LocalContext.current
    val link = item.optString("link").takeIf { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (link != null) Modifier.clickable { openCardLink(context, link) } else Modifier,
            )
            .padding(start = EtaSpacing.xxs * 7, end = EtaSpacing.xxs * 7, top = EtaSpacing.xxs * 11 / 2, bottom = EtaSpacing.xxs * 11 / 2),
        verticalAlignment = Alignment.Top,
    ) {
        EtaText(
            text = rank.toString().padStart(2, '0'),
            style = Eta.typography.caption2,
            color = Eta.colors.mutedForeground,
            modifier = Modifier.width(EtaSpacing.xxs * 11).padding(top = EtaSpacing.xxs * 1),
        )
        Column(modifier = Modifier.weight(1f)) {
            item.optString("title").takeIf { it.isNotBlank() }?.let {
                EtaText(
                    text = it,
                    style = Eta.typography.body2,
                    color = Eta.colors.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            item.optString("subtitle").takeIf { it.isNotBlank() }?.let {
                EtaText(
                    text = it,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = EtaSpacing.xxs * 2),
                )
            }
            item.optString("meta").takeIf { it.isNotBlank() }?.let {
                EtaText(
                    text = it,
                    style = Eta.typography.caption2,
                    color = Eta.colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = EtaSpacing.xxs * 5 / 2),
                )
            }
        }
        if (link != null) {
            EtaIcon(
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = Eta.colors.mutedForeground,
                modifier = Modifier.padding(start = EtaSpacing.xxs * 4, top = EtaSpacing.xxs * 1).size(EtaSpacing.xxs * 6),
            )
        }
    }
}

@Composable
private fun CardTextAction(expanded: Boolean, remaining: Int, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale = rememberEtaPressScale(pressed)
    val pressedColor = rememberEtaPressedColor(
        pressed = pressed,
        resting = Color.Transparent,
        pressedColor = Eta.colors.foreground.copy(alpha = EtaAlpha.pressed),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .sizeIn(minHeight = EtaDimens.touchTarget)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onToggle,
            )
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .background(pressedColor)
            .padding(horizontal = EtaSpacing.xxs * 7, vertical = EtaSpacing.xxs * 11 / 2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EtaText(
            text = if (expanded) {
                stringResource(R.string.sites_card_collapse)
            } else {
                stringResource(R.string.sites_card_expand_more, remaining)
            },
            style = Eta.typography.caption1,
            color = Eta.colors.mutedForeground,
        )
        Spacer(Modifier.width(EtaSpacing.xxs * 2))
        EtaIcon(
            icon = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = Eta.colors.mutedForeground,
            modifier = Modifier.size(EtaSpacing.xxs * 8),
        )
    }
}

@Composable
private fun CardRowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.xxs * 7)
            .height(EtaDimens.border)
            .background(Eta.colors.divider),
    )
}

/**
 * 打开卡片条目里的链接。
 *
 * 只放行 http(s)：卡片数据来自站点接口，不能拿任意 scheme 去拉起别的应用。
 * 失败一律给 Toast——点了没反应是最难排查的一种"坏"。
 */
private fun openCardLink(context: android.content.Context, link: String) {
    val uri = runCatching { android.net.Uri.parse(link) }.getOrNull()
    val scheme = uri?.scheme?.lowercase()
    if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
        Toast.makeText(context, context.getString(R.string.ui_misc_cannot_open_link), Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, uri).apply {
                addCategory(android.content.Intent.CATEGORY_BROWSABLE)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    } catch (_: android.content.ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.ui_misc_no_browser_for_link), Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, context.getString(R.string.ui_misc_cannot_open_link), Toast.LENGTH_SHORT).show()
    }
}

private fun decode(command: String?): JSONObject? {
    if (command.isNullOrBlank()) return null
    val json = runCatching { JSONObject(command) }.getOrNull() ?: return null
    return if (json.optString("kind") == SiteCardEnvelope.KIND) json else null
}
