package io.github.mangi.eta.ui.screens.capabilities

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import java.util.Date
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.glass.Add
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val CapabilityKind.hue: Color
    get() = when (this) {
        CapabilityKind.Search -> Color(122, 167, 255)
        CapabilityKind.Read -> Color(95, 208, 192)
        CapabilityKind.Image -> Color(183, 156, 255)
    }

internal val CapabilityKind.icon: ImageVector
    get() = when (this) {
        CapabilityKind.Search -> Icons.Rounded.Search
        CapabilityKind.Read -> Icons.Rounded.Article
        CapabilityKind.Image -> Icons.Rounded.Image
    }

/** 站点格不走二级页，色相和图标单独放在这里，不为它造一个能力枚举项。 */
internal val SitesHue: Color = Color(240, 184, 110)

/** 二级页分组容器：26dp 圆角 + 1dp 描边；分隔线内缩由每行自己画。 */
@Composable
internal fun CapabilityGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outline.copy(alpha = 0.06f), RoundedCornerShape(26.dp)),
        content = content,
    )
}

/** 单选 / 站点行：选中态只染色该行，分隔线从单选点右侧开始。 */
@Composable
internal fun CapabilityRow(
    selected: Boolean,
    hue: Color,
    title: String,
    summary: String,
    showDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
    tagColor: Color = Color.Unspecified,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selected) hue.copy(alpha = 0.055f) else Color.Transparent),
    ) {
        if (showDivider) CapabilityDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            CapabilityRadio(selected = selected, hue = hue)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp, fontWeight = FontWeight.W600),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (tag != null) {
                Text(
                    text = tag,
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                    color = tagColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun CapabilityAddRow(
    hue: Color,
    text: String,
    showDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (showDivider) CapabilityDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Icon(
                imageVector = MiuixIcons.Glass.Add,
                contentDescription = null,
                tint = hue,
                modifier = Modifier.size(19.dp),
            )
            Text(
                text = text,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.W500),
                color = hue,
            )
        }
    }
}

/**
 * 接口列表的一行：点行只把这份载入表单，行尾胶囊才写盘。
 *
 * 单选圆点只有 19dp，单当年控件点击目标太窄；而且"点行 = 切到它"会让人在只想看一眼备用接口时
 * 把它切上去。"编辑"和"设为生效"分成两个目标，点行时就不用猜意图。
 */
@Composable
internal fun CapabilityEndpointRow(
    hue: Color,
    title: String,
    summary: String,
    showDivider: Boolean,
    active: Boolean,
    onClick: (() -> Unit)?,
    onActivate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (active) hue.copy(alpha = 0.055f) else Color.Transparent),
    ) {
        // 这行没有圆点，分隔线跟着文字起点走；沿用 52dp 会凭空缩进一截。
        if (showDivider) CapabilityDivider(start = 18.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp, fontWeight = FontWeight.W600),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary.isNotEmpty()) {
                    Text(
                        text = summary,
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            when {
                active -> Text(
                    text = stringResource(R.string.capability_endpoint_active_tag),
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp, fontWeight = FontWeight.W600),
                    color = hue,
                    maxLines = 1,
                )

                onActivate != null -> EndpointActivateChip(hue = hue, onClick = onActivate)
            }
        }
    }
}

/** 行尾「设为生效」：胶囊比文字宽出一圈，点击区域撑到 28dp 高，别让手指去够一行小字。 */
@Composable
private fun EndpointActivateChip(hue: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(hue.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .heightIn(min = 28.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.capability_endpoint_activate),
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp, fontWeight = FontWeight.W600),
            color = hue,
            maxLines = 1,
        )
    }
}

/** 表单里的次要动作（还原之类）：小号文字按钮，点击区域同样不缩到 24dp 以下。 */
@Composable
internal fun CapabilityInlineAction(
    text: String,
    hue: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .heightIn(min = 28.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 13.sp, fontWeight = FontWeight.W600),
            color = hue,
            maxLines = 1,
        )
    }
}

