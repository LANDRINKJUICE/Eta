package io.github.mangi.eta.ui.screens.presets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.preset.PresetStore
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 会话预设各页共用的展示件。
 *
 * 这里只做排版，不含任何业务判断——所有"该不该显示/能不能点"都由调用方算好传进来，
 * 免得同一套规则在三个页面里各写一遍又慢慢走样。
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
 * 可折叠分组卡：首行是标题 + 摘要 + 展开箭头，点整行切换。
 *
 * 折叠态必须给出**有信息量的摘要**（"5 条 · 已自定义 1 条"），
 * 否则用户得挨个点开才知道里面有没有东西。
 */
@Composable
internal fun PresetCollapsibleCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PresetCard {
        BasicComponent(
            title = title,
            summary = summary,
            endActions = {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            },
            onClick = onToggle,
        )
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            PresetFieldColumn { content() }
        }
    }
}

/**
 * 元信息行：字数、字节、超限提示。超限时整行转成错误色，不靠用户自己数。
 *
 * 不带内边距——它总是放在 [PresetFieldColumn]（已有 16dp）或 [FooterHint] 旁边，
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

/** 卡片内的小字说明：比 [FooterHint] 少一层外边距，用于折叠区展开后的解释。 */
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
 * 之前用整张 Card 承载一行字，视觉上像多了一个分组；改成"色点 + 小字"，
 * 只占一行，读完自动消失。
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
 * 底部固定保存条：有未保存改动时才浮出，改完立刻能存，不用滚到页面最底。
 *
 * 与记忆编辑页的保存条同一形态（色点 + 状态字 + 放弃/保存），保证两处手感一致。
 */
@Composable
internal fun PresetSaveBar(
    visible: Boolean,
    overLimit: Boolean,
    canSave: Boolean,
    isSaving: Boolean,
    onDiscard: () -> Unit,
    onSave: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(
                            if (overLimit) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
                            CircleShape,
                        ),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (overLimit) {
                        stringResource(R.string.preset_over_limit, PresetStore.MAX_TEXT_CHARS)
                    } else {
                        stringResource(R.string.preset_unsaved)
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (overLimit) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    maxLines = 2,
                )
            }
            TextButton(
                text = stringResource(R.string.preset_discard_confirm),
                enabled = !isSaving,
                onClick = onDiscard,
                minHeight = 36.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
            TextButton(
                text = stringResource(
                    if (isSaving) R.string.preset_saving else R.string.preset_save,
                ),
                enabled = canSave && !isSaving,
                onClick = onSave,
                minHeight = 36.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
