package io.github.mangi.eta

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import io.github.mangi.eta.agent.symbiote.SymbioteBridge
import io.github.mangi.eta.agent.symbiote.SymbioteEngine
import io.github.mangi.eta.agent.symbiote.SymbioteIndex
import io.github.mangi.eta.agent.symbiote.SymbioteLoader
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.hook.support.HookInstallation
import io.github.mangi.eta.core.ModuleConfig
import io.github.mangi.eta.core.ModuleLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.hook.aimemory.ColorOsMemoryHooks
import io.github.mangi.eta.hook.colordirect.ColorDirectHooks
import io.github.mangi.eta.hook.google.GoogleAppHooks
import io.github.mangi.eta.hook.google.GoogleEligibilityHooks
import io.github.mangi.eta.hook.hyperos.HyperOsLauncherHooks
import io.github.mangi.eta.hook.hyperos.HyperOsScreenSearchHooks
import io.github.mangi.eta.hook.system.SystemServerHooks
import io.github.mangi.eta.hook.system.SystemUiHooks

class ModuleMain : XposedModule() {

    private val logger = ModuleLogger(this)
    private var currentProcessName: String? = null
    // 当前未启用热重载；保留句柄用于未来显式 unhook/replace，而不是维持 Hook 生效。
    private val hookHandles = mutableListOf<HookHandle>()
    // 持有 Bridge 引用，避免被 GC 后 socket 被回收。
    private val symbioteBridges = mutableListOf<SymbioteBridge>()
    private val startedSymbioteBridges = mutableSetOf<String>()
    // 仅主进程读取一次；子进程保持空索引，不启动 Bridge。
    private var symbioteIndex: SymbioteIndex = SymbioteIndex()

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        currentProcessName = param.processName
        val mainProcess = isMainProcess(param.processName)
        if (!shouldKeepLifecycleCallbacks(param)) {
            logger.info("Symbiote 诊断: detach, process=${param.processName}, main=$mainProcess, reason=非系统应用子进程")
            detach()
            return
        }
        // 缓存框架提供的只读 remote preferences，供所有 hook 拦截回调即时读取。
        // getRemotePreferences 是 XposedInterface 的方法，XposedModule 继承自其 Wrapper 可直接调用。
        // 调用失败时保留历史默认行为，但必须留下可诊断日志，不能伪装成配置同步正常。
        val remotePreferences = try {
            getRemotePreferences(Prefs.GROUP)
        } catch (exception: Exception) {
            logger.warn("RemotePreferences 不可用，将使用兼容默认值: ${exception.safeLogType()}")
            null
        }
        Prefs.attachRemote(remotePreferences)

        // Symbiote 索引只在主进程读取，避免子进程重复开销。
        if (mainProcess) {
            symbioteIndex = readSymbioteIndex()
            logger.info(
                "Symbiote 诊断: 索引已读取, process=${param.processName}, " +
                    "entries=${symbioteIndex.entries.size}, targets=${symbioteIndex.entries.keys}"
            )
        }

