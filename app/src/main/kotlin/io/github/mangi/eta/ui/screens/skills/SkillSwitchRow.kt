package io.github.mangi.eta.ui.screens.skills

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.components.EtaActionMenu
import io.github.mangi.eta.ui.design.components.EtaActionMenuItem
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaIconButton
import io.github.mangi.eta.ui.design.components.EtaNoticeDialog
import io.github.mangi.eta.ui.design.components.EtaSwitchItem
import io.github.mangi.eta.ui.model.SkillItemUi

@Composable
internal fun SkillSwitchRow(
    skill: SkillItemUi,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var showDescription by remember(skill.id) { mutableStateOf(false) }
    val description = skill.description.ifBlank { stringResource(R.string.skills_no_description) }
    var showMenu by remember { mutableStateOf(false) }
    val viewDescriptionText = stringResource(R.string.ui_view_description)
    val deleteText = stringResource(R.string.ui_delete_3755f5)
    val menuItems = buildList {
        add(EtaActionMenuItem(text = viewDescriptionText))
        if (onDelete != null) {
            add(EtaActionMenuItem(text = deleteText, destructive = true, enabled = enabled))
        }
    }

    EtaSwitchItem(
        title = skill.name,
        summary = description,
        checked = skill.enabled,
        onCheckedChange = onToggle,
        enabled = enabled,
        endActions = {
            EtaIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.skills_more_named, skill.name),
                onClick = { showMenu = true },
            )
        },
    )

    EtaActionMenu(
        show = showMenu,
        title = null,
        items = menuItems,
        onSelect = { index ->
            showMenu = false
            when (index) {
                0 -> showDescription = true
                1 -> if (enabled) onDelete?.invoke()
            }
        },
        onDismiss = { showMenu = false },
    )

    EtaNoticeDialog(
        show = showDescription,
        title = skill.name,
        description = description,
        confirmText = stringResource(R.string.action_close),
        confirmVariant = EtaButtonVariant.Secondary,
        onConfirm = { showDescription = false },
        onDismiss = { showDescription = false },
    )
}
