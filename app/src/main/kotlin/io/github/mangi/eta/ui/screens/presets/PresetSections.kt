package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.model.PresetEditorUi
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 会话预设各页共用的展示件。
 *
 * 这里只做排版，不含任何业务判断——所有"该不该显示/能不能点"都由调用方算好传进来，
 * 免得同一套规则在几个页面里各写一遍又慢慢走样。
 */

/** 卡片外边距：左右 12dp、底部 12dp，与设置页其余列表同一口径。 */
@Composable
internal fun PresetCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        content()
    }
}

/**
 * 元信息行：字数、超限提示。超限时整行转成错误色，不靠用户自己数。
 *
 * 不带内边距——它总是放在 [PresetFieldColumn]（已有 16dp）或 FooterHint 旁边，
 * 自带留白会和外层叠成两层。
 */
@Composable
internal fun PresetMetaLine(
    text: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * 无卡片列表的一行：左侧图标 · 标题，右侧可挂内容，整行可点。
 *
 * 与 Miuix 的 `BasicComponent` / `ArrowPreference` 的区别：那两个自带卡片内边距与背景，
 * 放进 LazyColumn 就是一坨一坨的卡片；这里改成扁平行 + 分割线，
 * 与画布上的列表布局一致（高度 54dp、图标 20dp、行间一条线）。
 */
@Composable
internal fun PresetNavRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PresetIcon(icon, size = 20.dp)
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** 无卡片列表里的开关行：标题在左、开关在右，与 [PresetNavRow] 同高。 */
@Composable
internal fun PresetSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 「使用预设」那一行：开关 + 一行可选说明。
 *
 * 说明只在"开了却没生效"时出现（绑定丢了、内容空了、没有会话），
 * 平时这里只有标题和开关——这是画布上定下的形态。
 */
@Composable
internal fun PresetEnableRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    notice: String?,
    onResetBinding: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.preset_enable_switch),
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (onResetBinding != null) {
                TextButton(
                    text = stringResource(R.string.preset_binding_reset_default),
                    onClick = onResetBinding,
                    minWidth = 0.dp,
                    minHeight = 32.dp,
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                )
            } else {
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
        }
        if (!notice.isNullOrBlank()) {
            Text(
                text = notice,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            )
        }
        PresetRowDivider()
    }
}

/** 行间一条线：左右留 16dp，与行的文字左边缘对齐。 */
@Composable
internal fun PresetRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
    )
}

/** 无卡片列表里的空态 / 错误行。 */
@Composable
internal fun PresetEmptyLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

/**
 * 分组标题 + 一句说明。
 *
 * 标题沿用 `SmallTitle`（Miuix 的蓝色小标题）——那是全 App 统一的分组样式，
 * 设置页、备份页、角色页都用它。**预设页不能自成一套视觉**：用户刚在设置页看过
 * 蓝色小标题，到这里突然变成暗灰正文色，会以为是没加载完或者样式坏了。
 *
 * [description] 是给"标题说不清这块该写什么"的地方补的一句话（如「它是谁」下面那句）；
 * 为空时只画标题，与普通 `SmallTitle` 完全一致。
 */
@Composable
internal fun PresetSectionHeader(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SmallTitle(text = title)
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            )
        }
    }
}

/** 卡片内的小字说明：比 FooterHint 少一层外边距，用于一组字段上方的解释。 */
@Composable
internal fun PresetInlineHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * "正在读盘"的一行。
 *
 * 存在的唯一理由是把"还没读到"和"一份都没有"分开画：两者以前都是空白，
 * 于是每次进页面第一帧都会先闪一句空态文案。转圈 + 一句话，不占内容位置。
 */
@Composable
internal fun PresetLoadingLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/**
 * 页内一次性提示。
 *
 * 之前用整张 Card 承载一行字，视觉上像多了一个分组；现在只占一行：色点 + 小字，
 * 读完自动消失。
 */
@Composable
internal fun PresetNoticeLine(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(MiuixTheme.colorScheme.primary, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

/** 超限提示：上限数字来自数据层常量，界面不另抄一份。 */
@Composable
internal fun presetOverLimitText(limit: Int, field: String? = null): String =
    if (field == null) {
        stringResource(R.string.preset_over_limit, limit)
    } else {
        stringResource(R.string.preset_over_limit_field, field, limit)
    }

/**
 * 超限字段名：顶栏只有一句提示，不说清是哪个框，用户在机制 Tab 写超了也找不到源头。
 *
 * 顺序与 [PresetEditorUi.overLimit] 的判定顺序一致，保证画出来的就是先被拦下的那个。
 */
@Composable
internal fun presetOverLimitField(editor: PresetEditorUi): String? {
    val max = PresetStore.MAX_TEXT_CHARS
    return when {
        editor.main.length > max -> stringResource(R.string.preset_field_main)
        editor.boost.length > max -> stringResource(R.string.preset_field_boost)
        editor.arms.any { it.length > max } -> stringResource(
            presetArmLabelRes(editor.arms.indexOfFirst { it.length > max }.coerceAtLeast(0)),
        )
        editor.frame.opening.length > max -> stringResource(R.string.preset_frame_opening)
        editor.frame.envelope.length > max -> stringResource(R.string.preset_frame_envelope)
        editor.frame.tail.length > max -> stringResource(R.string.preset_frame_tail)
        editor.frame.assertion.length > max -> stringResource(R.string.preset_frame_assertion)
        else -> null
    }
}

/** 五条引导的标题资源：顺序与存储一致，顶栏报超限时也用它定位。 */
internal fun presetArmLabelRes(index: Int): Int = when (index) {
    0 -> R.string.preset_editor_arm1
    1 -> R.string.preset_editor_arm2
    2 -> R.string.preset_editor_arm3
    3 -> R.string.preset_editor_arm4
    else -> R.string.preset_editor_arm5
}
