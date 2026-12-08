package io.github.mangi.eta.ui.components.chat

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
            .widthIn(max = 324.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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

        when {
            message.status == ToolActivityStatusUi.Failed -> Text(
                text = message.resultSummary ?: "站点请求失败",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )

            imagePaths.isEmpty() -> TextRows(visual, message)

            else -> {
                val previewer = LocalChatImagePreviewer.current
                val groupKey = message.id
                imagePaths.forEachIndexed { index, path ->
                    val item = visual.first { it.imagePath == path }
                    SiteImageCard(
                        imagePath = path,
                        item = item.item,
                        link = item.item.optString("link").takeIf { it.isNotBlank() },
                        onClick = {
                            previewer?.open(
                                images = imagePaths,
                                initialIndex = index,
                                groupKey = groupKey,
                                sourceCornerRadius = 18.dp,
                            )
                        },
                    )
                }
                if (card.optBoolean("truncated", false)) {
                    Text(
                        text = "只显示前 ${items?.length() ?: 0} 条，共 ${card.optInt("total", items?.length() ?: 0)} 条",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

private data class VisualItem(val item: JSONObject, val imagePath: String?)

/** 带图条目：大图 + 底部信息 + 保存/打开按钮。 */
@Composable
private fun SiteImageCard(
    imagePath: String,
    item: JSONObject,
    link: String?,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val bitmap = rememberChatImageBitmap(imagePath, maxDimensionPx = 1280)
    val ratio = remember(bitmap) {
        val w = bitmap?.width ?: 0
        val h = bitmap?.height ?: 0
        if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.6f, 1.6f) else 0.8f
    }
    val title = item.optString("title")
    val subtitle = item.optString("subtitle")
    val meta = item.optString("meta")

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratio),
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
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            // 底部渐变遮罩，保证白字在任何图上都读得清。
            if (title.isNotBlank() || subtitle.isNotBlank() || meta.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)),
                            ),
                        )
                        .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 12.dp),
                ) {
                    Column {
                        if (title.isNotBlank()) {
                            Text(
                                text = title,
                                style = MiuixTheme.textStyles.body1,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val line = listOfNotNull(
                            subtitle.takeIf { it.isNotBlank() },
                            meta.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (line.isNotBlank()) {
                            Text(
                                text = line,
                                style = MiuixTheme.textStyles.footnote1,
                                color = Color.White.copy(alpha = 0.86f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // 右下角：保存 + 打开链接（有链接才出现）
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!link.isNullOrBlank()) {
                CardCircleButton(
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = { openCardLink(context, link) },
                )
            }
            CardCircleButton(
                icon = Icons.Rounded.Download,
                enabled = !saving,
                onClick = {
                    if (saving) return@CardCircleButton
                    saving = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            GeneratedImageStore.saveToSystemGallery(context, imagePath).isSuccess
                        }
                        saving = false
                        Toast.makeText(
                            context,
                            context.getString(if (ok) R.string.sites_image_saved else R.string.sites_image_save_failed),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                },
            )
        }
    }
}

/** 图片右下角的圆形小按钮，压在图上所以用半透明黑底 + 白图标。 */
@Composable
private fun CardCircleButton(
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (enabled) 0.42f else 0.24f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(18.dp),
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        visual.forEach { entry ->
            val item = entry.item
            val link = item.optString("link").takeIf { it.isNotBlank() }
            Column(
                modifier = if (link != null) {
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { openCardLink(context, link) }
                } else {
                    Modifier.fillMaxWidth()
                },
            ) {
                item.optString("title").takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.optString("subtitle").takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.optString("meta").takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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