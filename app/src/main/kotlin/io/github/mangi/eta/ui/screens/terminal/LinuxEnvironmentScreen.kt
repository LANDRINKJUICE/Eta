package io.github.mangi.eta.ui.screens.terminal

import android.content.Context
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.AlpineEnvironmentState
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallProgress
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallResult
import io.github.mangi.eta.agent.terminal.linux.AlpineInstallStage
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallProgress
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallResult
import io.github.mangi.eta.agent.terminal.linux.ApkAnalysisInstallStage
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentInstaller
import io.github.mangi.eta.agent.terminal.linux.DebianEnvironmentState
import io.github.mangi.eta.agent.terminal.linux.DebianInstallProgress
import io.github.mangi.eta.agent.terminal.linux.DebianInstallResult
import io.github.mangi.eta.agent.terminal.linux.DebianInstallStage
import io.github.mangi.eta.agent.terminal.linux.DshRuntimeManager
import io.github.mangi.eta.agent.terminal.linux.OpenCodeRuntimeManager
import io.github.mangi.eta.agent.terminal.linux.LinuxApkAnalysisInstaller
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfile
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfileInstaller
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.agent.terminal.linux.LinuxPackageProfiles
import io.github.mangi.eta.agent.terminal.linux.LinuxToolVersions
import io.github.mangi.eta.agent.terminal.linux.InstallerShellRunner
import io.github.mangi.eta.agent.terminal.linux.MagpieGatewayManager
import io.github.mangi.eta.agent.terminal.terminalEnvironment
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallProgress
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallResult
import io.github.mangi.eta.agent.terminal.linux.PackageProfileInstallStage
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import io.github.mangi.eta.ui.app.launchForegroundExecution
import io.github.mangi.eta.ui.state.rememberDeviceCapabilities
import io.github.mangi.eta.ui.app.rememberExecutionNotificationRequest
import io.github.mangi.eta.ui.design.EtaSpacing
import io.github.mangi.eta.ui.design.components.EtaCard
import io.github.mangi.eta.ui.design.components.EtaConfirmDialog
import io.github.mangi.eta.ui.design.components.EtaInfoItem
import io.github.mangi.eta.ui.design.components.EtaInfoBar
import io.github.mangi.eta.ui.design.components.EtaInfoTone
import io.github.mangi.eta.ui.design.components.EtaNavItem
import io.github.mangi.eta.ui.design.components.EtaScaffoldPage
import io.github.mangi.eta.ui.design.components.EtaSectionHeader
import io.github.mangi.eta.ui.design.components.EtaButton
import io.github.mangi.eta.ui.design.components.EtaButtonVariant
import io.github.mangi.eta.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.design.EtaDimens

private enum class InstallTarget {
    BASE,
    TOOLS,
    APK_ANALYSIS,
    PYTHON,
    NODE,
    SSH,
    MAGPIE,
    DSH,
    OPENCODE,
}

private data class PackageProfileUi(
    val target: InstallTarget,
    val profile: LinuxPackageProfile,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
    @param:StringRes val readyRes: Int,
    @param:StringRes val debianSummaryRes: Int = summaryRes,
    @param:StringRes val debianReadyRes: Int = readyRes,
)

private val packageProfileUis = listOf(
    PackageProfileUi(
        target = InstallTarget.PYTHON,
        profile = LinuxPackageProfiles.PYTHON,
        titleRes = R.string.linux_python_tools,
        summaryRes = R.string.linux_python_tools_summary,
        readyRes = R.string.linux_python_tools_ready,
        debianSummaryRes = R.string.linux_python_tools_summary_debian,
        debianReadyRes = R.string.linux_python_tools_ready_debian,
    ),
    PackageProfileUi(
        target = InstallTarget.NODE,
        profile = LinuxPackageProfiles.NODE,
        titleRes = R.string.linux_node_tools,
        summaryRes = R.string.linux_node_tools_summary,
        readyRes = R.string.linux_node_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.SSH,
        profile = LinuxPackageProfiles.SSH,
        titleRes = R.string.linux_ssh_tools,
        summaryRes = R.string.linux_ssh_tools_summary,
        readyRes = R.string.linux_ssh_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.MAGPIE,
        profile = LinuxPackageProfiles.MAGPIE,
        titleRes = R.string.linux_magpie_gateway,
        summaryRes = R.string.linux_magpie_gateway_summary,
        readyRes = R.string.linux_magpie_gateway_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.DSH,
        profile = LinuxPackageProfiles.DSH,
        titleRes = R.string.linux_dsh_tools,
        summaryRes = R.string.linux_dsh_tools_summary,
        readyRes = R.string.linux_dsh_tools_ready,
    ),
    PackageProfileUi(
        target = InstallTarget.OPENCODE,
        profile = LinuxPackageProfiles.OPENCODE,
        titleRes = R.string.linux_opencode_tools,
        summaryRes = R.string.linux_opencode_tools_summary,
        readyRes = R.string.linux_opencode_tools_ready,
    ),
)

