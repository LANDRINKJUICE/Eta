package io.github.mangi.eta.ui.screens.capabilities

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.repository.WebToolsSettingsRepository
import io.github.mangi.eta.ui.components.rememberDraftTextFieldState
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaActionTextField
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaField
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaSecureTextField
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextArea
import io.github.mangi.eta.ui.design.components.EtaTextField
import io.github.mangi.eta.ui.design.components.rememberEtaPressScale
import java.util.Date

@Composable
internal fun CapabilityKind.hue(): Color = Eta.colors.brandForeground

internal val CapabilityKind.icon: ImageVector
    get() = when (this) {
        CapabilityKind.Search -> Icons.Rounded.Search
        CapabilityKind.Read -> Icons.Rounded.Article
        CapabilityKind.Image -> Icons.Rounded.Image
    }

/** 站点格不走二级页，色相和图标单独放在这里，不为它造一个能力枚举项。 */
@Composable
internal fun SitesHue(): Color = Eta.colors.brandForeground

/** 行尾状态标签的四种外观：灰字、告警色字、成功色字、胶囊。 */
internal enum class CapabilityTagStyle { Muted, Warning, Success, Chip }

/** 二级页分组容器：沿用 EtaCard 的分组卡与发丝线。 */
@Composable
internal fun CapabilityGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    EtaCard(modifier = modifier, content = content)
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
    EtaInfoItem(
        title = title,
        summary = summary.ifBlank { null },
        enabled = true,
        onClick = onClick,
        modifier = modifier
            .background(if (selected) hue.copy(alpha = 0.06f) else Eta.colors.card)
            .then(if (showDivider) Modifier.padding(top = EtaDimens.border) else Modifier),
        startAction = {
            Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                CapabilityRadio(selected = selected, hue = hue)
            }
        },
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (tag != null) {
                    CapabilityTag(text = tag, style = tagStyle)
                }
                if (chevron) {
                    val chevronInteraction = remember { MutableInteractionSource() }
                    val chevronPressed by chevronInteraction.collectIsPressedAsState()
                    val chevronScale = rememberEtaPressScale(chevronPressed)
                    Box(
                        modifier = Modifier
                            .size(EtaDimens.touchTarget)
                            .clip(EtaShapes.medium)
                            .clickable(
                                interactionSource = chevronInteraction,
                                indication = null,
                                onClickLabel = title,
                                onClick = onChevronClick ?: onClick,
                            )
                            .semantics { contentDescription = title },
                        contentAlignment = Alignment.Center,
                    ) {
                        EtaIcon(
                            icon = Icons.Rounded.ChevronRight,
                            tint = Eta.colors.mutedForeground,
                            size = EtaDimens.iconSmall,
                            // 缩放放在内层图标：外层 48dp 热区不跟着缩。
                            modifier = Modifier.graphicsLayer {
                                scaleX = chevronScale
                                scaleY = chevronScale
                            },
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun CapabilityTag(text: String, style: CapabilityTagStyle) {
    val variant = when (style) {
        CapabilityTagStyle.Muted -> EtaBadgeVariant.Secondary
        CapabilityTagStyle.Warning -> EtaBadgeVariant.Warning
        CapabilityTagStyle.Success -> EtaBadgeVariant.Success
        CapabilityTagStyle.Chip -> EtaBadgeVariant.Default
    }
    EtaBadge(text = text, variant = variant)
}

@Composable
internal fun CapabilityAddRow(
    hue: Color,
    text: String,
    showDivider: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EtaInfoItem(
        title = text,
        enabled = true,
        onClick = onClick,
        modifier = modifier
            .background(Eta.colors.card)
            .then(if (showDivider) Modifier.padding(top = EtaDimens.border) else Modifier),
        startAction = {
            Box(modifier = Modifier.padding(end = EtaSpacing.m)) {
                EtaIcon(icon = Icons.Rounded.Add, tint = hue, size = EtaDimens.icon)
            }
        },
    )
}

/** 保存 / 测试 / 删除共用 loading 态；变体与排列由调用点决定，避免各处再叠一层进度圈。 */
@Composable
private fun CapabilityActionButton(
    text: String,
    busy: Boolean,
    enabled: Boolean,
    variant: EtaButtonVariant,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loadingText: String? = null,
) {
    EtaButton(
        text = text,
        onClick = onClick,
        enabled = enabled && !busy,
        variant = variant,
        loading = busy,
        loadingText = loadingText ?: text,
        fillWidth = true,
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CapabilityTestButton(
    text: String,
    testing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loadingText: String? = null,
) {
    // 测试连接是次要动作：描边。主色要留给真正写盘的那一下。
    CapabilityActionButton(
        text = text,
        busy = testing,
        enabled = enabled,
        variant = EtaButtonVariant.Outline,
        loadingText = loadingText,
        onClick = onClick,
        modifier = modifier,
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CapabilitySaveButton(
    hue: Color,
    text: String,
    saving: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loadingText: String? = null,
) {
    CapabilityActionButton(
        text = text,
        busy = saving,
        enabled = enabled,
        variant = EtaButtonVariant.Primary,
        loadingText = loadingText,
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
        text = text,
        busy = saving,
        enabled = enabled,
        variant = EtaButtonVariant.Destructive,
        onClick = onClick,
        modifier = modifier,
    )
}

/** 接口行的标题：没起名就按数据层的规则退回 host，空标签在列表里就是一格空白。 */
internal fun CustomEndpoint.displayName(): String = WebToolsSettingsRepository.endpointName(this)

/** 失败与告警必须一眼看见：语义底色 + 文字，不塞进页脚小字。 */
@Composable
internal fun CapabilityNotice(
    text: String,
    tone: EtaInfoTone,
    modifier: Modifier = Modifier,
) {
    EtaInfoBar(
        text = text,
        tone = tone,
        icon = when (tone) {
            EtaInfoTone.Info -> Icons.Rounded.Info
            EtaInfoTone.Success -> Icons.Rounded.CheckCircle
            EtaInfoTone.Warning -> Icons.Rounded.Warning
            EtaInfoTone.Danger -> Icons.Rounded.ErrorOutline
        },
        modifier = modifier,
    )
}

/** 详情页分组容器里的统一内边距与间距：字段不再各自算位置。 */
@Composable
internal fun CapabilityFormColumn(
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(EtaSpacing.l),
        verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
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
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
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
    val state = rememberDraftTextFieldState(value, onChange)
    EtaField(
        label = label,
        modifier = modifier.fillMaxWidth(),
    ) {
        if (singleLine) {
            if (mono) {
                EtaActionTextField(
                    state = state,
                    label = label,
                    placeholder = placeholder.orEmpty(),
                    minHeight = EtaDimens.touchTarget,
                    textStyle = Eta.typography.code,
                )
            } else {
                EtaTextField(
                    state = state,
                    label = label,
                    placeholder = placeholder.orEmpty(),
                    minHeight = EtaDimens.touchTarget,
                )
            }
        } else {
            if (mono) {
                CapabilityMonospaceTextArea(state = state, placeholder = placeholder.orEmpty())
            } else {
                EtaTextArea(
                    state = state,
                    label = placeholder.orEmpty(),
                )
            }
        }
    }
}

/** 等宽多行输入：EtaTextArea 没有 textStyle 入口，这里只在能力页保留同一套边框/焦点形态。 */
@Composable
private fun CapabilityMonospaceTextArea(
    state: TextFieldState,
    placeholder: String,
) {
    val colors = Eta.colors
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = EtaDimens.textAreaMinHeight, max = EtaDimens.textAreaMaxHeight)
            .clip(EtaShapes.medium)
            .background(colors.background)
            .border(EtaDimens.border, if (focused) colors.ring else colors.input, EtaShapes.medium)
            .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
        contentAlignment = Alignment.TopStart,
    ) {
        if (state.text.isEmpty()) {
            EtaText(
                text = placeholder,
                style = Eta.typography.body1,
                color = colors.mutedForeground,
                maxLines = 1,
            )
        }
        BasicTextField(
            state = state,
            lineLimits = TextFieldLineLimits.Default,
            textStyle = Eta.typography.code.copy(color = colors.foreground),
            cursorBrush = SolidColor(colors.brandCompound),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = placeholder }
                .onFocusChanged { focused = it.isFocused },
        )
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
    val state = rememberDraftTextFieldState(value, onChange)
    var visible by rememberSaveable(label) { mutableStateOf(false) }
    EtaField(
        label = label,
        description = placeholder,
        modifier = modifier.fillMaxWidth(),
    ) {
        EtaSecureTextField(
            state = state,
            label = label,
            visible = visible,
            onVisibleChange = { visible = it },
        )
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
    EtaField(label = label, modifier = modifier.fillMaxWidth()) {
        EtaNavItem(title = value, onClick = onClick)
    }
}

@Composable
internal fun CapabilityResultCard(
    result: CapabilityTestResult,
    sourceLabel: String,
    testedAtEpochMs: Long,
    hint: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val testedAt = remember(testedAtEpochMs, context) {
        val date = Date(testedAtEpochMs)
        // 日期与时间都按系统设置（12/24 小时制、当前语言）排；写死"刚刚"会把旧结果说成新的。
        "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
    }
    EtaCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
        ) {
            EtaIcon(
                icon = if (result.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                size = EtaDimens.icon,
            )
            EtaBadge(
                text = stringResource(if (result.ok) R.string.capability_test_success else R.string.capability_test_failed),
                variant = if (result.ok) EtaBadgeVariant.Success else EtaBadgeVariant.Warning,
            )
            EtaText(
                text = testedAt,
                style = Eta.typography.caption1.copy(textAlign = TextAlign.End),
                color = Eta.colors.mutedForeground,
                modifier = Modifier.weight(1f),
            )
        }
        CapabilityMetricRow(
            label = stringResource(R.string.capability_kv_source),
            value = sourceLabel,
        )
        result.metrics.forEach { metric ->
            CapabilityMetricRow(label = stringResource(metric.keyRes), value = metric.value)
        }
        result.preview?.let { preview ->
            EtaText(
                text = preview,
                style = Eta.typography.code,
                color = Eta.colors.mutedForeground,
                modifier = Modifier
                    .padding(start = EtaSpacing.l, end = EtaSpacing.l, top = EtaSpacing.s, bottom = EtaSpacing.l)
                    .fillMaxWidth()
                    .clip(EtaShapes.medium)
                    .background(Eta.colors.muted)
                    .border(EtaDimens.border, Eta.colors.borderSubtle, EtaShapes.medium)
                    .padding(horizontal = EtaSpacing.m, vertical = EtaSpacing.s),
            )
        }
        hint?.let { text ->
            EtaText(
                text = text,
                style = Eta.typography.caption1,
                color = Eta.colors.mutedForeground,
                modifier = Modifier.padding(
                    start = EtaSpacing.l,
                    end = EtaSpacing.l,
                    top = EtaSpacing.s,
                    bottom = EtaSpacing.l,
                ),
            )
        }
    }
}

@Composable
private fun CapabilityMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.m),
    ) {
        EtaText(
            text = label,
            style = Eta.typography.caption1,
            color = Eta.colors.mutedForeground,
            modifier = Modifier.weight(1f),
        )
        EtaText(
            text = value,
            style = Eta.typography.caption1,
            color = Eta.colors.foreground,
            modifier = Modifier.weight(2f),
        )
    }
}

/** 联网能力行：安静的单行列表（图标 + 名称/来源 + 状态 + chevron），不用整块彩色卡片。 */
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
    EtaNavItem(
        title = name,
        summary = source,
        onClick = onClick,
        modifier = modifier,
        startAction = {
            Box(
                modifier = Modifier
                    .padding(end = EtaSpacing.m)
                    .size(EtaSpacing.xxxl)
                    .clip(EtaShapes.medium)
                    .background(Eta.colors.primarySubtle),
                contentAlignment = Alignment.Center,
            ) {
                EtaIcon(
                    icon = icon,
                    tint = if (stateWarn) Eta.colors.warning else hue,
                    size = EtaDimens.icon,
                )
            }
        },
        endActions = {
            EtaBadge(
                text = state,
                variant = if (stateWarn) EtaBadgeVariant.Warning else EtaBadgeVariant.Secondary,
            )
        },
    )
}

@Composable
private fun CapabilityRadio(selected: Boolean, hue: Color) {
    Box(
        modifier = Modifier
            .size(EtaDimens.checkboxSize)
            .border(
                width = EtaDimens.border,
                color = if (selected) hue else Eta.colors.mutedForeground,
                shape = EtaShapes.full,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(EtaSpacing.xs)
                    .clip(EtaShapes.full)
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
    CapabilityError.SiteNotBound -> stringResource(R.string.capability_test_site_not_bound)
    CapabilityError.Unexpected -> stringResource(R.string.capability_error_failed, detail.orEmpty())
}
