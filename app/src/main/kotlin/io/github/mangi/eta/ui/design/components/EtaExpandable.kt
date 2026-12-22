package io.github.mangi.eta.ui.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaMotion
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * shadcn Collapsible 的卡片形态：点击整行展开，内容挂在卡片内。
 * 低频操作默认收起，避免和主操作抢注意力。
 */
@Composable
fun EtaExpandableCard(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val motionEnabled = rememberEtaMotionEnabled()
    EtaCard(modifier = modifier) {
        EtaInfoItem(
            title = title,
            summary = summary,
            enabled = enabled,
            onClick = { expanded = !expanded },
            endActions = {
                EtaIcon(
                    icon = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    tint = Eta.colors.mutedForeground,
                    size = EtaDimens.iconSmall,
                )
            },
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(
                    durationMillis = if (motionEnabled) EtaMotion.accordionMs else 0,
                    easing = EtaMotion.easeOut,
                ),
                expandFrom = Alignment.Top,
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = if (motionEnabled) EtaMotion.fast else 0,
                    easing = EtaMotion.easeOut,
                ),
            ),
            exit = shrinkVertically(
                animationSpec = tween(
                    durationMillis = if (motionEnabled) EtaMotion.accordionMs else 0,
                    easing = EtaMotion.easeOut,
                ),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = if (motionEnabled) EtaMotion.accordionMs else 0,
                    easing = EtaMotion.easeOut,
                ),
            ),
        ) {
            Column(content = content)
        }
    }
}

/**
 * 只读长文本的折叠预览：默认只显示前 N 行，真的溢出才出现展开按钮。
 *
 * 不在这里套 verticalScroll：它和外层 LazyColumn 是两套滚动系统，
 * 展开后整段交给外层列表滚，不再有嵌套滚动。
 */
@Composable
fun EtaExpandableText(
    title: String,
    text: String,
    expandText: String,
    collapseText: String,
    modifier: Modifier = Modifier,
    collapsedLines: Int = 12,
) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var hasVisualOverflow by remember(text) { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaSpacing.l, vertical = EtaSpacing.m),
    ) {
        EtaText(
            text = title,
            style = Eta.typography.body1,
            color = Eta.colors.foreground,
        )
        BasicText(
            text = text,
            style = Eta.typography.body2.copy(color = Eta.colors.mutedForeground),
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded && result.hasVisualOverflow != hasVisualOverflow) {
                    hasVisualOverflow = result.hasVisualOverflow
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                // maxLines 改变的是测量高度：不加布局动画会瞬跳，用布局弹簧过渡。
                .animateContentSize(animationSpec = EtaMotion.layout())
                .padding(top = EtaSpacing.s),
        )
        if (hasVisualOverflow || expanded) {
            // 小号粗体 + chevron（与 EtaExpandableCard 同套），贴着正文左对齐，不再是一个默认字号的独立控件。
            EtaTextButton(
                text = if (expanded) collapseText else expandText,
                onClick = { expanded = !expanded },
                textStyle = Eta.typography.caption1Strong,
                leadingIcon = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            )
        }
    }
}