@Composable
internal fun LinuxEnvironmentScreen(
    context: Context,
    onNavigate: (AppRoute) -> Unit,
    onBack: () -> Unit,
) {
    val appContext = context.applicationContext
    val capabilities = rememberDeviceCapabilities()
    val requestExecutionNotifications = rememberExecutionNotificationRequest()
    val coroutineScope = rememberCoroutineScope()
    val selectionFlow = remember(appContext) {
        LinuxEnvironmentSettingsRepository.selectedFlow(appContext)
    }
    val selectedDistribution by selectionFlow.collectAsStateWithLifecycle(initialValue = LinuxEnvironmentSettingsRepository.current(appContext),
    )
    val backendFlow = remember(appContext, selectedDistribution, capabilities.root.isGranted) {
        LinuxEnvironmentSettingsRepository.backendFlow(appContext, selectedDistribution)
    }
    val backend by backendFlow.collectAsStateWithLifecycle(initialValue = LinuxEnvironmentSettingsRepository.backend(appContext, selectedDistribution),
    )
    val requiresRoot = backend == LinuxExecutionBackend.CHROOT && !capabilities.root.isGranted
    val installer = remember(appContext, backend) { AlpineEnvironmentInstaller(appContext) }
    val debianInstaller = remember(appContext, backend) { DebianEnvironmentInstaller(appContext) }
    val apkAnalysisInstaller = remember(appContext, selectedDistribution, backend) {
        LinuxApkAnalysisInstaller(appContext, selectedDistribution)
    }
    val profileInstallers = remember(appContext, selectedDistribution, backend) {
        packageProfileUis.associate { profileUi ->
            profileUi.target to LinuxPackageProfileInstaller(
                context = appContext,
                distribution = selectedDistribution,
                profile = profileUi.profile,
            )
        }
    }
    var status by remember(installer) { mutableStateOf(installer.status()) }
    var debianStatus by remember(debianInstaller) { mutableStateOf(debianInstaller.status()) }
    // 三个外部程序面板的**卸载**在本页操作；停止在会话页菜单项长按，本页面板行长按也弹菜单。
    // backend 变化由 manager 内部的 rootfs provider 动态处理，不必重建实例。
    val magpieManager = remember(appContext, selectedDistribution) {
        MagpieGatewayManager(appContext, selectedDistribution)
    }
    var magpieBusy by remember { mutableStateOf(false) }
    var magpieUninstallConfirm by remember { mutableStateOf(false) }

    // dsh 与 Magpie 一样只在本页卸载；停止平时在会话页菜单项长按，本页长按同样有菜单。
    val dshManager = remember(appContext, selectedDistribution) {
        DshRuntimeManager(appContext, selectedDistribution)
    }
    var dshBusy by remember { mutableStateOf(false) }
    var dshUninstallConfirm by remember { mutableStateOf(false) }

    val openCodeManager = remember(appContext, selectedDistribution) {
        OpenCodeRuntimeManager(appContext, selectedDistribution)
    }
    var openCodeBusy by remember { mutableStateOf(false) }
    var openCodeUninstallConfirm by remember { mutableStateOf(false) }

    /**
     * 磁盘上还留着东西的程序（含安装失败留下的半装状态）。
     *
     * 只按 marker 判断「已安装」会让半装的残留既没有入口、也没有卸载按钮；
     * 这里按管理器实查的磁盘痕迹决定是否给出「卸载」。
     */
    var runtimeRemovable by remember(selectedDistribution, backend) {
        mutableStateOf(emptySet<InstallTarget>())
    }

    suspend fun refreshRuntimeRemovable() {
        runtimeRemovable = buildSet {
            if (magpieManager.present()) add(InstallTarget.MAGPIE)
            if (dshManager.present()) add(InstallTarget.DSH)
            if (openCodeManager.present()) add(InstallTarget.OPENCODE)
        }
    }

    LaunchedEffect(magpieManager, dshManager, openCodeManager, backend) {
        refreshRuntimeRemovable()
    }
    var busyTarget by remember { mutableStateOf<InstallTarget?>(null) }
    var progress by remember { mutableStateOf<AlpineInstallProgress?>(null) }
    var debianProgress by remember { mutableStateOf<DebianInstallProgress?>(null) }
    var profileProgressSummary by remember { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var resultTone by remember { mutableStateOf(EtaInfoTone.Info) }
    var profileReady by remember(selectedDistribution, backend) {
        mutableStateOf(packageProfileUis.associate { it.target to profileInstallers.getValue(it.target).isReady() })
    }
    var apkAnalysisReady by remember(selectedDistribution, backend) {
        mutableStateOf(apkAnalysisInstaller.isReady())
    }
    var apkAnalysisProgress by remember { mutableStateOf<ApkAnalysisInstallProgress?>(null) }
    // 已安装工具的实际版本：从现场读（目录名/package.json/状态文件），不是代码里的 pin。
    var toolVersions by remember(selectedDistribution, backend) { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(selectedDistribution, backend, profileReady, apkAnalysisReady) {
        val rootfs = LinuxEnvironmentPaths.rootfsDir(appContext, selectedDistribution, backend)
        var versions = withContext(Dispatchers.IO) { LinuxToolVersions.read(rootfs, appContext.filesDir, selectedDistribution) }
        if (versions["magpie"] == null) {
            // /root 是 700，App 进程读不到 last-version；退回 chroot 里跑 magpie --version（root 身份）。
            val result = withContext(Dispatchers.IO) {
                InstallerShellRunner.run(
                    command = "magpie --version",
                    timeoutSeconds = 10,
                    environment = selectedDistribution.terminalEnvironment,
                    linuxRootfsPath = rootfs.absolutePath,
                )
            }
            Regex("\\d+(?:\\.\\d+)+").find(result.output)?.value?.let { versions = versions + ("magpie" to it) }
        }
        toolVersions = versions
    }

    fun versionedReadySummary(target: InstallTarget): String? = when (target) {
        InstallTarget.PYTHON -> {
            val python = toolVersions["python"]
            val uv = toolVersions["uv"]
            if (python != null && uv != null) context.getString(R.string.linux_python_tools_ready_versioned, python, uv) else null
        }
        InstallTarget.NODE -> toolVersions["node"]?.let {
            context.getString(R.string.linux_node_tools_ready_versioned, it)
        }
        InstallTarget.SSH -> toolVersions["ssh"]?.let {
            context.getString(R.string.linux_ssh_tools_ready_versioned, it)
        }
        InstallTarget.MAGPIE -> toolVersions["magpie"]?.let {
            context.getString(R.string.linux_magpie_gateway_ready_versioned, it)
        }
        InstallTarget.DSH -> {
            val dsh = toolVersions["dsh"]
            val pnpm = toolVersions["pnpm"]
            if (dsh != null && pnpm != null) context.getString(R.string.linux_dsh_tools_ready_versioned, dsh, pnpm) else null
        }
        InstallTarget.OPENCODE -> toolVersions["opencode"]?.let {
            context.getString(R.string.linux_opencode_tools_ready_versioned, it)
        }
        else -> null
    }

    fun clearResult() {
        resultMessage = null
        resultTone = EtaInfoTone.Info
    }

    fun setResult(message: String, error: Boolean) {
        resultMessage = message
        resultTone = if (error) EtaInfoTone.Danger else EtaInfoTone.Success
    }

    val selectedBaseReady = when (selectedDistribution) {
        LinuxDistribution.ALPINE -> status.state != AlpineEnvironmentState.NOT_INSTALLED
        LinuxDistribution.DEBIAN -> debianStatus.state != DebianEnvironmentState.NOT_INSTALLED
    }
    val selectedToolsReady = when (selectedDistribution) {
        LinuxDistribution.ALPINE -> status.state == AlpineEnvironmentState.READY
        LinuxDistribution.DEBIAN -> debianStatus.state == DebianEnvironmentState.READY
    }

    fun launchInstallation(block: suspend () -> Unit) {
        val operation: suspend () -> Unit = {
            try {
                block()
            } finally {
                progress = null
                debianProgress = null
                profileProgressSummary = null
                apkAnalysisProgress = null
                busyTarget = null
            }
        }
        if (backend == LinuxExecutionBackend.PROOT) {
            requestExecutionNotifications()
            coroutineScope.launchForegroundExecution(
                context = appContext,
                onUnavailable = {
                    busyTarget = null
                    setResult(context.getString(R.string.capability_background_failed), error = true)
                },
                block = operation,
            )
        } else {
            coroutineScope.launch { operation() }
        }
    }

    fun installBase() {
        if (busyTarget != null || requiresRoot) return
        busyTarget = InstallTarget.BASE
        clearResult()
        launchInstallation {
            when (selectedDistribution) {
                LinuxDistribution.ALPINE -> {
                    val result = installer.installBase { update ->
                        withContext(Dispatchers.Main.immediate) { progress = update }
                    }
                    setResult(result.toMessage(context), result.isFailure())
                }
                LinuxDistribution.DEBIAN -> {
                    val result = debianInstaller.installBase { update ->
                        withContext(Dispatchers.Main.immediate) { debianProgress = update }
                    }
                    setResult(result.toMessage(context), result.isFailure())
                }
            }
            status = installer.status()
            debianStatus = debianInstaller.status()
            progress = null
            debianProgress = null
            busyTarget = null
        }
    }

    fun installTools() {
        if (busyTarget != null || requiresRoot) return
        busyTarget = InstallTarget.TOOLS
        clearResult()
        launchInstallation {
            when (selectedDistribution) {
                LinuxDistribution.ALPINE -> {
                    val result = installer.installTools { update ->
                        withContext(Dispatchers.Main.immediate) { progress = update }
                    }
                    setResult(result.toMessage(context), result.isFailure())
                }
                LinuxDistribution.DEBIAN -> {
                    val result = debianInstaller.installTools { update ->
                        withContext(Dispatchers.Main.immediate) { debianProgress = update }
                    }
                    setResult(result.toMessage(context), result.isFailure())
                }
            }
            status = installer.status()
            debianStatus = debianInstaller.status()
            profileReady = packageProfileUis.associate {
                it.target to profileInstallers.getValue(it.target).isReady()
            }
            apkAnalysisReady = apkAnalysisInstaller.isReady()
            progress = null
            debianProgress = null
            busyTarget = null
        }
    }

    EtaScaffoldPage(
        title = stringResource(R.string.ui_linux_tool_environment_314d22),
        onBack = onBack,
    ) {
        item(key = "status-card") {
            val version = when (selectedDistribution) {
                LinuxDistribution.ALPINE -> status.version
                LinuxDistribution.DEBIAN -> debianStatus.version
            }
            val activeProgress = when (busyTarget) {
                InstallTarget.BASE, InstallTarget.TOOLS -> when (selectedDistribution) {
                    LinuxDistribution.ALPINE -> progress?.summary(context)
                    LinuxDistribution.DEBIAN -> debianProgress?.summary(context)
                }
                InstallTarget.APK_ANALYSIS -> apkAnalysisProgress?.summary(context)
                else -> profileProgressSummary
            }
            Column {
                LinuxEnvironmentStatusCard(
                    title = listOfNotNull(selectedDistribution.displayName(), version?.takeIf { it.isNotBlank() })
                        .joinToString(" "),
                    mode = backend.displayName(),
                    summary = when {
                        requiresRoot -> stringResource(R.string.capability_linux_root_lost)
                        busyTarget != null -> activeProgress ?: stringResource(R.string.linux_installing)
                        selectedToolsReady -> stringResource(R.string.linux_environment_tools_ready)
                        selectedBaseReady -> stringResource(R.string.linux_environment_base_ready)
                        else -> stringResource(R.string.linux_not_installed) + "\n" + stringResource(
                            when {
                                backend == LinuxExecutionBackend.PROOT -> R.string.capability_linux_proot_requirements
                                selectedDistribution == LinuxDistribution.ALPINE -> R.string.linux_requirements
                                else -> R.string.linux_debian_requirements
                            },
                        )
                    },
                    busy = busyTarget != null,
                    actionText = when {
                        requiresRoot -> stringResource(R.string.capability_enhancements)
                        selectedToolsReady -> null
                        busyTarget != null -> stringResource(R.string.linux_installing)
                        selectedBaseReady -> stringResource(R.string.linux_install_base_tools)
                        else -> stringResource(R.string.linux_install_base)
                    },
                    actionEnabled = busyTarget == null,
                    onAction = {
                        if (requiresRoot) onNavigate(AppRoute.SystemEnhance)
                        else if (selectedBaseReady) installTools() else installBase()
                    },
                )
                resultMessage?.let { message ->
                    EtaInfoBar(
                        text = message,
                        tone = resultTone,
                        modifier = Modifier
                            .padding(horizontal = EtaDimens.pageHorizontalPadding)
                            .padding(top = EtaSpacing.s),
                    )
                }
            }
        }
        item(key = "configuration-title") {
            EtaSectionHeader(stringResource(R.string.linux_environment_configuration))
        }
        item(key = "configuration-card") {
            LinuxEnvironmentConfiguration(
                distribution = selectedDistribution,
                backend = backend,
                rootGranted = capabilities.root.isGranted,
                enabled = busyTarget == null,
                onDistributionSelected = { distribution ->
                    if (busyTarget == null && distribution != selectedDistribution) {
                        clearResult()
                        coroutineScope.launch { LinuxEnvironmentSettingsRepository.select(distribution) }
                    }
                },
                onBackendSelected = { selectedBackend ->
                    if (busyTarget == null && selectedBackend != backend &&
                        (selectedBackend == LinuxExecutionBackend.PROOT || capabilities.root.isGranted)
                    ) {
                        clearResult()
                        coroutineScope.launch {
                            LinuxEnvironmentSettingsRepository.selectBackend(selectedDistribution, selectedBackend)
                        }
                    }
                },
            )
        }
        item(key = "files-title") {
            EtaSectionHeader(stringResource(R.string.linux_environment_files))
        }
        item(key = "files-card") {
            EtaCard(
                modifier = Modifier
                    .padding(horizontal = EtaDimens.pageHorizontalPadding)
                    .padding(bottom = EtaSpacing.m),
            ) {
                EtaNavItem(
                    title = stringResource(R.string.capability_workspace),
                    summary = stringResource(R.string.capability_workspace_summary),
                    onClick = { onNavigate(AppRoute.Workspace) },
                )
                if (selectedBaseReady) {
                    EtaNavItem(
                        title = stringResource(R.string.shared_folders_entry_title),
                        summary = stringResource(R.string.linux_environment_shared_folders_summary),
                        onClick = { onNavigate(AppRoute.SharedFolders) },
                    )
                    EtaNavItem(
                        title = stringResource(R.string.linux_files_entry_title),
                        summary = stringResource(R.string.linux_files_entry_summary),
                        onClick = { onNavigate(AppRoute.LinuxFiles(selectedDistribution.wireName)) },
                    )
                }
            }
        }

        if (selectedToolsReady) {
            item(key = "optional-tools-title") {
                EtaSectionHeader(stringResource(R.string.ui_optional_tools_3097d6))
            }
            item(key = "optional-tools-card") {
                EtaCard(
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = EtaDimens.pageHorizontalPadding)
                        .padding(bottom = EtaSpacing.m),
                ) {
                    packageProfileUis.forEach { profileUi ->
                        val ready = profileReady[profileUi.target] == true
                        val summaryRes = if (selectedDistribution == LinuxDistribution.DEBIAN) {
                            profileUi.debianSummaryRes
                        } else {
                            profileUi.summaryRes
                        }
                        val readyRes = if (selectedDistribution == LinuxDistribution.DEBIAN) {
                            profileUi.debianReadyRes
                        } else {
                            profileUi.readyRes
                        }
                        val rowTitle = stringResource(profileUi.titleRes)
                        val rowSummary = if (busyTarget == profileUi.target) {
                            profileProgressSummary ?: stringResource(summaryRes)
                        } else if (ready) {
                            versionedReadySummary(profileUi.target) ?: stringResource(readyRes)
                        } else {
                            stringResource(summaryRes)
                        }
                        val primaryText = when {
                            ready -> stringResource(R.string.linux_installed)
                            busyTarget == profileUi.target -> stringResource(R.string.linux_installing)
                            else -> stringResource(R.string.linux_install)
                        }
                        val primaryEnabled = !requiresRoot && busyTarget == null && !ready
                        val onPrimaryClick: () -> Unit = {
                            if (busyTarget == null && !ready) {
                                busyTarget = profileUi.target
                                clearResult()
                                val profileTitle = context.getString(profileUi.titleRes)
                                launchInstallation {
                                    val profileInstaller = profileInstallers.getValue(profileUi.target)
                                    val result = profileInstaller.install { update ->
                                        withContext(Dispatchers.Main.immediate) {
                                            profileProgressSummary = update.summary(context, profileTitle)
                                        }
                                    }
                                    profileReady = profileReady +
                                        (profileUi.target to profileInstaller.isReady())
                                    if (profileUi.target == InstallTarget.MAGPIE &&
                                        profileReady[InstallTarget.MAGPIE] == true
                                    ) {
                                        // 重新安装后需要再做一次运行授权。
                                        SettingsDataStore.setMagpieFirstRunConfirmed(false)
                                    }
                                    if (profileUi.target == InstallTarget.DSH &&
                                        profileReady[InstallTarget.DSH] == true
                                    ) {
                                        // 重新安装后需要再做一次运行授权。
                                        SettingsDataStore.setDshFirstRunConfirmed(false)
                                    }
                                    if (profileUi.target == InstallTarget.OPENCODE &&
                                        profileReady[InstallTarget.OPENCODE] == true
                                    ) {
                                        // 重新安装后需要再做一次运行授权。
                                        SettingsDataStore.setOpenCodeFirstRunConfirmed(false)
                                    }
                                    profileProgressSummary = null
                                    busyTarget = null
                                    setResult(result.toMessage(context, profileTitle), result.isFailure())
                                    refreshRuntimeRemovable()
                                }
                            }
                        }
                        EtaInfoItem(
                            title = rowTitle,
                            summary = rowSummary,
                            endActions = {
                                // endActions 只有一个 Box 槽位：半装残留（未就绪但可卸载）时
                                // 安装和卸载会同时出现，必须自己排成一行，否则两个按钮会叠在一起。
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(EtaSpacing.s),
                                ) {
                                    // 已安装的面板程序只在这里保留「卸载」；停止在长按菜单里（本页/会话页皆可）。
                                    if (profileUi.target == InstallTarget.MAGPIE &&
                                        (ready || InstallTarget.MAGPIE in runtimeRemovable)
                                    ) {
                                        EtaButton(
                                            text = stringResource(R.string.magpie_uninstall),
                                            enabled = !magpieBusy,
                                            variant = EtaButtonVariant.Destructive,
                                            onClick = { if (!magpieBusy) magpieUninstallConfirm = true },
                                        )
                                    }
                                    if (profileUi.target == InstallTarget.DSH &&
                                        (ready || InstallTarget.DSH in runtimeRemovable)
                                    ) {
                                        EtaButton(
                                            text = stringResource(R.string.dsh_uninstall),
                                            enabled = !dshBusy,
                                            variant = EtaButtonVariant.Destructive,
                                            onClick = { if (!dshBusy) dshUninstallConfirm = true },
                                        )
                                    }
                                    if (profileUi.target == InstallTarget.OPENCODE &&
                                        (ready || InstallTarget.OPENCODE in runtimeRemovable)
                                    ) {
                                        EtaButton(
                                            text = stringResource(R.string.open_code_uninstall),
                                            enabled = !openCodeBusy,
                                            variant = EtaButtonVariant.Destructive,
                                            onClick = { if (!openCodeBusy) openCodeUninstallConfirm = true },
                                        )
                                    }
                                    // 已安装就不再显示「已安装」这个灰按钮：
                                    // 有「卸载」就说明装好了，多一个只读标签只会把行撑成两行。
                                    if (!ready) {
                                        EtaButton(
                                            text = primaryText,
                                            enabled = primaryEnabled,
                                            variant = EtaButtonVariant.Outline,
                                            onClick = onPrimaryClick,
                                        )
                                    }
                                }
                            },
                        )
                    }

                    val apkSummary = apkAnalysisProgress?.summary(context) ?: if (apkAnalysisReady) {
                        toolVersions["apk"]?.let { context.getString(R.string.linux_apk_tools_ready_versioned, it) }
                            ?: context.getString(R.string.linux_apk_tools_ready)
                    } else {
                        context.getString(R.string.linux_apk_tools_summary)
                    }
                    val apkButtonText = when {
                        apkAnalysisReady -> context.getString(R.string.linux_installed)
                        busyTarget == InstallTarget.APK_ANALYSIS -> context.getString(R.string.linux_installing)
                        else -> context.getString(R.string.linux_install)
                    }
                    val apkEnabled = busyTarget == null && !requiresRoot && !apkAnalysisReady
                    val onApkInstall: () -> Unit = {
                        if (busyTarget == null && !apkAnalysisReady) {
                            busyTarget = InstallTarget.APK_ANALYSIS
                            clearResult()
                            launchInstallation {
                                val result = apkAnalysisInstaller.install { update ->
                                    withContext(Dispatchers.Main.immediate) {
                                        apkAnalysisProgress = update
                                    }
                                }
                                apkAnalysisReady = apkAnalysisInstaller.isReady()
                                apkAnalysisProgress = null
                                busyTarget = null
                                setResult(result.toMessage(context), result.isFailure())
                            }
                        }
                    }
                    EtaInfoItem(
                        title = stringResource(R.string.ui_apk_analysis_95ad17),
                        summary = apkSummary,
                        endActions = {
                            // 已安装就不再显示「已安装」灰按钮（和上面三个面板行同样处理）。
                            if (!apkAnalysisReady) {
                                EtaButton(
                                    text = apkButtonText,
                                    enabled = apkEnabled,
                                    variant = EtaButtonVariant.Outline,
                                    onClick = onApkInstall,
                                )
                            }
                        },
                    )
                }
            }
        }
    }

    // 卸载会删掉二进制并停止网关，属于不可撤销操作，先让用户确认。
    EtaConfirmDialog(
        show = magpieUninstallConfirm,
        title = stringResource(R.string.magpie_uninstall_confirm_title),
        description = stringResource(R.string.magpie_uninstall_confirm_message),
        confirmText = stringResource(R.string.magpie_uninstall),
        confirmLoading = magpieBusy,
        destructive = true,
        onDismiss = { magpieUninstallConfirm = false },
        onConfirm = {
            magpieUninstallConfirm = false
            magpieBusy = true
            coroutineScope.launch {
                try {
                    val removed = magpieManager.uninstall()
                    profileReady = profileReady +
                        (InstallTarget.MAGPIE to profileInstallers.getValue(InstallTarget.MAGPIE).isReady())
                    refreshRuntimeRemovable()
                    setResult(
                        context.getString(
                            if (removed) R.string.magpie_uninstalled else R.string.magpie_uninstall_failed,
                        ),
                        error = !removed,
                    )
                } finally {
                    // 异常也要解锁，否则按钮会一直灰着。
                    magpieBusy = false
                }
            }
        },
    )

    // 卸载会删掉程序、数据与 pnpm，属于不可撤销操作，先让用户确认。
    EtaConfirmDialog(
        show = dshUninstallConfirm,
        title = stringResource(R.string.dsh_uninstall_confirm_title),
        description = stringResource(R.string.dsh_uninstall_confirm_message),
        confirmText = stringResource(R.string.dsh_uninstall),
        confirmLoading = dshBusy,
        destructive = true,
        onDismiss = { dshUninstallConfirm = false },
        onConfirm = {
            dshUninstallConfirm = false
            dshBusy = true
            coroutineScope.launch {
                try {
                    val removed = dshManager.uninstall()
                    if (removed) SettingsDataStore.setDshFirstRunConfirmed(false)
                    profileReady = profileReady +
                        (InstallTarget.DSH to profileInstallers.getValue(InstallTarget.DSH).isReady())
                    refreshRuntimeRemovable()
                    setResult(
                        if (removed) {
                            context.getString(R.string.action_done)
                        } else {
                            context.getString(
                                R.string.linux_profile_stage_failed,
                                context.getString(R.string.linux_dsh_tools),
                            )
                        },
                        error = !removed,
                    )
                } finally {
                    // 异常也要解锁，否则按钮会一直灰着。
                    dshBusy = false
                }
            }
        },
    )

    // 卸载 Opencode 会删掉程序与会话数据，属于不可撤销操作，先让用户确认。
    EtaConfirmDialog(
        show = openCodeUninstallConfirm,
        title = stringResource(R.string.open_code_uninstall_confirm_title),
        description = stringResource(R.string.open_code_uninstall_confirm_message),
        confirmText = stringResource(R.string.open_code_uninstall),
        confirmLoading = openCodeBusy,
        destructive = true,
        onDismiss = { openCodeUninstallConfirm = false },
        onConfirm = {
            openCodeUninstallConfirm = false
            openCodeBusy = true
            coroutineScope.launch {
                try {
                    val removed = openCodeManager.uninstall()
                    if (removed) SettingsDataStore.setOpenCodeFirstRunConfirmed(false)
                    profileReady = profileReady +
                        (InstallTarget.OPENCODE to profileInstallers.getValue(InstallTarget.OPENCODE).isReady())
                    refreshRuntimeRemovable()
                    setResult(
                        if (removed) {
                            context.getString(R.string.action_done)
                        } else {
                            context.getString(
                                R.string.linux_profile_stage_failed,
                                context.getString(R.string.linux_opencode_tools),
                            )
                        },
                        error = !removed,
                    )
                } finally {
                    // 异常也要解锁，否则按钮会一直灰着。
                    openCodeBusy = false
                }
            }
        },
    )
}

