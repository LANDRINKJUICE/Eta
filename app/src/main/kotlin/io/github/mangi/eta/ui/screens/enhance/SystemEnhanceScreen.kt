package io.github.mangi.eta.ui.screens.enhance

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaIcon
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.model.AgentSystemEnhanceAction
import io.github.mangi.eta.ui.state.description
import io.github.mangi.eta.ui.state.rememberDeviceCapabilities

@Composable
fun SystemEnhanceScreen(
    onAction: (AgentSystemEnhanceAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val capabilities = rememberDeviceCapabilities()
    val canRequestRoot = capabilities.root.suPresent && !capabilities.root.isGranted
    val rootButtonText = stringResource(
        if (canRequestRoot) R.string.capability_root_request else R.string.capability_root_refresh,
    )
    val onRootAction: () -> Unit = {
        onAction(
            if (canRequestRoot) AgentSystemEnhanceAction.RequestRoot else AgentSystemEnhanceAction.RefreshRoot,
        )
    }

    EtaScaffoldPage(
        title = stringResource(R.string.capability_enhancements),
        onBack = { onAction(AgentSystemEnhanceAction.NavigateBack) },
        modifier = modifier,
    ) {
        item(key = "access") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = "Root",
                    summary = capabilities.root.description(context),
                    startAction = { EtaIcon(icon = Icons.Rounded.Security, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                    endActions = {
                        EtaButton(
                            text = rootButtonText,
                            enabled = !capabilities.root.isChecking,
                            loading = capabilities.root.isChecking,
                            loadingText = stringResource(R.string.capability_root_checking),
                            onClick = onRootAction,
                            variant = EtaButtonVariant.Outline,
                        )
                    },
                )
                EtaInfoItem(
                    title = stringResource(R.string.capability_xposed_service),
                    summary = stringResource(
                        if (capabilities.xposedConnected) R.string.capability_xposed_connected
                        else R.string.capability_xposed_disconnected,
                    ),
                    startAction = { EtaIcon(icon = Icons.Rounded.Extension, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
            }
        }
        item(key = "framework-help") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = stringResource(R.string.capability_xposed_help),
                    summary = stringResource(R.string.capability_xposed_help_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.Info, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
            }
        }
        item(key = "root-features") {
            EtaSectionHeader(stringResource(R.string.capability_root_features))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = stringResource(R.string.capability_root_device),
                    summary = stringResource(R.string.capability_root_device_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.Security, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
                EtaInfoItem(
                    title = stringResource(R.string.capability_root_data),
                    summary = stringResource(R.string.capability_root_data_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.Description, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
                EtaInfoItem(
                    title = stringResource(R.string.capability_root_linux),
                    summary = stringResource(R.string.capability_root_linux_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.Terminal, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
            }
        }
        item(key = "hook-features") {
            EtaSectionHeader(stringResource(R.string.capability_system_features))
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaInfoItem(
                    title = stringResource(R.string.capability_hook_google),
                    summary = stringResource(R.string.capability_hook_google_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.Language, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
                EtaInfoItem(
                    title = stringResource(R.string.capability_hook_accessibility),
                    summary = stringResource(R.string.capability_hook_accessibility_summary),
                    startAction = { EtaIcon(icon = Icons.Rounded.AccessibilityNew, contentDescription = null, size = EtaDimens.icon, modifier = Modifier.padding(end = EtaSpacing.m)) },
                )
            }
        }
    }
}