@Composable
internal fun CapabilityTestButton(
    hue: Color,
    text: String,
    testing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CapabilityActionButton(
        hue = hue,
        text = text,
        busy = testing,
        enabled = true,
        icon = Icons.Rounded.ArrowForward,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 保存与测试连接共用同一套按钮骨架，只有图标和忙碌态不同。 */
@Composable
internal fun CapabilitySaveButton(
    hue: Color,
    text: String,
    saving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CapabilityActionButton(
        hue = hue,
        text = text,
        busy = saving,
        enabled = enabled,
        icon = Icons.Rounded.Save,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 删除与保存并排：同一个骨架，换图标和配色（传 error 色）就够，不另造一种按钮。 */
@Composable
internal fun CapabilityDeleteButton(
    hue: Color,
    text: String,
    saving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CapabilityActionButton(
        hue = hue,
        text = text,
        busy = saving,
        enabled = enabled,
        icon = Icons.Rounded.Delete,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 接口行的标题：没起名就按数据层的规则退回 host，空标签在列表里就是一格空白。 */
internal fun CustomEndpoint.displayName(): String = WebToolsSettingsRepository.endpointName(this)

/**
 * 接口行的摘要只要 host + path。
 *
 * 整条地址带占位符（`?q={{query}}`）与查询串，整行显示会被省略号吃光，host 反而看不见。
 */
internal fun CustomEndpoint.displaySummary(): String {
    val raw = url.trim()
    if (raw.isEmpty()) return raw
    return raw.substringAfter("://")
        .substringBefore('?')
        .substringBefore('#')
        .trimEnd('/')
}

@Composable
private fun CapabilityActionButton(
    hue: Color,
    text: String,
    busy: Boolean,
    enabled: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(hue.copy(alpha = if (enabled) 0.14f else 0.06f))
            .clickable(enabled = enabled && !busy, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            InfiniteProgressIndicator(size = 17.dp)
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = hue,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.button.copy(fontSize = 15.sp, fontWeight = FontWeight.W600),
            color = if (enabled) hue else hue.copy(alpha = 0.5f),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** 失败与告警必须一眼看见：色点 + 文字进带描边的容器，不塞进页脚小字。 */
@Composable
internal fun CapabilityNotice(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(26.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp, lineHeight = 19.2.sp),
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

/** 表单控件在 26dp 分组容器里的统一内边距与间距，字段不再各自算位置。 */
@Composable
internal fun CapabilityFormColumn(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun CapabilityResultCard(
    result: CapabilityTestResult,
    sourceLabel: String,
    testedAtEpochMs: Long,
    hint: String?,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val line = colors.outline.copy(alpha = 0.06f)
    val context = LocalContext.current
    val testedAt = remember(testedAtEpochMs, context) {
        val date = Date(testedAtEpochMs)
        // 日期与时间都按系统设置（12/24 小时制、当前语言）排；写死"刚刚"会把旧结果说成新的。
        "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.surfaceContainer)
            .border(1.dp, line, RoundedCornerShape(26.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (result.ok) StatusSuccess else StatusWarning),
            )
            Text(
                text = stringResource(if (result.ok) R.string.capability_test_success else R.string.capability_test_failed),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp, fontWeight = FontWeight.W600),
                color = colors.onSurface,
            )
            Text(
                text = testedAt,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                color = colors.disabledOnSecondaryVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(line))
        CapabilityMetricRow(
            label = stringResource(R.string.capability_kv_source),
            value = sourceLabel,
        )
        result.metrics.forEach { metric ->
            CapabilityMetricRow(label = stringResource(metric.keyRes), value = metric.value)
        }
        result.preview?.let { preview ->
            Text(
                text = preview,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 11.sp,
                    fontFamily = EtaMonospace,
                    lineHeight = 17.6.sp,
                ),
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.background)
                    .border(1.dp, line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 13.dp, vertical = 11.dp),
            )
        }
        hint?.let { text ->
            Text(
                text = text,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp, lineHeight = 19.2.sp),
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun CapabilityMetricRow(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
            color = colors.disabledOnSecondaryVariant,
            modifier = Modifier.width(52.dp),
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
            color = colors.onSurface,
        )
    }
}

/** 宫格：光晕画在 tile 自己的裁剪里，既贴原型右上角，也不会越界压到邻格。 */
@Composable
internal fun CapabilityTile(
    hue: Color,
    icon: ImageVector,
    name: String,
    source: String,
    state: String,
    stateWarn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier = modifier
            .height(176.dp)
            .clip(shape)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outline.copy(alpha = 0.06f), shape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 34.dp, y = (-34).dp)
                .size(132.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(hue.copy(alpha = 0.20f), Color.Transparent),
                    ),
                ),
        )
        // 光晕贴着 tile 外沿放，文字和图标另走一层 18dp 内边距，两者互不影响。
        Box(modifier = Modifier.matchParentSize().padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = hue,
                    modifier = Modifier.size(26.dp),
                )
                Text(
                    text = state,
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                    color = if (stateWarn) StatusWarning else colors.disabledOnSecondaryVariant,
                    maxLines = 1,
                )
            }
            Column(modifier = Modifier.align(Alignment.BottomStart)) {
                Text(
                    text = name,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 17.5.sp, fontWeight = FontWeight.W600),
                    color = colors.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = source,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 2,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
    }
}

@Composable
internal fun CapabilityDivider(start: Dp = 52.dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = start)
            .height(1.dp)
            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.06f)),
    )
}

@Composable
private fun CapabilityRadio(selected: Boolean, hue: Color) {
    val colors = MiuixTheme.colorScheme
    Box(
        modifier = Modifier
            .size(19.dp)
            .border(
                1.5.dp,
                if (selected) hue else colors.onSurface.copy(alpha = 0.2f),
                CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(hue),
            )
        }
    }


}

/**
 * 内置 / DeepSeek / 自定义合并成一行「接口」，在这里横向选。
 * 以前四行单选把同一个决定拆成四行，屏幕要多滚一屏，切换还要来回点。
 */
@Composable
internal fun CapabilityEndpointBlock(
    hue: Color,
    title: String,
    summary: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    showDivider: Boolean,
    warning: String? = null,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        if (showDivider) CapabilityDivider()
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.5.sp, fontWeight = FontWeight.W600),
                color = colors.onSurface,
            )
            Text(
                text = summary,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 3.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) hue.copy(alpha = 0.16f) else colors.surfaceContainerHighest.copy(alpha = 0.45f))
                            .clickable { onSelect(index) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MiuixTheme.textStyles.footnote1.copy(
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.W600 else FontWeight.W500,
                            ),
                            color = if (selected) hue else colors.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (warning != null) {
                Text(
                    text = warning,
                    style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                    color = StatusWarning,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}