private fun Long.toReadableSize(context: Context): String = Formatter.formatShortFileSize(context, this)

private fun AlpineInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != AlpineInstallStage.DOWNLOADING || totalBytes <= 0L) {
        return stageName
    }
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    return context.getString(R.string.linux_progress_percent, stageName, percent)
}

private fun DebianInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != DebianInstallStage.DOWNLOADING || totalBytes <= 0L) return stageName
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    return context.getString(R.string.linux_progress_percent, stageName, percent)
}

private fun PackageProfileInstallProgress.summary(context: Context, profileTitle: String): String =
    when (stage) {
        PackageProfileInstallStage.CHECKING -> context.getString(R.string.linux_profile_stage_checking)
        PackageProfileInstallStage.DOWNLOADING -> if (totalBytes > 0L) {
            context.getString(
                R.string.linux_profile_stage_downloading_percent,
                profileTitle,
                (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L),
            )
        } else {
            context.getString(R.string.linux_profile_stage_downloading, profileTitle)
        }
        // detailRes 指向的文案不带格式化参数（见 LinuxPackageProfile.installHintRes 的约定），
        // 直接取；万一将来有人写了占位符，回落到通用文案而不是让安装页崩溃。
        PackageProfileInstallStage.INSTALLING ->
            detailRes?.let { res -> runCatching { context.getString(res) }.getOrNull() }
                ?: context.getString(R.string.linux_profile_stage_installing, profileTitle)
        PackageProfileInstallStage.COMPLETE -> context.getString(R.string.linux_profile_stage_complete)
    }

