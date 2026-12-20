package io.github.mangi.eta.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import io.github.mangi.eta.ui.design.components.EtaChip

/** 筛选场景中的选择胶囊；语义与视觉都复用 EtaChip，这里只补 selected 无障碍状态。 */
@Composable
internal fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(modifier = modifier.semantics { this.selected = selected }) {
        EtaChip(
            text = text,
            selected = selected,
            onClick = onClick,
            enabled = enabled,
        )
    }
}
