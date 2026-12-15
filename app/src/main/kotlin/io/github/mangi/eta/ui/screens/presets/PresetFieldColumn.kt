package io.github.mangi.eta.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 卡片内多个输入框的统一样式：四周留白 + 12dp 间距。
 *
 * 与语音设置页的 `SpeechFieldColumn` 同一口径，避免字段黏在一起。
 */
@Composable
internal fun PresetFieldColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/**
 * 与设置页 `SettingsIcon` 同一口径：默认 24dp、右侧留 8dp。
 *
 * [size] 给首页大卡用：那张卡是整页的视觉起点，图标要比列表行大一号，
 * 否则"当前生效"和下面几条候选看起来一样重。
 */
@Composable
internal fun PresetIcon(icon: ImageVector, size: Dp = 24.dp) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier
            .padding(end = 8.dp)
            .size(size),
        tint = MiuixTheme.colorScheme.onBackground,
    )
}