package io.github.mangi.eta.ui.screens.permissions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.label
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaBadge
import io.github.mangi.eta.ui.design.components.EtaBadgeVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaEmptyState
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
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
    // 权限列表由 IO 刷新后才会非空；空列表先画等待态，避免把「还没读到」画成「没有问题」。
    val itemsLoaded = remember { mutableStateOf(false) }
    LaunchedEffect(state.items) {
        if (state.items.isNotEmpty()) itemsLoaded.value = true
    }
    EtaScaffoldPage(
        title = stringResource(R.string.ui_permission_health_3048bb),
        onBack = { onAction(PermissionHealthAction.NavigateBack) },
        modifier = modifier,
    ) {
        if (!itemsLoaded.value) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = EtaSpacing.xxxl),
                    contentAlignment = Alignment.Center,
                ) {
                    EtaProgressIndicator()
                }
            }
        } else if (state.items.isEmpty()) {
            item(key = "empty") {
                EtaEmptyState(
                    icon = Icons.Rounded.CheckCircle,
                    title = stringResource(R.string.ui_permissions_and_status_35f368),
                )
            }
        } else {
            item(key = "card") {
                EtaSectionHeader(stringResource(R.string.ui_permissions_and_status_35f368))
                EtaCard(
                    modifier = Modifier
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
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
