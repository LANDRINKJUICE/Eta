package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetStore
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaShapes
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.model.PresetEditorUi
import io.github.mangi.eta.ui.design.EtaDimens

/**
 * 会话预设各页共用的展示件。
 *
 * 这里只做排版，不含任何业务判断——所有"该不该显示/能不能点"都由调用方算好传进来，
 * 免得同一套规则在几个页面里各写一遍又慢慢走样。
 */

/** 卡片外边距：左右 16dp（pageHorizontalPadding）、底部 12dp，与设置页其余列表同一口径。 */
@Composable
internal fun PresetCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    EtaCard(
        modifier = modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
        content = content,
    )
}

/** 分组末尾的一句话说明；比卡片内说明多一层左右留白。 */
@Composable
internal fun PresetFooterHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    EtaText(
        text = text,
        style = Eta.typography.caption1,
        color = Eta.colors.mutedForeground,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.s),
    )
}

/**
 * 元信息行：字数、超限提示。超限时整行转成错误色，不靠用户自己数。
 *
 * 不带内边距——它总是放在 [PresetFieldColumn]（已有 16dp）或 PresetFooterHint 旁边，
 * 自带留白会和外层叠成两层。
 */
@Composable
internal fun PresetMetaLine(
    text: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    EtaText(
        text = text,
        style = Eta.typography.caption1,
        color = if (isError) Eta.colors.destructive else Eta.colors.mutedForeground,
        modifier = modifier.fillMaxWidth(),
    )
}

/** 卡片内的小字说明：比 PresetFooterHint 少一层外边距，用于一组字段上方的解释。 */
@Composable
internal fun PresetInlineHint(
    text: String,
    modifier: Modifier = Modifier,
) {
    EtaText(
        text = text,
        style = Eta.typography.body1,
        color = Eta.colors.mutedForeground,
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
            .padding(EtaSpacing.l),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EtaProgressIndicator()
        Spacer(Modifier.width(EtaSpacing.s))
        EtaText(
            text = text,
            style = Eta.typography.caption1,
            color = Eta.colors.mutedForeground,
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
            .padding(horizontal = EtaSpacing.l)
            .padding(bottom = EtaSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(EtaSpacing.sm)
                .background(Eta.colors.brandCompound, EtaShapes.full),
        )
        Spacer(Modifier.width(EtaSpacing.s))
        EtaText(
            text = text,
            style = Eta.typography.caption1,
            color = Eta.colors.brandForeground,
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
