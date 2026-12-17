package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import top.yukonga.miuix.kmp.basic.Text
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
 * 分组标题 + 一句说明。
 *
 * 与 Miuix 的 `SmallTitle` 的区别：那个是蓝色小标题、只有标题一行，用在这里会有两个问题——
 * ① 蓝色在深色底上太跳，一屏出现四五个分组时满眼都是强调色，反而看不出主次；
 * ② 用户看到「正文」「补充说明」并不知道该往里写什么，标题本身没交代清楚。
 *
 * 所以这里统一成：**正文字号 + 常规色**的标题，下面跟一行暗灰说明（可空）。
 * 分组靠字号和留白区分层级，不靠颜色——与画布上的设计一致。
 *
 * [description] 为空时只画标题，用于"名字已经说明一切"的分组（如「运行」「能用哪些工具」）。
 */
@Composable
internal fun PresetSectionHeader(
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.body1,
            // 用正文色而不是 primary：分组标题是结构标记，不是可操作项。
            color = MiuixTheme.colorScheme.onBackground,
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 4.dp),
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