private fun ApkAnalysisInstallProgress.summary(context: Context): String {
    val stageName = stage.displayName(context)
    if (stage != ApkAnalysisInstallStage.DOWNLOADING || totalBytes <= 0L) {
        return stageName
    }
    val percent = (downloadedBytes * 100L / totalBytes).coerceIn(0L, 100L)
    val name = when (artifactName) {
        "jadx" -> "JADX"
        "apktool" -> "Apktool"
        "smali" -> "smali"
        "baksmali" -> "baksmali"
        else -> context.getString(R.string.linux_tool)
    }
    return context.getString(R.string.linux_tool_progress_percent, stageName, name, percent)
}

private fun AlpineInstallResult.isFailure(): Boolean = when (this) {
    AlpineInstallResult.AlreadyReady,
    is AlpineInstallResult.BaseInstalled,
    is AlpineInstallResult.ToolsInstalled,
    -> false
    else -> true
}

private fun DebianInstallResult.isFailure(): Boolean = when (this) {
    DebianInstallResult.AlreadyReady,
    is DebianInstallResult.BaseInstalled,
    is DebianInstallResult.ToolsInstalled,
    -> false
    else -> true
}

private fun PackageProfileInstallResult.isFailure(): Boolean = when (this) {
    PackageProfileInstallResult.AlreadyReady,
    PackageProfileInstallResult.Installed,
    -> false
    else -> true
}

