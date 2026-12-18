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
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 管理 Linux 环境内的 DeepSeek Harness（dsh）网页面板进程。
 *
 * 程序与 pnpm 由 [LinuxPackageProfiles.DSH] 安装进容器，本类只负责启停与面板入口；
 * 不集成 provider，也不做能力桥，dsh 完全作为外部程序在容器里运行。
 *
 * `dsh web --no-open --port 4097` 把面板地址（含 token）打到自己的日志，
 * 面板入口从日志里读地址，交给系统浏览器打开。
 */
internal class DshRuntimeManager(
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

    private fun environment(): TerminalEnvironment = when (distribution) {
        LinuxDistribution.ALPINE -> TerminalEnvironment.ALPINE
        LinuxDistribution.DEBIAN -> TerminalEnvironment.DEBIAN
    }

    /** 本次启动使用的实例标记，供 stop 扫尾时按环境变量找回漏网进程。 */
    private var instanceTag: String? = null

    private fun toolLayoutReady(): Boolean = EtaLayout.toolLayoutReady(appContext.filesDir)

    private fun homeLayoutReady(): Boolean = EtaLayout.homeLayoutReady(appContext.filesDir)

    private fun dshPackageHost(): File =
        if (toolLayoutReady()) {
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "lib/node_modules/@deepseek-ai/dsh")
        } else {
            File(rootfsPath(), "usr/local/lib/node_modules/@deepseek-ai/dsh")
        }

    private fun dshHomePath(): String = "/root/.dsh"

    private fun dshExecutablePath(): String =
        if (toolLayoutReady()) EtaLayout.linuxToolPath(distribution, "bin/dsh") else "/usr/local/bin/dsh"

    private fun xdgEnv(): String =
        if (toolLayoutReady() && !homeLayoutReady()) {
            "XDG_CONFIG_HOME=${shellQuote(EtaLayout.linuxDataPath("dsh/xdg/config"))} " +
                "XDG_CACHE_HOME=${shellQuote(EtaLayout.linuxDataPath("dsh/xdg/cache"))} " +
                "XDG_DATA_HOME=${shellQuote(EtaLayout.linuxDataPath("dsh/xdg/data"))} " +
                "XDG_STATE_HOME=${shellQuote(EtaLayout.linuxDataPath("dsh/xdg/state"))} " +
                "NPM_CONFIG_USERCONFIG=${shellQuote(EtaLayout.linuxDataPath("dsh/npmrc"))} "
        } else {
            ""
        }

    /**
     * 启动、停止、卸载互斥。
     *
     * UI 里有两份 manager 实例（会话页与工具页各一份），同一时刻可能一边在开面板、
     * 一边在卸载；不串行化会出现「文件删了、进程又起来了」。Mutex 不可重入，
     * 所以内部一律调 `stopLocked()`。
     */
    private val mutex = Mutex()

    /**
     * 最近一次启动失败的错误码（`DaemonStartResult.Failed.code`），成功后清空。
     * UI 拿它把原因说出来；只写日志的话用户永远只看到「未能启动」。
     */
    @Volatile
    var startFailure: String? = null
        private set

    /**
     * 停止请求标记。
     *
     * `start()` 会持锁等面板地址（最长两分钟）；停止若只是排队等锁，用户按下去两分钟没反应。
     * 所以停止先置标记再抢锁，启动的轮询见到标记就提前收工。
     */
    @Volatile
    private var stopRequested = false

    /**
     * 程序是否已安装。
     *
     * 不能检查 `/usr/local/bin/dsh` 这个软链：Android 的 SELinux 不允许 untrusted_app
     * 解析 app_data_file 类型的符号链接，`File.exists()` 跟随软链会返回 false
     * （实测：同一 UID、同一上下文下，直连真实文件返回 true，走软链返回 false）。
     * 因此查两样都是普通文件/目录的东西：安装标记，以及 npm 装出来的包目录。
     * 包目录而不是入口文件——入口文件名将来若变动，判断不会跟着失效。
     */
    suspend fun installed(): Boolean = withContext(Dispatchers.IO) {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext false
        val marked = File(rootfs, LinuxPackageProfiles.DSH.markerName).isFile
        marked && dshPackageHost().isDirectory
    }

    /**
     * 磁盘上是否留有 dsh 的任何痕迹（程序目录、软链、标记）。
     *
     * [installed] 要求「标记 + 程序目录」同时成立；安装到一半失败时标记没写，
     * 面板入口与工具页的「卸载」都不出现，残留就再也点不掉了。这里只回答「有没有东西要删」。
     */
    suspend fun present(): Boolean = withContext(Dispatchers.IO) {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext false
        listOf(
            File(rootfs, "usr/local/lib/node_modules/@deepseek-ai/dsh"),
            File(rootfs, "usr/local/bin/dsh"),
            dshPackageHost(),
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "bin/dsh"),
            File(rootfs, LinuxPackageProfiles.DSH.markerName),
        ).any { file ->
            // 断链也算残留：程序目录被删后，bin 下的软链还在。
            file.exists() || file.isDirectory ||
                runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
        }
    }

    /** 全部 dsh 守护任务记录（带存活状态）；停止时要逐条收，不能只取一条。 */
    private fun dshTasks(): List<DetachedTaskStatus> =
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

    /** 仅取仍在运行的那条；已完成的历史记录不参与“是否在跑”的判断。 */
    private fun runningTask(): DetachedTask? =
        supervisor.list().firstOrNull {
            it.running && it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }?.task

    /** 从守护任务的启动命令里取回实例标记；App 重启后仍能据此扫尾。 */
    private fun taskTag(task: DetachedTask): String? =
        INSTANCE_TAG_REGEX.find(task.command)?.groupValues?.get(1)

    /** 读某个任务日志里的面板地址；日志按任务分文件，不会读到上一次的死链接。 */
    private fun readUrl(taskId: String): String? {
        val logs = supervisor.readLogs(taskId)
        if (!logs.ok) return null
        return WEB_URL_REGEX.findAll(logs.text).lastOrNull()?.groupValues?.get(1)
    }

    /** supervisor 记录里仍有存活的 dsh 任务。 */
    suspend fun running(): Boolean = withContext(Dispatchers.IO) {
        supervisor.list().any {
            it.running && it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }
    }

    /**
     * 打开面板并返回浏览器地址。
     *
     * 已在运行时直接复用当前日志里的地址，不重启进程——重启会掐断用户正在用的会话。
     * 只有确实没在跑（或日志里拿不到地址）才重新拉起；端口默认固定 4097（被占用时才退回随机），
     * 地址仍从日志里取。
     */
    suspend fun start(): String? {
        EtaLayoutMigration.ensure(appContext)
        EtaLayoutMigration.ensureToolLayout(appContext)
        EtaLayoutMigration.ensureHomeLayout(appContext)
        val v2 = TerminalRuntime.layoutMode == EtaLayoutMode.V2
        val first = mutex.withLock { startLocked() }
        if (first != null || !v2) return first
        EtaLayoutMigration.fallbackToLegacy(appContext, "dsh_start_failed")
        return mutex.withLock { startLocked() }
    }

    private suspend fun startLocked(): String? {
        // supervisor.list() 要读记录文件，不能在主线程上做。
        val active = withContext(Dispatchers.IO) { runningTask() }
        active?.let { task ->
            withContext(Dispatchers.IO) { readUrl(task.id) }?.let { return it }
            // 日志里拿不到地址，说明这条实例已经不可用；先停再重拉。
            // 同样区分"还有进程"和"扫尾校验本身失败"：环境异常不该挡住重新启动。
            if (!stopLocked() && running()) return null
        }
        return launchOnce()
    }

    /**
     * 拉起一次 dsh 并等它把面板地址打到日志里；拿不到就回收进程并返回 null。
     *
     * 端口固定是常态（壳子/书签要能直接连），只有在固定端口被**别的程序**占住时
     * 才退回随机端口。被我们自己的残留实例占住时先停掉它，不算冲突。
     */
    private suspend fun launchOnce(): String? {
        when (panelPortState()) {
            PortState.Free -> Unit
            PortState.OccupiedByUs -> {
                // 场上还有我们自己的实例（记录已过期/插件自行重启过），先收干净再起。
                AndroidAgentLogger.info("Dsh action=start outcome=port-held-by-self port=$PANEL_PORT")
                stopLocked()
            }
            PortState.OccupiedByOther -> {
                // 固定端口被别的程序占着：不抢，退回随机端口，代价是壳子连不上，必须留痕。
                AndroidAgentLogger.warn("Dsh action=start outcome=port-busy port=$PANEL_PORT retry=random")
                return launchWith(0)
            }
        }
        return launchWith(PANEL_PORT) ?: run {
            // 固定端口这次没起来（可能刚被抢占），退回随机端口再试一次。
            AndroidAgentLogger.warn("Dsh action=start outcome=port-failed port=$PANEL_PORT retry=random")
            launchWith(0)
        }
    }

    /** 固定端口当前的占用情况。 */
    private enum class PortState { Free, OccupiedByUs, OccupiedByOther }

    /**
     * 探固定端口。
     *
     * 连接失败按「空闲」处理（端口没人监听）；连得上时再看守护记录里有没有本发行版
     * 的实例在跑——有就是自己的，没有就是别的程序占着。
     */
    private suspend fun panelPortState(): PortState = withContext(Dispatchers.IO) {
        val listening = runCatching {
            java.net.Socket().use {
                it.connect(java.net.InetSocketAddress(PANEL_HOST, PANEL_PORT), PORT_PROBE_TIMEOUT_MS)
            }
            true
        }.getOrDefault(false)
        when {
            !listening -> PortState.Free
            running() -> PortState.OccupiedByUs
            else -> PortState.OccupiedByOther
        }
    }

    /** 用指定端口拉起一次；`port=0` 表示让内核分配随机端口。 */
    private suspend fun launchWith(port: Int): String? {
        val environment = environment()
        val identity = TerminalRuntime.defaultIdentity(environment, rootfsPath())
        val tag = UUID.randomUUID().toString()
        instanceTag = tag
        // supervisor.start 内部用 ProcessBuilder + waitFor，最长阻塞 10 秒，必须离开主线程。
        val startResult = withContext(Dispatchers.IO) {
            supervisor.start(
                // 两个发行版的容器内路径完全相同，多注入一个 rootfs 标记，
                // 停止时据此把记录与进程限定在本发行版。
                command = "HOME=/root ${xdgEnv()}DSH_HOME=${shellQuote(dshHomePath())} ETA_DSH_INSTANCE=$tag " +
                    "ETA_DSH_ROOTFS=${shellQuote(rootfsPath())} " +
                    "exec ${shellQuote(dshExecutablePath())} web --no-open --port $port",
                cwd = "/root",
                identity = identity,
                environment = environment,
                commandTask = false,
                description = TASK_DESCRIPTION,
            )
        }
        val started = startResult as? DaemonStartResult.Started
        val failure = startResult as? DaemonStartResult.Failed
        // 失败码要留下：`as? Started` 会把 MAX_TASKS_REACHED / ROOT_REQUIRED 这类
        // 可解释的失败一律变成 null，界面上只剩「没起来」。
        startFailure = failure?.code
        if (failure != null) {
            AndroidAgentLogger.warn(
                "Dsh action=start outcome=failed code=${failure.code} message=${failure.message}",
            )
        } else {
            AndroidAgentLogger.info("Dsh action=start outcome=submitted identity=$identity")
        }
        val task = started?.task ?: return null
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (stopRequested) {
                AndroidAgentLogger.info("Dsh action=start outcome=cancelled id=${task.id}")
                stopLocked()
                return null
            }
            val logs = withContext(Dispatchers.IO) { supervisor.readLogs(task.id) }
            if (logs.ok) {
                val url = WEB_URL_REGEX.findAll(logs.text).lastOrNull()?.groupValues?.get(1)
                if (url != null) return url
            }
            delay(POLL_INTERVAL_MS)
        }
        // 拿不到地址说明这次启动废了，回收掉刚拉起的进程，别留一个看不见的实例在后台。
        AndroidAgentLogger.info("Dsh action=start outcome=timeout id=${task.id}")
        stopLocked()
        return null
    }

    /**
     * 停止面板：先按 supervisor 记录有序停止，再按实例标记与启动路径扫掉漏网进程。
     *
     * **要处理全部 dsh 记录，不能只取一条。** 每次 `start()` 都会生成一条新记录和一个
     * `ETA_DSH_INSTANCE`：重复点开、插件自行重启 dsh、App 重启后残留，都会让场上同时存在
     * 多个实例。只按最新那条停，其余会留成孤儿进程（实测：两个实例只停掉一个）。
     *
     * 标记只覆盖「Eta 拉起过」的进程；用户自己在终端里起的 `dsh web` 没有标记，
     * 所以再加一遍按启动路径的补收，两遍都扫完再回读确认。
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
        // 先取记录再停：supervisor.stop 成功后会删掉记录，之后就拿不到它的 tag 了。
        val tasks = dshTasks()
        var allStopped = true
        for (status in tasks) {
            val ok = supervisor.stop(status.task.id, gracefulWaitMs = STOP_GRACE_MS)
            // 已经退出的记录停失败不算错（记录可能已被清理）。
            if (!ok && status.running) allStopped = false
            AndroidAgentLogger.info(
                "Dsh action=stop outcome=${if (ok) "succeeded" else "skipped"} id=${status.task.id}",
            )
        }
        // 收集所有可能的实例标记：本进程内存里的 + 每条记录命令行里的。
        val tags = buildList {
            instanceTag?.let { add(it) }
            for (status in tasks) taskTag(status.task)?.let { add(it) }
        }.distinct()
        val tagList = tags.joinToString(" ") { shellQuote(it) }
        // supervisor 按进程组回收；再按标记与启动路径扫一遍 /proc，补掉脱离组的进程。
        //
        // 路径那一段要避开扫尾脚本自己：本脚本的命令行里就写着 /usr/local/bin/dsh，
        // 所以脚本正文里带一个 ETA_DSH_SWEEP 记号，扫到带这个记号的行就跳过。
        val tagSweep = if (tags.isEmpty()) {
            ""
        } else {
            """
            for tag in $tagList; do
              for p in /proc/[0-9]*; do
                [ -r "${'$'}p/environ" ] || continue
                if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_DSH_INSTANCE=${'$'}tag"; then
                  pid=${'$'}{p#/proc/}
                  [ "${'$'}pid" = "${'$'}${'$'}" ] || kill -9 "${'$'}pid" 2>/dev/null
                fi
              done
            done
            """.trimIndent()
        }
        val pathSweep = """
            self_root=${'$'}(stat -L -c '%d:%i' / 2>/dev/null || true)
            for p in /proc/[0-9]*; do
              [ -n "${'$'}self_root" ] || break
              [ -r "${'$'}p/cmdline" ] || continue
              cmd=${'$'}(tr '\0' ' ' < "${'$'}p/cmdline" 2>/dev/null)
              case "${'$'}cmd" in *ETA_DSH_SWEEP*) continue ;; esac
              second=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 2p)
              case "${'$'}second" in
                /usr/local/bin/dsh|/opt/eta/bin/dsh|/opt/eta/lib/node_modules/@deepseek-ai/dsh/*|*/@deepseek-ai/dsh/bin/*)
                  pid=${'$'}{p#/proc/}
                  [ "${'$'}pid" = "${'$'}${'$'}" ] && continue
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  kill -9 "${'$'}pid" 2>/dev/null
                  ;;
              esac
            done
        """.trimIndent()
        val sweepResult = InstallerShellRunner.run(
            command = tagSweep + "\n" + pathSweep,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 同样条件再跑一遍，只打印剩余 pid；输出为空才算停干净。
        val tagCheck = if (tags.isEmpty()) {
            ""
        } else {
            """
            for tag in $tagList; do
              for p in /proc/[0-9]*; do
                [ -r "${'$'}p/environ" ] || continue
                if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_DSH_INSTANCE=${'$'}tag"; then
                  echo "ETA_DSH_LEFT:${'$'}{p#/proc/}"
                fi
              done
            done
            """.trimIndent()
        }
        val pathCheck = """
            self_root=${'$'}(stat -L -c '%d:%i' / 2>/dev/null || true)
            for p in /proc/[0-9]*; do
              [ -n "${'$'}self_root" ] || break
              [ -r "${'$'}p/cmdline" ] || continue
              cmd=${'$'}(tr '\0' ' ' < "${'$'}p/cmdline" 2>/dev/null)
              case "${'$'}cmd" in *ETA_DSH_SWEEP*) continue ;; esac
              second=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 2p)
              case "${'$'}second" in
                /usr/local/bin/dsh|/opt/eta/bin/dsh|/opt/eta/lib/node_modules/@deepseek-ai/dsh/*|*/@deepseek-ai/dsh/bin/*)
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  echo "ETA_DSH_LEFT:${'$'}{p#/proc/}"
                  ;;
              esac
            done
        """.trimIndent()
        val verify = InstallerShellRunner.run(
            command = tagCheck + "\n" + pathCheck,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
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
        if (clean) instanceTag = null
        AndroidAgentLogger.info(
            "Dsh action=stop-sweep outcome=${if (clean) "succeeded" else "failed"} " +
                "tags=${tags.size} sweepExit=${sweepResult.exitCode} verifyExit=${verify.exitCode} " +
                "leftover=${leftoverPids.size}",
        )
        clean
    }

    /**
     * 卸载：先停进程，再删掉 dsh、pnpm、用户数据与完成标记，最后回读确认。
     *
     * 两段式：
     * 1. **固定清单** —— dsh 与 pnpm 自己的东西，路径确定，逐条写绝对路径。
     * 2. **按插件名动态清理** —— 插件可以自由往 HOME 下写缓存（实测 dsh-free-search
     *    就建了 `~/.cache/dsh-free-search`），路径枚举不完。所以在删 `.dsh` 之前先从
     *    profile 读出装过哪些插件，删完再按短名扫 XDG 目录。**用户以后装什么插件都不用改代码。**
     */
    suspend fun uninstall(): Boolean = mutex.withLock {
        uninstallLocked()
    }

    private suspend fun uninstallLocked(): Boolean = withContext(Dispatchers.IO) {
        // 停不干净就不动文件，但要把"还有进程在跑"和"扫尾校验本身失败"区分开：
        // 后者（比如 rootfs 异常、chroot 起不来）并不代表有进程残留，若一律拒绝，
        // 用户会卡在既卸不掉又装不了的状态。只有确实还有存活任务时才阻断。
        if (!stopLocked() && running()) return@withContext false
        // 这些路径都在 rootfs 内、属主是 root，App 进程的 File.delete() 删不动，
        // 与安装时写 marker 一样在 Linux 环境内以默认身份执行；逐个写全，不用通配符。
        // 只删 dsh 自己的包目录，不删 @deepseek-ai 这个 scope 目录——它下面可能有别的包。
        // 软链要逐个写全：npm 给 pnpm 的四个 bin（pnpm、pnpx、pn、pnx）都建了链，
        // 漏掉哪个，卸载后都会留下一条指向已删目录的断链。
        val paths = listOf(
            "/opt/eta/lib/node_modules/@deepseek-ai/dsh",
            "/opt/eta/lib/node_modules/dsh-eta-panel",
            "/opt/eta/lib/node_modules/pnpm",
            "/opt/eta/bin/dsh",
            "/opt/eta/bin/pnpm",
            "/opt/eta/bin/pnpx",
            "/opt/eta/bin/pn",
            "/opt/eta/bin/pnx",
            "/workspace/eta/data/dsh",
            "/usr/local/lib/node_modules/@deepseek-ai/dsh",
            // 旧版 Eta 装过的面板入口插件目录；现已不再安装，卸载时顺手清掉残留。
            "/usr/local/lib/node_modules/dsh-eta-panel",
            "/usr/local/lib/node_modules/pnpm",
            "/usr/local/bin/dsh",
            "/usr/local/bin/pnpm",
            "/usr/local/bin/pnpx",
            "/usr/local/bin/pn",
            "/usr/local/bin/pnx",
            // dsh 自己的数据：会话、附件、profiles、凭据、装进去的插件全在 DSH_HOME 下。
            "/root/.dsh",
            // pnpm 的全局 store、缓存与状态文件，随 pnpm 一起卸。
            "/root/.local/share/pnpm",
            "/root/.local/state/pnpm",
            "/root/.cache/pnpm",
            // npm 装 dsh 时写下的包缓存、npx 缓存与日志，占安装体积的大头；删掉后 npm 会自行重建。
            "/root/.npm/_cacache",
            "/root/.npm/_logs",
            "/root/.npm/_npx",
            "/root/.npm/_update-notifier-last-checked",
            // npm 给全局目录写的锁文件；包都删了还留着它，外部工具会以为全局安装树完整。
            "/usr/local/lib/node_modules/.package-lock.json",
            "/${LinuxPackageProfiles.DSH.markerName}",
        )
        // 读插件名要在删 .dsh 之前：删完就没人知道装过什么了。
        val profileManifest = "${dshHomePath()}/profiles/web/package.json"
        val command = buildString {
            append("set -e\n")
            append("plugins=''\n")
            append("if [ -f ").append(shellQuote(profileManifest)).append(" ]; then\n")
            // 注意：$(...) 不能整体加单引号，否则就成了字面量、根本不执行。
            append("  plugins=${'$'}(node -e ")
                .append(shellQuote(pluginNamesScript(profileManifest)))
                .append(" 2>/dev/null) || { plugins=''; echo ETA_DSH_PLUGIN_READ_FAIL; }\n")
            append("fi\n")
            append("rm -rf ").append(paths.joinToString(" ") { shellQuote(it) }).append('\n')
            // 插件自建的缓存/配置：按短名扫四个 XDG 目录，命中就删。
            // 跳过几个通用名，避免插件恰好与无关工具同名时误删。
            append("for p in ${'$'}plugins; do\n")
            // 跳过通用名：插件恰好与这些目录同名时，删掉的是别的程序的数据。
            // opencode 尤其要挡——它的四类 XDG 目录就在同一层。
            append(
                "  case \"${'$'}p\" in ''|magpie|pip|uv|jadx|node|npm|pnpm|dsh|opencode|python|git|gh|claude) " +
                    "continue;; esac\n",
            )
            append(
                "  for base in /workspace/eta/data/dsh/xdg/cache /workspace/eta/data/dsh/xdg/config " +
                    "/workspace/eta/data/dsh/xdg/data /workspace/eta/data/dsh/xdg/state " +
                    "/root/.cache /root/.config /root/.local/share /root/.local/state; do\n",
            )
            append("    rm -rf \"${'$'}base/${'$'}p\"\n")
            append("  done\n")
            append("done\n")
            // dsh 退出时不清理自己建的 dsh-spill-* 空目录（本文 0.5 记过这条残留），
            // 名字随机、清单写不死，按前缀兜底删。
            append("rm -rf /tmp/dsh-spill-*\n")
        }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = UNINSTALL_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // rm -rf 对不存在的路径也返回 0，光看退出码证明不了删干净，删完要回读固定清单。
        // 插件缓存是尽力清理，不参与「卸干净」的判定——插件写到哪无法预设。
        val leftovers = if (result.exitCode != 0) {
            emptyList()
        } else {
            InstallerShellRunner.run(
                command = "for f in " + paths.joinToString(" ") { shellQuote(it) } +
                    "; do { [ -e \"${'$'}f\" ] || [ -L \"${'$'}f\" ]; } && echo \"${'$'}f\"; done; " +
                    "for d in /tmp/dsh-spill-*; do [ -e \"${'$'}d\" ] && echo \"${'$'}d\"; done; exit 0",
                timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
                environment = environment(),
                linuxRootfsPath = rootfsPath(),
            ).output.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.toList()
        }
        val removed = result.exitCode == 0 && leftovers.isEmpty()
        AndroidAgentLogger.info(
            "Dsh action=uninstall outcome=${if (removed) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} remaining=${leftovers.size} outputChars=${result.output.length}",
        )
        if (result.output.contains("ETA_DSH_PLUGIN_READ_FAIL")) {
            // 插件缓存是尽力清理；读不到清单说明这一步没做，必须留痕，不然只看到「卸载成功」。
            AndroidAgentLogger.warn("Dsh action=uninstall-plugins outcome=failed reason=manifest-unreadable")
        }
        if (removed) instanceTag = null
        removed
    }

    companion object {
        private const val TASK_DESCRIPTION = "dsh-runtime"

        private const val PANEL_HOST = "127.0.0.1"

        /**
         * 面板端口固定：Eta 负责启停，壳子与书签只需要知道一个确定的地址。
         * 4096 留给 Opencode，dsh 用 4097。被别的程序占用时退回随机端口并留 warn 日志。
         */
        private const val PANEL_PORT = 4097

        /** 端口预检的连接超时；本机回环，800ms 足够。 */
        private const val PORT_PROBE_TIMEOUT_MS = 800

        /** 启动命令里的 rootfs 身份标记名；停止时据此区分两个发行版。 */
        private const val ROOTFS_ENV = "ETA_DSH_ROOTFS="

        /** 回读时打印的行前缀；只认它，避免把登录 shell 的裸数字当成残留 pid。 */
        private const val LEFT_PREFIX = "ETA_DSH_LEFT:"
        /**
         * 等面板地址的上限。首次启动要在容器里初始化 profile（复制模板、解析插件树），
         * 低端机上比之后每次启动慢得多，给足两分钟，避免把"慢"误判成"起不来"。
         */
        private const val START_TIMEOUT_MS = 120_000L
        private const val POLL_INTERVAL_MS = 500L
        /** dsh 收到 SIGTERM 后有序退出上限约 5s，留余量给进程组回收。 */
        private const val STOP_GRACE_MS = 10_000L
        private const val SWEEP_TIMEOUT_SECONDS = 15L
        private const val UNINSTALL_TIMEOUT_SECONDS = 30L

        /** dsh web 把面板地址打到日志；端口固定为 [PANEL_PORT]，占用时退回随机。 */
        private val WEB_URL_REGEX = Regex("""dsh web: (http://127\.0\.0\.1:\d+/\?token=\S+)""")

        /** 启动命令里的实例标记，stop 扫尾与 App 重启后的恢复都靠它。 */
        private val INSTANCE_TAG_REGEX = Regex("""ETA_DSH_INSTANCE=([0-9a-fA-F-]{36})""")

        /**
         * 打印 profile 里装过的插件短名，空格分隔，供卸载时清理它们在 HOME 下自建的缓存。
         * 用户以后装任何插件都不用改代码：名字是从清单里现读的。
         */
        private fun pluginNamesScript(manifest: String): String =
            """const fs=require("fs");""" +
                """const d=JSON.parse(fs.readFileSync(""" + '"' + manifest + '"' + ""","utf8"));""" +
                """process.stdout.write(Object.keys(d.dependencies||{}).map(n=>String(n).split("/").pop()).join(" "))"""
    }
}
