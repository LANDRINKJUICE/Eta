package io.github.mangi.eta.ui.screens.permissions

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.label
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.model.PermissionHealthAction
import io.github.mangi.eta.ui.model.PermissionHealthItemUi
import io.github.mangi.eta.ui.model.PermissionHealthUiState
import io.github.mangi.eta.ui.model.PermissionStatusUi

@Composable
fun PermissionHealthScreen(
    state: PermissionHealthUiState,
    onAction: (PermissionHealthAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    EtaScaffoldPage(
        title = stringResource(R.string.ui_permission_health_3048bb),
        onBack = { onAction(PermissionHealthAction.NavigateBack) },
        modifier = modifier,
    ) {
        item(key = "card") {
            EtaSectionHeader(stringResource(R.string.ui_permissions_and_status_35f368))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaSpacing.l)
                    .padding(bottom = EtaSpacing.m),
            ) {
                state.items.forEach { item ->
                    PermissionItemRow(
                        item = item,
                        onActionClick = { onAction(PermissionHealthAction.OpenItemAction(item.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionItemRow(
    item: PermissionHealthItemUi,
    onActionClick: () -> Unit,
) {
    EtaNavItem(
        title = item.title,
        summary = item.summary.takeIf { it.isNotBlank() },
        endActions = {
            EtaBadge(
                text = item.status.label(),
                variant = when (item.status) {
                    PermissionStatusUi.Available -> EtaBadgeVariant.Success
                    PermissionStatusUi.Warning -> EtaBadgeVariant.Warning
                    PermissionStatusUi.Missing -> EtaBadgeVariant.Destructive
                    PermissionStatusUi.Disabled -> EtaBadgeVariant.Secondary
                },
            )
        },
        onClick = onActionClick,
    )
}