private fun ApkAnalysisInstallResult.isFailure(): Boolean = when (this) {
    ApkAnalysisInstallResult.AlreadyReady,
    ApkAnalysisInstallResult.Installed,
    -> false
    else -> true
}

private fun AlpineInstallResult.toMessage(context: Context): String = when (this) {
    AlpineInstallResult.AlreadyReady -> context.getString(R.string.linux_already_ready)
    is AlpineInstallResult.BaseInstalled -> context.getString(R.string.linux_base_install_complete, version)
    is AlpineInstallResult.ToolsInstalled -> context.getString(R.string.linux_install_complete, version)
    AlpineInstallResult.BaseNotInstalled -> context.getString(R.string.linux_base_required)
    is AlpineInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    AlpineInstallResult.RootUnavailable -> context.getString(R.string.linux_root_unavailable)
    AlpineInstallResult.BusyBoxUnavailable -> context.getString(R.string.linux_busybox_unavailable)
    AlpineInstallResult.EnvironmentUnavailable -> context.getString(R.string.linux_environment_unavailable)
    is AlpineInstallResult.Failed -> message ?: context.getString(R.string.linux_stage_failed, stage.displayName(context))
}

private fun DebianInstallResult.toMessage(context: Context): String = when (this) {
    DebianInstallResult.AlreadyReady -> context.getString(R.string.linux_debian_already_ready)
    is DebianInstallResult.BaseInstalled -> context.getString(R.string.linux_debian_base_install_complete, version)
    is DebianInstallResult.ToolsInstalled -> context.getString(R.string.linux_debian_install_complete, version)
    DebianInstallResult.BaseNotInstalled -> context.getString(R.string.linux_base_required)
    is DebianInstallResult.UnsupportedAbi -> context.getString(R.string.linux_unsupported_abi, abi)
    DebianInstallResult.RootUnavailable -> context.getString(R.string.linux_root_unavailable)
    DebianInstallResult.BusyBoxUnavailable -> context.getString(R.string.linux_busybox_unavailable)
    DebianInstallResult.EnvironmentUnavailable -> context.getString(R.string.linux_environment_unavailable)
    is DebianInstallResult.Failed -> message ?: context.getString(R.string.linux_stage_failed, stage.displayName(context))
}

