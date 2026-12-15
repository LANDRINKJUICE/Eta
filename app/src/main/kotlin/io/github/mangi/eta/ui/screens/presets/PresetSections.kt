package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import top.yukonga.miuix.kmp.basic.Card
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

/**
 * 顶栏下方的状态行：有未保存改动时才出现，跟着 Tab 一起常驻。
 *
 * 保存按钮挪进顶栏以后，"现在到底存没存"必须另有一处说出来，
 * 否则用户点完保存只能靠自己记。
 */
@Composable
internal fun PresetStatusLine(
    text: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(
                    if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                    CircleShape,
                ),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

/** 超限提示：上限数字来自数据层常量，界面不另抄一份。 */
@Composable
internal fun presetOverLimitText(limit: Int): String =
    stringResource(R.string.preset_over_limit, limit)