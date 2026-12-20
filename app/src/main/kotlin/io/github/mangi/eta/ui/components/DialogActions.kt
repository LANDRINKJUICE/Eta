package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant

/**
 * 弹窗底部操作按钮行：取消在左、确认在右，平分整行。
 * 使用 EtaButton 的 48dp 触控热区与语义色，避免玻璃按钮把主题拖拽进来。
 */
@Composable
fun DialogActions(
    confirmText: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    cancelText: String? = null,
    cancelEnabled: Boolean = true,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        EtaButton(
            text = cancelText ?: stringResource(R.string.action_cancel),
            onClick = onCancel,
            modifier = Modifier.weight(1f),
            enabled = cancelEnabled,
            variant = EtaButtonVariant.Secondary,
        )
        EtaButton(
            text = confirmText,
            onClick = onConfirm,
            modifier = Modifier.weight(1f),
            enabled = confirmEnabled,
            variant = if (destructive) EtaButtonVariant.Destructive else EtaButtonVariant.Primary,
        )
    }
}