private fun PackageProfileInstallResult.toMessage(
    context: Context,
    profileTitle: String,
): String = when (this) {
    PackageProfileInstallResult.AlreadyReady ->
        context.getString(R.string.linux_profile_already_ready, profileTitle)
    PackageProfileInstallResult.EnvironmentNotReady -> context.getString(R.string.linux_base_required)
    is PackageProfileInstallResult.DependencyMissing -> {
        val dependencyTitle = packageProfileUis
            .firstOrNull { it.profile.id == profileId }
            ?.let { context.getString(it.titleRes) }
            ?: profileId
        context.getString(R.string.linux_profile_dependency_missing, dependencyTitle)
    }
    PackageProfileInstallResult.Installed ->
        context.getString(R.string.linux_profile_installed, profileTitle)
    is PackageProfileInstallResult.Failed -> context.getString(
        R.string.linux_profile_stage_failed,
        PackageProfileInstallProgress(stage).summary(context, profileTitle),
    )
}

private fun ApkAnalysisInstallResult.toMessage(context: Context): String = when (this) {
    ApkAnalysisInstallResult.AlreadyReady -> context.getString(R.string.linux_apk_analysis_ready)
    ApkAnalysisInstallResult.EnvironmentNotReady -> context.getString(R.string.linux_base_required)
    is ApkAnalysisInstallResult.InsufficientSpace ->
        context.getString(
            R.string.linux_insufficient_space,
            requiredBytes.toReadableSize(context),
            availableBytes.toReadableSize(context),
        )
    ApkAnalysisInstallResult.Installed -> context.getString(R.string.linux_apk_analysis_installed)
    is ApkAnalysisInstallResult.Failed -> context.getString(R.string.linux_apk_stage_failed, stage.displayName(context))
}

