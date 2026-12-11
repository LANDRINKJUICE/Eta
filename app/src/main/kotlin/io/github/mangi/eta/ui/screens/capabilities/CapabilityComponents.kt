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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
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
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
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

/** 行尾状态标签的四种外观：灰字、告警色字、成功色字、胶囊。 */
internal enum class CapabilityTagStyle { Muted, Warning, Success, Chip }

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

/**
 * 来源行 / 站点行：圆点 + 名称 + 一行事实 + 状态标签，行尾可选箭头。
 *
 * 点行等于"立刻切到它"；箭头是另一个目标（进详情页改它），所以它单独可点，
 * 不然想改配置的人会被切来源打断。
 */
@Composable
internal fun CapabilitySourceRow(
    hue: Color,
    title: String,
    summary: String,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String? = null,
    tagStyle: CapabilityTagStyle = CapabilityTagStyle.Muted,
    chevron: Boolean = false,
    onChevronClick: (() -> Unit)? = null,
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
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CapabilityRadio(selected = selected, hue = hue)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.W600),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (summary.isNotEmpty()) {
                    Text(
                        text = summary,
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (tag != null) {
                CapabilityTag(text = tag, style = tagStyle, hue = hue)
            }
            if (chevron) {
                CapabilityChevron(
                    onClick = onChevronClick ?: onClick,
                    contentDescription = title,
                )
            }
        }
    }
}

@Composable
private fun CapabilityTag(text: String, style: CapabilityTagStyle, hue: Color) {
    val colors = MiuixTheme.colorScheme
    if (style == CapabilityTagStyle.Chip) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(11.dp))
                .background(hue.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp, fontWeight = FontWeight.W600),
                color = hue,
                maxLines = 1,
            )
        }
        return
    }
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
        color = when (style) {
            CapabilityTagStyle.Warning -> StatusWarning
            CapabilityTagStyle.Success -> StatusSuccess
            else -> colors.disabledOnSecondaryVariant
        },
        maxLines = 1,
    )
}

/** 行尾箭头：点击区域撑到 30dp，箭头本身只有 15sp，不给手指出难题。 */
@Composable
private fun CapabilityChevron(onClick: () -> Unit, contentDescription: String) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .clickable(onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "›",
            style = MiuixTheme.textStyles.body1.copy(fontSize = 17.sp),
            color = MiuixTheme.colorScheme.disabledOnSecondaryVariant,
            modifier = Modifier.padding(bottom = 2.dp),
        )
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
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = MiuixIcons.Glass.Add,
                contentDescription = null,
                tint = hue,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MiuixTheme.textStyles.body1.copy(fontSize = 14.5.sp, fontWeight = FontWeight.W600),
                color = hue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 保存 / 测试 / 删除共用一套按钮骨架，只有配色不同：设计稿里三处都是同尺寸的文字胶囊。 */