        logger.debug {
            "模块已加载 process=${param.processName}, framework=$frameworkName($frameworkVersionCode), api=$apiVersion"
        }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        recordInstallation(SystemServerHooks.install(this, logger, param.classLoader))
    }

    override fun onPackageReady(param: PackageReadyParam) {
        when (param.packageName) {
            in ModuleConfig.XIAOMI_LAUNCHER_PACKAGES -> {
                if (param.isFirstPackage && currentProcessName == param.packageName) {
                    recordInstallation(HyperOsLauncherHooks.install(this, logger, param.classLoader))
                }
            }

            ModuleConfig.SYSTEM_UI_PACKAGE -> {
                if (currentProcessName == ModuleConfig.SYSTEM_UI_PACKAGE) {
                    recordInstallation(SystemUiHooks.install(this, logger, param.classLoader))
                }
            }

            ModuleConfig.GOOGLE_PACKAGE -> {
                if (isCurrentPackageProcess(ModuleConfig.GOOGLE_PACKAGE)) {
                    recordInstallation(
                        HookInstallation.combine(
                            group = "Google",
                            installations = listOf(
                                GoogleEligibilityHooks.install(this, logger, param.classLoader),
                                GoogleAppHooks.install(this, logger, param.classLoader)
                            )
                        )
                    )
                }
            }

            ModuleConfig.COLOR_DIRECT_PACKAGE -> {
                if (isCurrentPackageProcess(ModuleConfig.COLOR_DIRECT_PACKAGE)) {
                    recordInstallation(
                        ColorDirectHooks.install(this, logger, param.classLoader, param.applicationInfo)
                    )
                }
            }

            ModuleConfig.COLOROS_MEMORY_PACKAGE -> {
                if (currentProcessName == ModuleConfig.COLOROS_MEMORY_PACKAGE) {
                    recordInstallation(
                        ColorOsMemoryHooks.install(this, logger, param.classLoader, param.applicationInfo)
                    )
                }
            }

            ModuleConfig.XIAOAI_PACKAGE -> {
                if (isCurrentPackageProcess(ModuleConfig.XIAOAI_PACKAGE)) {
                    recordInstallation(HyperOsScreenSearchHooks.install(this, logger, param.classLoader))
                }
            }
        }

        // Symbiote：只在主进程、且索引里登记了该包时启动。
        if (currentProcessName == param.packageName) {
            val hasSymbiote = symbioteIndex.hasAnyFor(param.packageName)
            logger.info(
                "Symbiote 诊断: package=${param.packageName}, hasSymbiote=$hasSymbiote, " +
                    "ids=${symbioteIndex.idsFor(param.packageName)}"
            )
            if (hasSymbiote) {
                val runtimes = symbioteIndex.runtimesFor(param.packageName)
                if (runtimes.isEmpty()) {
                    logger.warn("Symbiote 诊断: ${param.packageName} 索引有 id 但缺少 runtime 元信息")
                }
                runtimes.forEach { runtime ->
                    SymbioteLoader.load(
                        module = this,
                        logger = logger.scoped("Symbiote/${runtime.id}"),
                        classLoader = param.classLoader,
                        runtime = runtime,
                    )
                }
                if (runtimes.isNotEmpty()) {
                    startSymbioteBridge(param)
                }
            }
        }
    }

    private fun startSymbioteBridge(param: PackageReadyParam) {
        if (!startedSymbioteBridges.add(param.packageName)) {
            logger.info("SymbioteBridge: ${param.packageName} 已启动，跳过重复")
            return
        }
        runCatching {
            val scoped = logger.scoped("Symbiote")
            val engine = SymbioteEngine(
                packageName = param.packageName,
                classLoader = param.classLoader,
                logger = scoped,
            )
            val bridge = SymbioteBridge(
                packageName = param.packageName,
                engine = engine,
                logger = scoped,
            )
            if (!bridge.start()) {
                // socket 创建失败时允许后续 onPackageReady 重试。
                startedSymbioteBridges.remove(param.packageName)
                return@runCatching
            }
            symbioteBridges += bridge
        }.onFailure { throwable ->
            // 失败时允许后续 onPackageReady 重试。
            startedSymbioteBridges.remove(param.packageName)
            logger.warn("Symbiote 启动失败: ${throwable.safeLogType()}")
        }
    }

    private fun readSymbioteIndex(): SymbioteIndex = runCatching {
        val prefs = getRemotePreferences(SymbioteIndex.REMOTE_GROUP)
        SymbioteIndex.parse(prefs.getString(SymbioteIndex.REMOTE_INDEX_KEY, null))
    }.onFailure { throwable ->
        logger.warn("Symbiote 索引读取失败: ${throwable.safeLogType()}")
    }.getOrDefault(SymbioteIndex())

    private fun recordInstallation(installation: HookInstallation) {
        hookHandles += installation.handles
        logger.scoped(installation.report.group).info(installation.report.summary())
    }

    private fun isCurrentPackageProcess(packageName: String): Boolean {
        val processName = currentProcessName ?: return false
        return isPackageProcess(processName, packageName)
    }

    /**
     * 白名单只决定「哪些进程值得保留生命周期回调」。
     *
     * 系统应用维持原有精确匹配；其余应用只保留主进程，
     * 让 Symbiote 有机会在 onPackageReady 中按索引启动，
     * 同时避免为子进程（push、service 等）承担额外开销。
     */
    private fun shouldKeepLifecycleCallbacks(param: ModuleLoadedParam): Boolean {
        if (param.isSystemServer) return true
        val processName = param.processName
        if (processName in ModuleConfig.XIAOMI_LAUNCHER_PACKAGES ||
            processName == ModuleConfig.SYSTEM_UI_PACKAGE ||
            isPackageProcess(processName, ModuleConfig.GOOGLE_PACKAGE) ||
            isPackageProcess(processName, ModuleConfig.COLOR_DIRECT_PACKAGE) ||
            processName == ModuleConfig.COLOROS_MEMORY_PACKAGE ||
            isPackageProcess(processName, ModuleConfig.XIAOAI_PACKAGE)
        ) {
            return true
        }
        return isMainProcess(processName)
    }

    private fun isMainProcess(processName: String): Boolean =
        processName == processName.substringBefore(':')

    private fun isPackageProcess(processName: String, packageName: String): Boolean =
        processName == packageName || processName.startsWith("$packageName:")
}