private fun AlpineInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        AlpineInstallStage.CHECKING -> R.string.linux_stage_checking
        AlpineInstallStage.DOWNLOADING -> R.string.linux_stage_downloading
        AlpineInstallStage.EXTRACTING -> R.string.linux_stage_extracting
        AlpineInstallStage.INSTALLING_TOOLS -> R.string.linux_stage_installing_tools
        AlpineInstallStage.COMPLETE -> R.string.linux_stage_complete
    },
)

private fun DebianInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        DebianInstallStage.CHECKING -> R.string.linux_stage_checking
        DebianInstallStage.DOWNLOADING -> R.string.linux_stage_downloading
        DebianInstallStage.EXTRACTING -> R.string.linux_stage_extracting
        DebianInstallStage.INSTALLING_TOOLS -> R.string.linux_stage_installing_tools
        DebianInstallStage.COMPLETE -> R.string.linux_stage_complete
    },
)

private fun ApkAnalysisInstallStage.displayName(context: Context): String = context.getString(
    when (this) {
        ApkAnalysisInstallStage.CHECKING -> R.string.linux_apk_stage_checking
        ApkAnalysisInstallStage.DOWNLOADING -> R.string.linux_apk_stage_downloading
        ApkAnalysisInstallStage.PREPARING -> R.string.linux_apk_stage_preparing
        ApkAnalysisInstallStage.INSTALLING_JAVA -> R.string.linux_apk_stage_installing_java
        ApkAnalysisInstallStage.ACTIVATING -> R.string.linux_apk_stage_activating
        ApkAnalysisInstallStage.VERIFYING -> R.string.linux_apk_stage_verifying
        ApkAnalysisInstallStage.COMPLETE -> R.string.linux_apk_stage_complete
    },
)
