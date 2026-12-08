package io.github.mangi.eta.ui.components.chat

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
                // 右侧留白平衡视觉，同时避免文字贴到屏幕边缘。
                Box(modifier = Modifier.size(width = 4.dp, height = 1.dp))
            }
        }

        when {
            message.status == ToolActivityStatusUi.Failed -> Text(
                text = message.resultSummary ?: "站点请求失败",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )

            imagePaths.isEmpty() -> TextRows(visual, message)

            // 多条结果改成横向翻页：一屏一张大图，右侧露出下一张的边缘提示可以滑。
            // 竖着堆 20 张会把会话拉得极长，翻页能一屏看清一条。
            imagePaths.size > 1 -> SiteImagePager(
                visual = visual.filter { it.imagePath != null },
                imagePaths = imagePaths,
                messageId = message.id,
            )

            else -> {
                val previewer = LocalChatImagePreviewer.current
                val item = visual.first { it.imagePath == imagePaths.first() }
                SiteImageCard(
                    imagePath = imagePaths.first(),
                    item = item.item,
                    link = item.item.optString("link").takeIf { it.isNotBlank() },
                    onClick = {
                        previewer?.open(
                            images = imagePaths,
                            initialIndex = 0,
                            groupKey = message.id,
                            sourceCornerRadius = 18.dp,
                        )
                    },
                )
            }
        }
    }
}

private data class VisualItem(val item: JSONObject, val imagePath: String?)

/**
 * 多条结果的横向翻页卡片。
 *
 * 设计取舍：
 * - **一屏一张**，宽度占满卡片，右侧留 20dp 让下一张露一条边——不用箭头也知道能滑；
 * - **底部指示点**最多画 8 个，再多就退化成"3 / 20"的计数，避免一排点变成噪音；
 * - **每条自带标题/作者/热度**，压在图片底部渐变里，翻到哪条看哪条，不用上下对照；
 * - 点图开全屏预览，右下角可存图或跳转原页。
 */
@Composable
private fun SiteImagePager(
    visual: List<VisualItem>,
    imagePaths: List<String>,
    messageId: String,
) {
    val pagerState = rememberPagerState(pageCount = { imagePaths.size })
    val previewer = LocalChatImagePreviewer.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 10.dp,
            // 对称留白：原来只在右侧留 20dp，最后一张会顶到边缘，圆角被裁掉。
            // 现在左右各留一点，卡片看起来是"浮"在页面上的。
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val item = visual.getOrNull(page)?.item ?: return@HorizontalPager
            // 非当前页稍微缩一点、暗一点，翻页时的层次更清楚。
            val selected = pagerState.currentPage == page
            SiteImageCard(
                imagePath = imagePaths[page],
                item = item,
                link = item.optString("link").takeIf { it.isNotBlank() },
                modifier = Modifier.alpha(if (selected) 1f else 0.72f),
                onClick = {
                    previewer?.open(
                        images = imagePaths,
                        initialIndex = page,
                        groupKey = messageId,
                        sourceCornerRadius = 18.dp,
                    )
                },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (imagePaths.size <= 8) {
                // 少于一屏能画下的数量：用点表示，当前页的点拉长成短横。
                repeat(imagePaths.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(width = if (active) 16.dp else 5.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.32f),
                            ),
                    )
                }
            } else {
                // 太多就不画点：一排小点会变成噪音，用计数更清楚。
                Text(
                    text = "${pagerState.currentPage + 1} / ${imagePaths.size}",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

/** 带图条目：大图 + 底部信息 + 保存/打开按钮。 */
@Composable
private fun SiteImageCard(
    imagePath: String,
    item: JSONObject,
    link: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val bitmap = rememberChatImageBitmap(imagePath, maxDimensionPx = 1600)
    val title = item.optString("title")
    val subtitle = item.optString("subtitle")
    val meta = item.optString("meta")
    val metaLine = listOfNotNull(
        subtitle.takeIf { it.isNotBlank() },
        meta.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(20.dp), clip = false)
            .clip(RoundedCornerShape(20.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .border(
                width = 1.dp,
                color = MiuixTheme.colorScheme.outline.copy(alpha = 0.10f),
                shape = RoundedCornerShape(20.dp),
            )
            .clickable(onClick = onClick),
    ) {
        // 图区固定 16:9。原来按每张图自己的比例，卡片高矮不一，翻页时整个列表都在跳。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = title.ifBlank { null },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        // 信息区放在图**下方**：原来压在图上，标题和按钮抢同一块地方，必然重叠。
        if (title.isNotBlank() || metaLine.isNotBlank() || !link.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            // 标题用 body1 而不是 body2：图片占了大半张卡，标题再小就撑不住。
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // 操作按钮和信息同一行右对齐，永远不会压到文字。
                if (!link.isNullOrBlank()) {
                    CardActionButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { openCardLink(context, link) },
                    )
                }
                CardActionButton(
                    icon = Icons.Rounded.Download,
                    enabled = !saving,
                    onClick = {
                        if (saving) return@CardActionButton
                        saving = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                GeneratedImageStore.saveToSystemGallery(context, imagePath).isSuccess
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
            }
        }
    }
}

/** 信息区里的操作按钮：贴在卡片表面上，所以用弱色底而不是压在图上时的半透明黑。 */
@Composable
private fun CardActionButton(
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .padding(start = 6.dp)
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MiuixTheme.colorScheme.onSurfaceVariantSummary
            } else {
                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.38f)
            },
            modifier = Modifier.size(20.dp),
        )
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
                    CardActionButton(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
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