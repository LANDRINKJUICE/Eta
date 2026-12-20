package io.github.mangi.eta.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.components.EtaBackdrop
import io.github.mangi.eta.ui.design.components.EtaIconButton

@Suppress("UNUSED_PARAMETER")
@Composable
fun TopBarBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: EtaBackdrop? = null,
) {
    EtaIconButton(
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = stringResource(R.string.action_back),
        onClick = onClick,
        modifier = modifier,
    )
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun TopBarActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    backdrop: EtaBackdrop? = null,
    tint: Color = Eta.colors.foreground,
) {
    EtaIconButton(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
    )
}
