package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing

/**
 * 页面底部的「危险区」删除卡：统一成一张卡 + 整行 Destructive 按钮。
 *
 * 各页此前一套自己写一个：有的没内边距、按钮贴卡边，有的有 12dp；有的外层 top padding 是 4、有的是 20。
 * 同一类危险操作必须长得一样，所以收成一个组件。
 */
@Composable
fun EtaDangerActionCard(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    EtaCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
    ) {
        EtaButton(
            text = text,
            onClick = onClick,
            enabled = enabled,
            variant = EtaButtonVariant.Destructive,
            fillWidth = true,
            modifier = Modifier.padding(EtaDimens.cardContentPadding),
        )
    }
}
