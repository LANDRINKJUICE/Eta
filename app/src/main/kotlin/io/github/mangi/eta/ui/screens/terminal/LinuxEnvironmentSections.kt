package io.github.mangi.eta.ui.screens.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaDropdownItemWithSummary
import io.github.mangi.eta.ui.design.components.EtaDropdownOption
import io.github.mangi.eta.ui.design.components.EtaProgressIndicator
import io.github.mangi.eta.ui.design.components.EtaText
import io.github.mangi.eta.ui.design.components.EtaTextButton

@Composable
internal fun LinuxEnvironmentStatusCard(
    title: String,
    mode: String,
    summary: String,
    busy: Boolean,
    message: String?,
    actionText: String?,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(top = EtaSpacing.s, bottom = EtaSpacing.m),
    ) {
        Column(
            modifier = Modifier.padding(EtaSpacing.l),
            verticalArrangement = Arrangement.spacedBy(EtaSpacing.m),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(EtaSpacing.xs)) {
                EtaText(text = title, style = Eta.typography.subtitle2)
                EtaText(
                    text = mode,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (busy) EtaProgressIndicator(size = EtaDimens.icon)
                EtaText(
                    text = summary,
                    style = Eta.typography.body1,
                    color = Eta.colors.mutedForeground,
                    modifier = Modifier.weight(1f),
                )
            }
            message?.let {
                EtaText(
                    text = it,
                    style = Eta.typography.caption1,
                    color = Eta.colors.mutedForeground,
                )
            }
            actionText?.let {
                EtaTextButton(
                    text = it,
                    enabled = actionEnabled,
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun LinuxEnvironmentConfiguration(
    distribution: LinuxDistribution,
    backend: LinuxExecutionBackend,
    rootGranted: Boolean,
    enabled: Boolean,
    onDistributionSelected: (LinuxDistribution) -> Unit,
    onBackendSelected: (LinuxExecutionBackend) -> Unit,
) {
    val distributions = LinuxDistribution.entries
    val backends = listOf(LinuxExecutionBackend.PROOT, LinuxExecutionBackend.CHROOT)
    EtaCard(
        modifier = Modifier
            .padding(horizontal = EtaDimens.pageHorizontalPadding)
            .padding(bottom = EtaSpacing.m),
    ) {
        EtaDropdownItemWithSummary(
            title = stringResource(R.string.linux_distribution_title),
            options = distributions.map { item ->
                EtaDropdownOption(
                    title = item.displayName(),
                    summary = stringResource(
                        when (item) {
                            LinuxDistribution.ALPINE -> R.string.linux_distribution_alpine_summary
                            LinuxDistribution.DEBIAN -> R.string.linux_distribution_debian_summary
                        },
                    ),
                )
            },
            selectedIndex = distributions.indexOf(distribution),
            enabled = enabled,
            onSelectedIndexChange = { onDistributionSelected(distributions[it]) },
        )
        if (rootGranted || backend == LinuxExecutionBackend.CHROOT) {
            EtaDropdownItemWithSummary(
                title = stringResource(R.string.capability_linux_backend),
                options = backends.map { item ->
                    EtaDropdownOption(
                        title = item.displayName(),
                        summary = stringResource(
                            when (item) {
                                LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot_summary
                                LinuxExecutionBackend.CHROOT -> R.string.capability_linux_chroot_summary
                            },
                        ),
                        enabled = item == LinuxExecutionBackend.PROOT || rootGranted,
                    )
                },
                selectedIndex = backends.indexOf(backend),
                enabled = enabled,
                onSelectedIndexChange = { onBackendSelected(backends[it]) },
            )
        }
    }
}

@Composable
internal fun LinuxDistribution.displayName(): String = stringResource(
    when (this) {
        LinuxDistribution.ALPINE -> R.string.linux_distribution_alpine
        LinuxDistribution.DEBIAN -> R.string.linux_distribution_debian
    },
)

@Composable
internal fun LinuxExecutionBackend.displayName(): String = stringResource(
    when (this) {
        LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot
        LinuxExecutionBackend.CHROOT -> R.string.capability_linux_chroot
    },
)