@Composable
private fun CapabilityActionButton(
    tint: Color,
    text: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(tint.copy(alpha = if (enabled) 0.12f else 0.06f))
            .border(1.dp, tint.copy(alpha = if (enabled) 0.22f else 0.10f), RoundedCornerShape(23.dp))
            .clickable(enabled = enabled && !busy, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (busy) {
            InfiniteProgressIndicator(size = 17.dp)
        } else {
            Text(
                text = text,
                style = MiuixTheme.textStyles.button.copy(fontSize = 15.sp, fontWeight = FontWeight.W600),
                color = if (enabled) tint else tint.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
internal fun CapabilityTestButton(
    text: String,
    testing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CapabilityActionButton(
        // 测试连接是次要动作：灰底。主色要留给真正写盘的那一下。
        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        text = text,
        busy = testing,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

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
        tint = hue,
        text = text,
        busy = saving,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun CapabilityDeleteButton(
    text: String,
    saving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CapabilityActionButton(
        tint = StatusError,
        text = text,
        busy = saving,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 接口行的标题：没起名就按数据层的规则退回 host，空标签在列表里就是一格空白。 */
internal fun CustomEndpoint.displayName(): String = WebToolsSettingsRepository.endpointName(this)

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
            .clip(RoundedCornerShape(18.dp))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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

/** 详情页分组容器里的统一内边距与间距：字段不再各自算位置。 */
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

/**
 * 两列字段行。
 *
 * 单独一个字段时右列留空，否则它会跟自己并排的那一列争宽度，看起来像被拉成整行。
 */
@Composable
internal fun CapabilityFieldRow(
    first: @Composable () -> Unit,
    second: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) { first() }
        Box(modifier = Modifier.weight(1f)) {
            if (second != null) second()
        }
    }
}

/**
 * 详情页的一个输入格：标签在框外上方，框内只有值。
 *
 * 留空表示"用默认值"的字段把默认值放进 [placeholder]，界面不再另写一句解释。
 */
@Composable
internal fun CapabilityField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    mono: Boolean = false,
    singleLine: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
            color = colors.disabledOnSecondaryVariant,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 5.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(colors.surfaceContainerHighest)
                .border(1.dp, colors.outline.copy(alpha = 0.05f), RoundedCornerShape(13.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (value.isEmpty() && placeholder != null) {
                Text(
                    text = placeholder,
                    style = fieldStyle(colors.onSurface, mono),
                    color = colors.disabledOnSecondaryVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                state = rememberDraftTextFieldState(value, onChange),
                textStyle = fieldStyle(colors.onSurface, mono),
                cursorBrush = SolidColor(colors.primary),
                lineLimits = if (singleLine) {
                    TextFieldLineLimits.SingleLine
                } else {
                    TextFieldLineLimits.MultiLine(maxHeightInLines = 3)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 密钥格：默认遮住，输入框高度与普通字段一致。 */
@Composable
internal fun CapabilitySecretField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
            color = colors.disabledOnSecondaryVariant,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 5.dp),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(colors.surfaceContainerHighest)
                .border(1.dp, colors.outline.copy(alpha = 0.05f), RoundedCornerShape(13.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (value.isEmpty() && placeholder != null) {
                Text(
                    text = placeholder,
                    style = fieldStyle(colors.onSurface, mono = true),
                    color = colors.disabledOnSecondaryVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicSecureTextField(
                state = rememberDraftTextFieldState(value, onChange),
                textStyle = fieldStyle(colors.onSurface, mono = true),
                cursorBrush = SolidColor(colors.primary),
                textObfuscationMode = TextObfuscationMode.Hidden,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 只在几个固定选项里选一个的字段：外观与输入格一致，点开由调用方给选择器。 */
@Composable
internal fun CapabilityChoiceField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
            color = colors.disabledOnSecondaryVariant,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 5.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(colors.surfaceContainerHighest)
                .border(1.dp, colors.outline.copy(alpha = 0.05f), RoundedCornerShape(13.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = value,
                style = fieldStyle(colors.onSurface, mono = false),
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "›",
                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
                color = colors.disabledOnSecondaryVariant,
            )
        }
    }
}

@Composable
private fun fieldStyle(color: Color, mono: Boolean): TextStyle {
    val base = MiuixTheme.textStyles.body2.copy(
        fontSize = if (mono) 12.5.sp else 13.5.sp,
        color = color,
        lineHeight = 19.sp,
    )
    if (!mono) return base
    return base.copy(fontFamily = EtaMonospace)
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

/** 分隔线从圆点右侧开始（18dp 内边距 + 18dp 圆点 + 12dp 间距）。 */
@Composable
internal fun CapabilityDivider(start: Dp = 48.dp) {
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
            .size(18.dp)
            .border(
                width = 1.5.dp,
                color = if (selected) hue else colors.onSurface.copy(alpha = 0.24f),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(hue),
            )
        }
    }
}

/** 状态层只给错误码与诊断值，文案在这里按当前语言取。 */
@Composable
internal fun CapabilityFailure.text(): String = when (error) {
    CapabilityError.LoadFailed -> stringResource(R.string.capability_load_failed, detail.orEmpty())
    CapabilityError.SiteMissing -> stringResource(R.string.capability_error_site_missing)
    CapabilityError.SiteOperationMissing ->
        stringResource(R.string.capability_error_site_operation_missing, siteName.orEmpty())
    CapabilityError.CustomUrlMissing -> stringResource(R.string.capability_error_custom_url_missing)
    CapabilityError.DeepSeekKeyMissing -> stringResource(R.string.ui_misc_web_deepseek_key_required)
    CapabilityError.SiteNotBound -> stringResource(R.string.capability_test_site_not_bound)
    CapabilityError.Unexpected -> stringResource(R.string.capability_error_failed, detail.orEmpty())
}
