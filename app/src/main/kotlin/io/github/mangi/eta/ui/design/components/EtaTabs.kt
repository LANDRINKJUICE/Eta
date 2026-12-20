package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.design.EtaSpacing

/** shadcn Tabs 的手机形态：横向可滚动的胶囊分段，选中态由 EtaChip 承担。 */
@Composable
fun EtaTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = EtaSpacing.l),
        horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
    ) {
        tabs.forEachIndexed { index, label ->
            EtaChip(
                text = label,
                selected = index == selectedIndex,
                enabled = enabled,
                onClick = { onSelect(index) },
            )
        }
    }
}
