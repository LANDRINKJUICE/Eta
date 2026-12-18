package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import io.github.mangi.eta.agent.terminal.DaemonStartResult
import io.github.mangi.eta.agent.terminal.DetachedTask
import io.github.mangi.eta.agent.terminal.DetachedTaskStatus
import io.github.mangi.eta.agent.terminal.DetachedTaskSupervisor
import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.agent.terminal.EtaLayoutMigration
import io.github.mangi.eta.agent.terminal.EtaLayoutMode
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.LinuxExecutionBackend
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.datastore.SettingsDataStore
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 管理 Linux 环境内的 Magpie 网关进程。
 *
 * 二进制由 [PinnedLinuxToolInstaller] 安装，本类只负责启停、就绪探测与面板入口；
 * 停止由会话页菜单项的长按触发，最终会把标记命中的进程与按可执行位置命中的进程都收掉；
 * Magpie 自身的模型服务商配置仍走它自己的 CLI 与配置文件，这里不做代理。
 *
 * `serve --web` 以同一进程提供两件事：网关 API 在 3425（供内置 Provider 使用），
 * 面板在 3430（供系统浏览器打开）。就绪探测看 3430。
 */
internal class MagpieGatewayManager(
    context: Context,
    private val distribution: LinuxDistribution,
) {

    private val appContext = context.applicationContext

    private fun rootfsPath(): String =
        LinuxEnvironmentPaths.rootfsDir(appContext, distribution).absolutePath

    // 与 AgentLocalTools 一致：必须给出 rootfs，否则 supervisor 取不到路径，
    // 直接返回「Linux rootfs 未配置」，进程不会被拉起。
    // 用 provider 而非固定值：发行版或 backend 变化后 rootfs 会换，supervisor 需跟着取新值。
    private val supervisor = DetachedTaskSupervisor(
        logger = AndroidAgentLogger,
        recordsFile = DetachedTaskSupervisor.defaultRecordsFile(appContext),
        linuxRootfsPathProvider = { rootfsPath() },
        linuxSharedMountsProvider = { SharedFolderMounts.current() },
    )

    /** 启动、停止、卸载互斥；UI 里有两份实例，串行化后才不会一边删一边起。 */
    private val mutex = Mutex()

    /** 停止请求标记：就绪等待见到它就提前收工，别让停止排队等满启动超时。 */
    @Volatile
    private var stopRequested = false

    private fun environment(): TerminalEnvironment = when (distribution) {
        LinuxDistribution.ALPINE -> TerminalEnvironment.ALPINE
        LinuxDistribution.DEBIAN -> TerminalEnvironment.DEBIAN
    }

    private fun toolLayoutReady(): Boolean = EtaLayout.toolLayoutReady(appContext.filesDir)
    private fun homeLayoutReady(): Boolean = EtaLayout.homeLayoutReady(appContext.filesDir)

    /** rootfs 内可执行的 magpie 路径；chroot 与 PRoot 的落点不同。 */
    private fun magpiePath(): String? {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return null
        if (toolLayoutReady()) {
            return if (EtaLayout.toolHostPath(appContext.filesDir, distribution, "magpie").isFile) {
                "/opt/eta/magpie"
            } else {
                null
            }
        }
        val local = File(rootfs, "usr/local/bin/magpie")
        if (local.canExecute()) return "/usr/local/bin/magpie"
        if (LinuxEnvironmentPaths.backendOf(rootfs.absolutePath) == LinuxExecutionBackend.PROOT) {
            val opt = File(rootfs, "opt/eta/magpie")
            if (opt.canExecute()) return "/opt/eta/magpie"
        }
        return null
    }

    private fun xdgEnv(): String =
        if (toolLayoutReady() && !homeLayoutReady()) {
            "XDG_CONFIG_HOME=${shellQuote(EtaLayout.linuxDataPath("magpie/config"))} " +
                "XDG_DATA_HOME=${shellQuote(EtaLayout.linuxDataPath("magpie/data"))} " +
                "XDG_CACHE_HOME=${shellQuote(EtaLayout.linuxDataPath("magpie/cache"))} " +
                "XDG_STATE_HOME=${shellQuote(EtaLayout.linuxDataPath("magpie/state"))} "
        } else {
            "XDG_CONFIG_HOME=/root/.config "
        }

    /** 网关是否已安装。 */
    suspend fun installed(): Boolean = withContext(Dispatchers.IO) { magpiePath() != null }

    /**
     * 磁盘上是否留有 magpie 的任何痕迹；安装失败留下的 `.installing` 也算，
     * 否则那条残留既卸不掉、界面上也看不到。
     */
    suspend fun present(): Boolean = withContext(Dispatchers.IO) {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext false
        listOf(
            File(rootfs, "usr/local/bin/magpie"),
            File(rootfs, "opt/eta/magpie"),
            File(rootfs, "opt/eta/magpie.installing"),
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "magpie"),
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "bin/magpie"),
            File(rootfs, LinuxPackageProfiles.MAGPIE.markerName),
        ).any { file ->
            // 断链也算残留：程序目录被删后，bin 下的软链还在。
            file.exists() || file.isDirectory ||
                runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
        }
    }

    /** 全部 magpie 守护任务记录（带存活状态）；停止时要逐条收，不能只取一条。 */
    private fun gatewayTasks(): List<DetachedTaskStatus> =
        supervisor.list().filter {
            it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }

    /**
     * 记录是否属于当前 rootfs。
     *
     * Alpine 与 Debian 是两个 rootfs，容器内路径完全一样；不区分的话，在 B 里长按停止
     * 会把 A 里正在跑的实例一起收掉。升级前写下的旧记录没有这个标记，按原样放行。
     */
    private fun belongsToThisRootfs(command: String): Boolean {
        if (!command.contains(ROOTFS_ENV)) return true
        return command.contains(rootfsPath())
    }

    /** 从任务命令行里取回启动时注入的面板密钥；旧记录缺这个标记时为 null。 */
    private fun taskKey(task: DetachedTask): String? =
        KEY_REGEX.find(task.command)?.groupValues?.get(1)

    /** supervisor 记录里仍有存活的 magpie 任务。 */
    suspend fun running(): Boolean = withContext(Dispatchers.IO) {
        supervisor.list().any {
            it.running && it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }
    }

    /** 面板端口是否已能建立连接。 */
    suspend fun reachable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { it.connect(InetSocketAddress(GATEWAY_HOST, PANEL_PORT), PROBE_TIMEOUT_MS) }
            true
        }.getOrDefault(false)
    }

    private suspend fun awaitReady(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (stopRequested) return false
            if (reachable()) return true
            delay(500)
        }
        return reachable()
    }

    /** 面板访问密钥：magpie 用 MAGPIE_WEB_KEY 固定它，浏览器用 ?k= 直接进入。 */
    private suspend fun panelKey(): String {
        val stored = SettingsDataStore.magpiePanelKey()
        if (stored != null) return stored
        // MAGPIE_WEB_KEY 要求 ≥16 字符且仅含 [A-Za-z0-9-._~]，32 位 hex 与之兼容。
        val generated = java.util.UUID.randomUUID().toString().replace("-", "")
        SettingsDataStore.setMagpiePanelKey(generated)
        return generated
    }

    /** 交给系统浏览器打开的面板地址，携带已固定的访问密钥。 */
    suspend fun panelUrl(): String = "$PANEL_URL/?k=${panelKey()}"

    /** 启动网关；已可用时直接返回 true。就绪等待失败会回收残留任务。 */
    suspend fun start(): Boolean {
        EtaLayoutMigration.ensure(appContext)
        EtaLayoutMigration.ensureToolLayout(appContext)
        EtaLayoutMigration.ensureHomeLayout(appContext)
        val v2 = TerminalRuntime.layoutMode == EtaLayoutMode.V2
        val first = mutex.withLock { startLocked() }
        if (first || !v2) return first
        EtaLayoutMigration.fallbackToLegacy(appContext, "magpie_start_failed")
        return mutex.withLock { startLocked() }
    }

    private suspend fun startLocked(): Boolean {
        // supervisor.start 内部用 ProcessBuilder + waitFor，最长阻塞 10 秒，必须离开主线程。
        val executable = withContext(Dispatchers.IO) { magpiePath() } ?: return false
        if (reachable()) return true
        if (running()) stopLocked()
        val environment = environment()
        val identity = TerminalRuntime.defaultIdentity(environment, rootfsPath())
        val webKey = panelKey()
        // chroot 与 PRoot 都以 HOME=/root 进入 rootfs（见 ProotCommandBuilder 的 env 前缀）。
        val started = withContext(Dispatchers.IO) {
            supervisor.start(
                // 面板密钥是全局唯一值，两个发行版会撞同一个 key；再注入一个 rootfs 标记，
                // 停止时要求两个条件同时成立，避免误杀另一个发行版的网关。
                command = "HOME=/root ${xdgEnv()}MAGPIE_WEB_KEY=$webKey " +
                    "ETA_MAGPIE_ROOTFS=${shellQuote(rootfsPath())} " +
                    "exec ${shellQuote(executable)} serve --web=$PANEL_ADDR",
                cwd = "/root",
                identity = identity,
                environment = environment,
                commandTask = false,
                description = TASK_DESCRIPTION,
            ) is DaemonStartResult.Started
        }
        AndroidAgentLogger.info(
            "Magpie action=start outcome=${if (started) "submitted" else "failed"} identity=$identity",
        )
        if (!started) return false
        val ready = awaitReady(START_TIMEOUT_MS)
        if (!ready) stopLocked()
        return ready
    }

    /**
     * 停止网关；没有运行中的任务也视为成功。
     *
     * **要处理全部记录，并在进程组之外再扫一遍 `/proc`。** 两个原因：
     * 1. 每次 [start] 都会生成一条新记录：重复点开、App 重启后残留，都可能同时存在多个实例，
     *    只停一条其余会留成孤儿；
     * 2. magpie 的插件宿主（bun）各自 `setsid`，进程组与主进程不同——实测三个进程分属
     *    三个 pgid，`kill -9 -<主进程>` 只覆盖第一组，另两个收不到。
     *
     * 补收用启动时注入的 `MAGPIE_WEB_KEY` 作标记：它写进每个子进程的环境变量，
     * 且持久化在 DataStore，App 重启后仍能取回，所以不依赖内存状态。
     *
     * 标记只覆盖「Eta 拉起过」的进程；用户自己在终端里起的 `magpie` 没有标记，
     * 所以再按可执行位置补收一遍（`/usr/local/bin/magpie` 或 PRoot 下的 `/opt/eta/magpie`），
     * 两遍都扫完再回读确认。
     */
    suspend fun stop(): Boolean {
        stopRequested = true
        return try {
            mutex.withLock { stopLocked() }
        } finally {
            stopRequested = false
        }
    }

    /** [stop] 的实际实现；调用方必须已持有 [mutex]。 */
    private suspend fun stopLocked(): Boolean = withContext(Dispatchers.IO) {
        // 先取记录再停：supervisor.stop 成功后会删掉记录，之后就拿不到它的命令行。
        val tasks = gatewayTasks()
        var allStopped = true
        for (status in tasks) {
            val ok = supervisor.stop(status.task.id, gracefulWaitMs = STOP_GRACE_MS)
            // 已经退出的记录停失败不算错（记录可能已被清理）。
            if (!ok && status.running) allStopped = false
            AndroidAgentLogger.info(
                "Magpie action=stop outcome=${if (ok) "succeeded" else "skipped"} id=${status.task.id}",
            )
        }
        // 密钥可能来自持久化存储，也可能来自旧记录的命令行；两者都算。
        // 空值必须滤掉：`MAGPIE_WEB_KEY=` 会匹配到所有「有该变量但值为空」的进程。
        val keys = buildList {
            SettingsDataStore.magpiePanelKey()?.let { add(it) }
            for (status in tasks) taskKey(status.task)?.let { add(it) }
        }.filter { it.isNotBlank() }.distinct()
        val keyList = keys.joinToString(" ") { shellQuote(it) }
        val keySweep = if (keys.isEmpty()) {
            ""
        } else {
            """
            rootfs_path=${shellQuote(rootfsPath())}
            for key in $keyList; do
              for p in /proc/[0-9]*; do
                [ -r "${'$'}p/environ" ] || continue
                env=${'$'}(tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null)
                printf '%s\n' "${'$'}env" | grep -qx "MAGPIE_WEB_KEY=${'$'}key" || continue
                printf '%s\n' "${'$'}env" | grep -qx "ETA_MAGPIE_ROOTFS=${'$'}rootfs_path" || continue
                pid=${'$'}{p#/proc/}
                [ "${'$'}pid" = "${'$'}${'$'}" ] || kill -9 "${'$'}pid" 2>/dev/null
              done
            done
            """.trimIndent()
        }
        // 只认命令行第一个参数：包装脚本被 exec 后 argv[0] 就是这两个位置之一，
        // 而扫尾脚本自己的 argv[0] 是 /bin/sh，不会被误杀。
        val pathSweep = """
            self_root=${'$'}(stat -L -c '%d:%i' / 2>/dev/null || true)
            for p in /proc/[0-9]*; do
              [ -n "${'$'}self_root" ] || break
              [ -r "${'$'}p/cmdline" ] || continue
              first=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 1p)
              case "${'$'}first" in
                /usr/local/bin/magpie|/opt/eta/bin/magpie|/opt/eta/magpie|magpie)
                  pid=${'$'}{p#/proc/}
                  [ "${'$'}pid" = "${'$'}${'$'}" ] && continue
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  kill -9 "${'$'}pid" 2>/dev/null
                  ;;
              esac
            done
        """.trimIndent()
        val sweepResult = InstallerShellRunner.run(
            command = keySweep + "\n" + pathSweep,
            timeoutSeconds = STOP_SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 同样条件再跑一遍，只打印剩余 pid；输出为空才算停干净。
        val keyCheck = if (keys.isEmpty()) {
            ""
        } else {
            """
            rootfs_path=${shellQuote(rootfsPath())}
            for key in $keyList; do
              for p in /proc/[0-9]*; do
                [ -r "${'$'}p/environ" ] || continue
                env=${'$'}(tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null)
                printf '%s\n' "${'$'}env" | grep -qx "MAGPIE_WEB_KEY=${'$'}key" || continue
                printf '%s\n' "${'$'}env" | grep -qx "ETA_MAGPIE_ROOTFS=${'$'}rootfs_path" || continue
                echo "ETA_MAGPIE_LEFT:${'$'}{p#/proc/}"
              done
            done
            """.trimIndent()
        }
        val pathCheck = """
            self_root=${'$'}(stat -L -c '%d:%i' / 2>/dev/null || true)
            for p in /proc/[0-9]*; do
              [ -n "${'$'}self_root" ] || break
              [ -r "${'$'}p/cmdline" ] || continue
              first=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 1p)
              case "${'$'}first" in
                /usr/local/bin/magpie|/opt/eta/bin/magpie|/opt/eta/magpie|magpie)
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  echo "ETA_MAGPIE_LEFT:${'$'}{p#/proc/}"
                  ;;
              esac
            done
        """.trimIndent()
        val verify = InstallerShellRunner.run(
            command = keyCheck + "\n" + pathCheck,
            timeoutSeconds = STOP_SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 只认带前缀的行：登录 shell 的 /etc/profile 可能往 stdout 打裸数字。
        val leftoverPids = verify.output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith(LEFT_PREFIX) }
            .map { it.removePrefix(LEFT_PREFIX) }
            .toList()
        val clean = allStopped && verify.exitCode == 0 && leftoverPids.isEmpty()
        // 只记数量，不把密钥写进日志；扫尾/回读的退出码要留下，否则分不清「没起来」和「有残留」。
        AndroidAgentLogger.info(
            "Magpie action=stop-sweep outcome=${if (clean) "succeeded" else "failed"} " +
                "keys=${keys.size} sweepExit=${sweepResult.exitCode} verifyExit=${verify.exitCode} " +
                "leftover=${leftoverPids.size}",
        )
        clean
    }

    /**
     * 卸载网关：先停进程，再删二进制、数据、安装暂存目录与完成标记，删完回读确认，
     * 最后清掉首次运行授权。数据目录一并删除，避免重装后残留旧 Provider/授权。
     */
    suspend fun uninstall(): Boolean = mutex.withLock {
        uninstallLocked()
    }

    private suspend fun uninstallLocked(): Boolean = withContext(Dispatchers.IO) {
        // 还有存活进程时不删二进制，否则会留下一个「程序没了但进程还在跑」的僵尸。
        // 扫尾校验本身失败（rootfs 异常等）不算残留，只有确实还有任务存活才阻断，
        // 避免环境异常时卡在既卸不掉又装不了的状态。
        if (!stopLocked() && running()) return@withContext false
        // 二进制与 marker 都在 rootfs 内、属主是 root，App 进程的 File.delete() 删不动。
        // 与安装时写 marker 同一套路径；用 -r 兜住安装失败留下的 .installing 暂存目录。
        val paths = listOf(
            "/opt/eta/bin/magpie",
            "/opt/eta/magpie",
            "/opt/eta/magpie.installing",
            "/workspace/eta/data/magpie",
            "/usr/local/bin/magpie",
            "/root/.config/magpie",
            "/root/.local/share/magpie",
            "/root/.cache/magpie",
            "/root/.local/state/magpie",
            "/${LinuxPackageProfiles.MAGPIE.markerName}",
        )
        val command = "rm -rf " + paths.joinToString(" ") { shellQuote(it) }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = UNINSTALL_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // rm -rf 对不存在的路径也返回 0，删完要逐条回读，回读为空才算真卸掉。
        val leftovers = if (result.exitCode != 0) {
            emptyList()
        } else {
            InstallerShellRunner.run(
                command = "for f in " + paths.joinToString(" ") { shellQuote(it) } +
                    "; do { [ -e \"${'$'}f\" ] || [ -L \"${'$'}f\" ]; } && echo \"${'$'}f\"; done; exit 0",
                timeoutSeconds = STOP_SWEEP_TIMEOUT_SECONDS,
                environment = environment(),
                linuxRootfsPath = rootfsPath(),
            ).output.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.toList()
        }
        val removed = result.exitCode == 0 && leftovers.isEmpty()
        val hostCleanup = if (removed && toolLayoutReady()) {
            LinuxToolHostCleanup.remove(
                rootfsPath(),
                listOf("opt/eta/magpie", "opt/eta/magpie.installing"),
            )
        } else {
            true
        }
        val success = removed && hostCleanup
        if (success) SettingsDataStore.setMagpieFirstRunConfirmed(false)
        AndroidAgentLogger.info(
            "Magpie action=uninstall outcome=${if (success) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} remaining=${leftovers.size} hostCleanup=$hostCleanup outputChars=${result.output.length}",
        )
        success
    }

    companion object {
        private const val GATEWAY_HOST = "127.0.0.1"

        /** 面板端口，magpie 的默认值。网关 API 仍在 3425。 */
        private const val PANEL_PORT = 3430
        private const val PANEL_ADDR = "$GATEWAY_HOST:$PANEL_PORT"
        private const val TASK_DESCRIPTION = "magpie-gateway"

        /** 启动命令里的 rootfs 身份标记名；密钥是全局唯一值，靠它区分两个发行版。 */
        private const val ROOTFS_ENV = "ETA_MAGPIE_ROOTFS="

        /** 回读时打印的行前缀；只认它，避免把登录 shell 的裸数字当成残留 pid。 */
        private const val LEFT_PREFIX = "ETA_MAGPIE_LEFT:"
        private const val PROBE_TIMEOUT_MS = 800
        private const val START_TIMEOUT_MS = 20_000L
        /**
         * 停止时留给 magpie 优雅退出的宽限。它收到 SIGTERM 后要排空网关(默认 7s)、
         * 保存会话(≤5s)、再让插件宿主自行结束(≤20s)，期间会连带清理 bun 子进程树；
         * 宽限不足就会在主进程完成回收前 SIGKILL，留下孤儿 bun。取 40s 覆盖最坏路径。
         */
        private const val STOP_GRACE_MS = 40_000L
        private const val UNINSTALL_TIMEOUT_SECONDS = 30L

        /** 补收脱离进程组的插件宿主与回读校验的上限；扫描 /proc 很快，留足余量即可。 */
        private const val STOP_SWEEP_TIMEOUT_SECONDS = 15L

        /** 从任务命令行里取回启动时注入的面板密钥（32 位 hex）。 */
        private val KEY_REGEX = Regex("""MAGPIE_WEB_KEY=([A-Za-z0-9._~-]{16,})""")

        /** 面板根地址，不含访问密钥；对外入口是 [panelUrl]。 */
        private const val PANEL_URL = "http://$GATEWAY_HOST:$PANEL_PORT"
    }
}
