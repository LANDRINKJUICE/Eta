package io.github.mangi.eta.ui.components.chat

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.imagegen.GeneratedImageStore
import io.github.mangi.eta.agent.site.SiteCardEnvelope
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
        Box(modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Text(
                text = message.resultSummary ?: message.argumentsSummary.ifBlank { "站点结果" },
                style = MiuixTheme.textStyles.body2,
                color = if (message.status == ToolActivityStatusUi.Failed) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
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
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 标题不再裸露在卡片外：收进一个轻量 header，和下面的卡片成为一组。
        if (title.isNotBlank() || subtitle != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            style = MiuixTheme.textStyles.title4,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 右侧显示总条数：让人知道这是"从 N 条里抽出来看"的，不是全部。
                val total = card.optInt("total", 0)
                if (total > 0) {
                    Text(
                        text = stringResource(R.string.sites_card_total, total),
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }

        when {
            message.status == ToolActivityStatusUi.Failed -> Text(
                text = message.resultSummary ?: "站点请求失败",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )

            imagePaths.isEmpty() -> TextRows(visual, message)

            // 图集统一走"主图 + 缩略胶片"：高度恒定、不裁切、切换即时。
            else -> SiteGalleryCard(
                visual = visual.filter { it.imagePath != null },
                imagePaths = imagePaths,
                messageId = message.id,
            )
        }

        // 图片预算/缺失原因：让人知道为什么有些条目只有文字，不是静默少图。
        card.optString("image_note").takeIf { it.isNotBlank() }?.let { note ->
            Text(
                text = note,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

private data class VisualItem(val item: JSONObject, val imagePath: String?)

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

    val surfaceBg = MiuixTheme.colorScheme.surfaceContainerHigh
    val frameBg = MiuixTheme.colorScheme.surfaceContainer
    val outline = MiuixTheme.colorScheme.outline.copy(alpha = 0.10f)
    val titleColor = MiuixTheme.colorScheme.onSurface
    val metaColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val chipBg = MiuixTheme.colorScheme.surfaceContainer

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(surfaceBg)
            .border(width = 1.dp, color = outline, shape = RoundedCornerShape(20.dp))
            .padding(8.dp),
    ) {
        Box {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(frameBg),
                beyondViewportPageCount = 1,
            ) { page ->
                val path = imagePaths.getOrNull(page)
                val bitmap = rememberChatImageBitmap(path.orEmpty(), maxDimensionPx = 1024)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            previewer?.open(
                                images = imagePaths,
                                initialIndex = page,
                                groupKey = messageId,
                                sourceCornerRadius = 18.dp,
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
                                .background(Color.Black.copy(alpha = 0.22f)),
                        )
                        Image(
                            bitmap = bitmap,
                            contentDescription = title.ifBlank { null },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.matchParentSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = metaColor,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
            if (imagePaths.size > 1) {
                Text(
                    text = "${index + 1} / ${imagePaths.size}",
                    style = MiuixTheme.textStyles.footnote1,
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.38f))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                )
            }
        }

        if (title.isNotBlank() || metaLine.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MiuixTheme.textStyles.body1,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MiuixTheme.textStyles.footnote1,
                        color = metaColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (imagePaths.size > 1) {
            val strip = rememberLazyListState()
            // 记录"这次页码是胶片拖出来的"，避免主图反过来再把胶片拽回去（两边互抢会卡住）。
            var pageFromStrip by remember { mutableStateOf(-1) }
            LaunchedEffect(index) {
                if (index == pageFromStrip) {
                    pageFromStrip = -1
                    return@LaunchedEffect
                }
                if (strip.firstVisibleItemIndex != index) {
                    runCatching { strip.animateScrollToItem(index) }
                }
            }
            // 只有"手指真的在拖胶片"时才把位置同步给主图；程序触发的滚动不算，
            // 否则主图切页 → 滚胶片 → 胶片回写主图，来回跳。
            var stripDragging by remember { mutableStateOf(false) }
            LaunchedEffect(strip) {
                strip.interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is androidx.compose.foundation.interaction.DragInteraction.Start -> stripDragging = true
                        is androidx.compose.foundation.interaction.DragInteraction.Stop,
                        is androidx.compose.foundation.interaction.DragInteraction.Cancel -> {
                            stripDragging = false
                            // 松手后再对一次：惯性滑行可能停在另一张上。
                            if (interaction is androidx.compose.foundation.interaction.DragInteraction.Stop) {
                                val info = strip.layoutInfo
                                val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                                val page = info.visibleItemsInfo
                                    .minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - center) }
                                    ?.index
                                if (page != null && page != pagerState.currentPage) {
                                    pageFromStrip = page
                                    runCatching { pagerState.scrollToPage(page) }
                                }
                            }
                        }
                    }
                }
            }
            // 用视口中心那张算页码：最后几张也能被选中（firstVisibleItemIndex 到不了末尾）。
            LaunchedEffect(strip) {
                snapshotFlow {
                    if (!stripDragging || !strip.isScrollInProgress) return@snapshotFlow -1
                    val info = strip.layoutInfo
                    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                    info.visibleItemsInfo
                        .minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - center) }
                        ?.index ?: -1
                }.collect { page ->
                    if (page >= 0 && page != pagerState.currentPage) {
                        pageFromStrip = page
                        runCatching { pagerState.scrollToPage(page) }
                    }
                }
            }
            LazyRow(
                state = strip,
                flingBehavior = rememberSnapFlingBehavior(lazyListState = strip),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 1.dp),
            ) {
                items(count = imagePaths.size) { position ->
                    val selectedThumb = position == index
                    val thumbBorder by animateColorAsState(
                        targetValue = if (selectedThumb) MiuixTheme.colorScheme.primary else outline,
                    )
                    val thumb = rememberChatImageBitmap(imagePaths[position], maxDimensionPx = 160)
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(frameBg)
                            .border(
                                width = if (selectedThumb) 1.5.dp else 1.dp,
                                color = thumbBorder,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable {
                                pageFromStrip = position
                                scope.launch { pagerState.animateScrollToPage(position) }
                            },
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
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = metaColor,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ImageCardChipButton(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.sites_image_save_short),
                surfaceBg = chipBg,
                contentColor = titleColor,
                enabled = !saving && currentPath != null,
                onClick = {
                    val path = currentPath
                    if (saving || path == null) return@ImageCardChipButton
                    saving = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            GeneratedImageStore.saveToSystemGallery(context, path).isSuccess
                        }
                        saving = false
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

/** 无图条目：标题 / 副标题 / 元信息三行；有 link 时整行可点。 */
@Composable
private fun TextRows(visual: List<VisualItem>, message: ToolActivityMessageUi) {
    val context = LocalContext.current
    if (visual.isEmpty()) {
        Text(
            text = message.resultSummary ?: "没有结果",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        return
    }
    // 没有图片的条目也收进同一套卡片框架里：和图片卡保持一致的圆角、底色与描边，
    // 否则同一张卡片里一半有框一半没框，看起来像两套东西拼在一起。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .border(
                width = 1.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.10f),
                shape = RoundedCornerShape(20.dp),
            ),
    ) {
        visual.forEachIndexed { index, entry ->
            val item = entry.item
            val link = item.optString("link").takeIf { it.isNotBlank() }
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .height(1.dp)
                        .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.08f)),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (link != null) Modifier.clickable { openCardLink(context, link) } else Modifier,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item.optString("title").takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val line = listOfNotNull(
                        item.optString("subtitle").takeIf { it.isNotBlank() },
                        item.optString("meta").takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (line.isNotBlank()) {
                        Text(
                            text = line,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (link != null) {
                    ImageCardChipButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = stringResource(R.string.sites_image_open_short),
                        surfaceBg = MiuixTheme.colorScheme.surfaceContainer,
                        contentColor = MiuixTheme.colorScheme.onSurface,
                        onClick = { openCardLink(context, link) },
                    )
                }
            }
        }
    }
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