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
import io.github.mangi.eta.data.datastore.SettingsDataStore
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 管理 Linux 环境内的 Opencode 网页面板进程。
 *
 * 程序由 [LinuxPackageProfiles.OPENCODE] 装进容器，本类只负责启停、面板入口与卸载；
 * 不集成它的 provider、不改它的行为，Opencode 完全作为外部程序在容器里运行。
 *
 * 启动命令：`opencode serve --hostname 127.0.0.1 --port 4096`，只额外注入两样东西——
 * `OPENCODE_SERVER_PASSWORD`（固定密码）与实例标记。行为本身仍是它自己的默认行为。
 *
 * 为什么端口和密码都要固定：它的 session token 由密码签名，密码一换所有会话作废；
 * Web UI 又把登录态存在浏览器 localStorage 里、按 origin 分区，端口一变就是另一个站点。
 * 两者任一变动，用户每次点开面板都得重新登录一遍。
 * 面板地址从它自己的日志读（`server listening on ...`），固定端口被占用时退回随机端口。
 *
 * 免输密码直达用它的官方 pairing 通道：`POST /api/pair` 换一个 5 分钟、单次的 code，
 * 浏览器打开 `/auth/connect/<code>` 后由网页自己换 session token，用户不用手输密码。
 */
internal class OpenCodeRuntimeManager(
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

    private fun programRootHost(): File =
        if (toolLayoutReady()) {
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "opencode")
        } else {
            File(rootfsPath(), "opt/eta/opencode")
        }

    private fun executablePath(): String =
        if (toolLayoutReady()) EtaLayout.linuxToolPath(distribution, "bin/opencode") else "/usr/local/bin/opencode"

    private fun xdgEnv(): String =
        if (toolLayoutReady() && !homeLayoutReady()) {
            "XDG_CONFIG_HOME=${shellQuote(EtaLayout.linuxDataPath("opencode/config"))} " +
                "XDG_DATA_HOME=${shellQuote(EtaLayout.linuxDataPath("opencode/data"))} " +
                "XDG_CACHE_HOME=${shellQuote(EtaLayout.linuxDataPath("opencode/cache"))} " +
                "XDG_STATE_HOME=${shellQuote(EtaLayout.linuxDataPath("opencode/state"))} "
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

    /** 停止请求标记：启动轮询见到它就提前收工，别让停止排队等满两分钟。 */
    @Volatile
    private var stopRequested = false

    /**
     * 程序是否已安装。
     *
     * 不看 `/usr/local/bin/opencode`：它是包装脚本，且 Android 的 SELinux 不允许
     * untrusted_app 解析 app_data_file 类型的符号链接，`File.exists()` 跟随软链会返回 false。
     * 查安装标记与程序目录这两样普通文件/目录就够了。
     */
    suspend fun installed(): Boolean = withContext(Dispatchers.IO) {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext false
        val marked = File(rootfs, LinuxPackageProfiles.OPENCODE.markerName).isFile
        marked && programRootHost().isDirectory
    }

    /**
     * 磁盘上是否留有 Opencode 的任何痕迹（程序目录、包装脚本、安装暂存目录、标记）。
     *
     * 与 [installed] 的区别：安装到一半失败时标记没写，入口与「卸载」都不出现，
     * 残留就再也点不掉了；这里只回答「有没有东西要删」。
     */
    suspend fun present(): Boolean = withContext(Dispatchers.IO) {
        val rootfs = File(rootfsPath())
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return@withContext false
        listOf(
            File(rootfs, "usr/local/bin/opencode"),
            File(rootfs, "opt/eta/opencode"),
            File(rootfs, "opt/eta/opencode.installing"),
            programRootHost(),
            EtaLayout.toolHostPath(appContext.filesDir, distribution, "bin/opencode"),
            File(rootfs, LinuxPackageProfiles.OPENCODE.markerName),
        ).any { file ->
            // 断链也算残留：程序目录被删后，bin 下的软链还在。
            file.exists() || file.isDirectory ||
                runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
        }
    }

    /** 全部 Opencode 守护任务记录（带存活状态）；停止时要逐条收，不能只取一条。 */
    private fun runtimeTasks(): List<DetachedTaskStatus> =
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

    /** 仅取仍在运行的那条；已完成的历史记录不参与「是否在跑」的判断。 */
    private fun runningTask(): DetachedTask? =
        supervisor.list().firstOrNull {
            it.running && it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }?.task

    /** 从守护任务的启动命令里取回实例标记；App 重启后仍能据此扫尾。 */
    private fun taskTag(task: DetachedTask): String? =
        INSTANCE_TAG_REGEX.find(task.command)?.groupValues?.get(1)

    /** supervisor 记录里仍有存活的 Opencode 任务。 */
    suspend fun running(): Boolean = withContext(Dispatchers.IO) {
        supervisor.list().any {
            it.running && it.task.description == TASK_DESCRIPTION && belongsToThisRootfs(it.task.command)
        }
    }

    /**
     * 打开面板并返回浏览器地址。
     *
     * 已在运行时复用当前日志里的地址，不重启进程——重启会掐断用户正在用的会话。
     * 只有确实没在跑（或日志里拿不到地址）才重新拉起。端口默认固定 4096（被占用时才退回随机），
     * 地址仍从日志里取。
     *
     * 拿不到服务密码时退回到裸地址：让用户手动输入当前服务密码，不猜、不写死。
     */
    suspend fun openPanel(): String? {
        EtaLayoutMigration.ensure(appContext)
        EtaLayoutMigration.ensureToolLayout(appContext)
        EtaLayoutMigration.ensureHomeLayout(appContext)
        val v2 = TerminalRuntime.layoutMode == EtaLayoutMode.V2
        val first = mutex.withLock { openPanelLocked() }
        if (first != null || !v2) return first
        EtaLayoutMigration.fallbackToLegacy(appContext, "opencode_start_failed")
        return mutex.withLock { openPanelLocked() }
    }

    private suspend fun openPanelLocked(): String? {
        val active = withContext(Dispatchers.IO) { runningTask() }
        if (active != null) {
            val panel = readPanel(active)
            if (panel != null) return pairingEntry(panel)
            // 日志里拿不到地址，说明这条实例已经不可用；先停再重拉。
            // 区分「还有进程」和「扫尾校验本身失败」：环境异常不该挡住重新启动。
            if (!stopLocked() && running()) return null
        }
        val panel = launchOnce() ?: return null
        return pairingEntry(panel)
    }

    /**
     * 拉起一次 Opencode 并等它把面板地址打到日志里；拿不到地址就回收进程并返回 null。
     *
     * 端口固定是常态；只有固定端口被占用时才退回随机端口重试一次——
     * 代价是 origin 变了、浏览器里的登录态要重来，所以这一步要留日志。
     */
    private suspend fun launchOnce(): Panel? {
        when (panelPortState()) {
            PortState.Free -> Unit
            PortState.OccupiedByUs -> {
                AndroidAgentLogger.info("OpenCode action=start outcome=port-held-by-self port=$PANEL_PORT")
                stopLocked()
            }
            PortState.OccupiedByOther -> {
                AndroidAgentLogger.warn("OpenCode action=start outcome=port-busy port=$PANEL_PORT retry=random")
                return launchWith(0)
            }
        }
        return launchWith(PANEL_PORT) ?: run {
            AndroidAgentLogger.warn("OpenCode action=start outcome=port-failed port=$PANEL_PORT retry=random")
            launchWith(0)
        }
    }

    /** 固定端口当前的占用情况。 */
    private enum class PortState { Free, OccupiedByUs, OccupiedByOther }

    /**
     * 探固定端口：连不上按「空闲」；连得上时看守护记录里有没有本发行版实例在跑——
     * 有就是自己的残留，没有就是别的程序占着。
     */
    private suspend fun panelPortState(): PortState = withContext(Dispatchers.IO) {
        val listening = runCatching {
            java.net.Socket().use {
                it.connect(java.net.InetSocketAddress(HOST, PANEL_PORT), PORT_PROBE_TIMEOUT_MS)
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
    private suspend fun launchWith(port: Int): Panel? {
        val environment = environment()
        val identity = TerminalRuntime.defaultIdentity(environment, rootfsPath())
        val tag = UUID.randomUUID().toString()
        instanceTag = tag
        // 密码固定：它的 session token 由密码签名，密码一换，浏览器里所有登录态作废。
        // 端口固定：Web UI 把登录态存在 localStorage 并按 origin 分区，
        // 端口一变就是另一个站点，等于每次点开都要重新登录一遍。
        val password = SettingsDataStore.openCodeServerPassword()
        // supervisor.start 内部用 ProcessBuilder + waitFor，最长阻塞 10 秒，必须离开主线程。
        val started = withContext(Dispatchers.IO) {
            supervisor.start(
                // 两个发行版的 rootfs 会给出完全相同的容器内路径，所以启动时多注入一个
                // rootfs 身份标记：停止时据此把记录与进程限定在本发行版。
                command = "HOME=/root ${xdgEnv()}ETA_OPENCODE_INSTANCE=$tag " +
                    "ETA_OPENCODE_ROOTFS=${shellQuote(rootfsPath())} " +
                    "OPENCODE_SERVER_PASSWORD=$password " +
                    "exec ${shellQuote(executablePath())} serve --hostname $HOST --port $port",
                cwd = "/root",
                identity = identity,
                environment = environment,
                commandTask = false,
                description = TASK_DESCRIPTION,
            ) as? DaemonStartResult.Started
        }
        AndroidAgentLogger.info(
            "OpenCode action=start outcome=${if (started != null) "submitted" else "failed"} " +
                "identity=$identity port=$port",
        )
        val task = started?.task ?: return null
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (stopRequested) {
                AndroidAgentLogger.info("OpenCode action=start outcome=cancelled id=${task.id}")
                stopLocked()
                return null
            }
            readPanel(task)?.let { return it }
            delay(POLL_INTERVAL_MS)
        }
        AndroidAgentLogger.warn("OpenCode action=start outcome=timeout id=${task.id} port=$port")
        stopLocked()
        return null
    }

    /**
     * 读面板地址与服务密码：先看按实例标记缓存的地址，再回落到任务日志。
     *
     * 只读日志是不够的：任务日志只留尾部 64 KB（`DetachedTaskSupervisor` 的读取上限），
     * Opencode 跑久了会把 `server listening on …` 挤出窗口，于是每次点开都被误判成
     * 「实例坏了」而重启，把用户正在用的会话掐断。缓存按实例标记归属，标记对不上才回日志。
     *
     * 密码不从这里取：它是我们自己注入的 `OPENCODE_SERVER_PASSWORD`，
     * 注入后 Opencode 不会再把它打印到日志里。
     */
    private suspend fun readPanel(task: DetachedTask): Panel? = withContext(Dispatchers.IO) {
        val tag = taskTag(task)
        val cached = SettingsDataStore.openCodePanel()
        if (tag != null && cached != null && cached.first == tag) {
            return@withContext Panel(url = cached.second, password = cached.third)
        }
        val logs = supervisor.readLogs(task.id)
        if (!logs.ok) return@withContext null
        val url = OpenCodeProtocol.panelUrl(logs.text) ?: return@withContext null
        // 密码是我们自己注入的，不再从日志里捞：注入后它本来也不会打印。
        val password = SettingsDataStore.openCodeServerPassword()
        if (tag != null) SettingsDataStore.setOpenCodePanel(tag, url, password)
        Panel(url = url, password = password)
    }

    /**
     * 用官方 pairing 通道换一个免登录入口；失败时退回裸地址。
     *
     * code 单次有效、5 分钟过期，所以每次都现换，不复用上一次的 URL。
     * 密码与 code 都不进日志，只记结果。
     */
    private suspend fun pairingEntry(panel: Panel): String {
        val password = panel.password ?: run {
            AndroidAgentLogger.info("OpenCode action=pair outcome=skipped reason=no-password")
            return panel.url
        }
        val code = withContext(Dispatchers.IO) { requestPairCode(panel.url, password) }
        if (code == null) {
            AndroidAgentLogger.info("OpenCode action=pair outcome=failed")
            return panel.url
        }
        AndroidAgentLogger.info("OpenCode action=pair outcome=succeeded")
        return OpenCodeProtocol.pairingEntry(panel.url, code)
    }

    /** `POST /api/pair`：Basic 认证换一次性 code；响应体只认 `code` 字段。 */
    private fun requestPairCode(url: String, password: String): String? = runCatching {
        val request = Request.Builder()
            .url(OpenCodeProtocol.pairRequestUrl(url))
            .post(ByteArray(0).toRequestBody(null))
            .header("Authorization", Credentials.basic(AUTH_USER, password))
            .build()
        pairingClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                AndroidAgentLogger.info("OpenCode action=pair outcome=rejected status=${response.code}")
                return@use null
            }
            val body = response.body?.string().orEmpty()
            OpenCodeProtocol.pairCode(body)
        }
    }.onFailure { cause ->
        // 连接失败/超时/解析异常以前被 getOrNull 吞掉，面板退回手输密码时查不出原因。
        AndroidAgentLogger.warn(
            "OpenCode action=pair outcome=error type=${cause::class.java.simpleName}",
        )
    }.getOrNull()

    /**
     * 停止面板：先按 supervisor 记录有序停止，再按实例标记与启动路径两段扫掉漏网进程。
     *
     * 要处理全部记录，不能只取一条：每次 `start()` 都会生成一条新记录和一个新
     * `ETA_OPENCODE_INSTANCE`，重复点开、App 重启残留、它自己拉起的插件宿主与
     * 子进程都会让场上同时存在多个进程，只按最新那条停会留孤儿。
     *
     * 扫尾认两种身份：环境变量标记（我们拉起的，子进程继承）与启动路径
     * （用户自己在终端里起的 `opencode`）。都只认命令行里的可执行位置，
     * 不按关键字模糊匹配，避免误杀正在执行扫尾的 shell。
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
        val tasks = runtimeTasks()
        var allStopped = true
        for (status in tasks) {
            val ok = supervisor.stop(status.task.id, gracefulWaitMs = STOP_GRACE_MS)
            // 已经退出的记录停失败不算错（记录可能已被清理）。
            if (!ok && status.running) allStopped = false
            AndroidAgentLogger.info(
                "OpenCode action=stop outcome=${if (ok) "succeeded" else "skipped"} id=${status.task.id}",
            )
        }
        // 收集所有可能的实例标记：本进程内存里的 + 每条记录命令行里的。
        val tags = buildList {
            instanceTag?.let { add(it) }
            for (status in tasks) taskTag(status.task)?.let { add(it) }
        }.distinct()
        val tagList = tags.joinToString(" ") { shellQuote(it) }
        // supervisor 按进程组回收；再按标记与启动路径扫一遍 /proc，补掉脱离组漏网的进程。
        //
        // 标记只在「我们拉起过」时存在；路径匹配保证用户自己在终端里起的实例也能被停掉，
        // 所以即便没有任何标记也要跑这一遍。只认命令行第一个参数，避免命中扫尾脚本自己。
        val tagSweep = if (tags.isEmpty()) {
            ""
        } else {
            """
            for tag in $tagList; do
              for p in /proc/[0-9]*; do
                [ -r "${'$'}p/environ" ] || continue
                if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_OPENCODE_INSTANCE=${'$'}tag"; then
                  pid=${'$'}{p#/proc/}
                  [ "${'$'}pid" = "${'$'}${'$'}" ] || kill -9 "${'$'}pid" 2>/dev/null
                fi
              done
            done
            """.trimIndent()
        }
        // 按可执行位置补收时还要认「进程根是不是本 rootfs」：两个发行版的容器内路径
        // 完全相同，少了这一步会把另一个发行版里正在跑的实例一起打死。
        // stat 拿不到（PRoot 下 /proc/pid/root 不可读）就整体跳过，宁可不杀也不误杀。
        val pathSweep = """
            self_root=${'$'}(stat -L -c '%d:%i' / 2>/dev/null || true)
            for p in /proc/[0-9]*; do
              [ -n "${'$'}self_root" ] || break
              [ -r "${'$'}p/cmdline" ] || continue
              first=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 1p)
              case "${'$'}first" in
                /usr/local/bin/opencode|/opt/eta/bin/opencode|$PROGRAM_ROOT/*/opencode|/root/.cache/opencode/bin/*|/workspace/eta/data/opencode/cache/opencode/bin/*|opencode)
                  pid=${'$'}{p#/proc/}
                  [ "${'$'}pid" = "${'$'}${'$'}" ] && continue
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  kill -9 "${'$'}pid" 2>/dev/null
                  ;;
              esac
            done
        """.trimIndent()
        val sweep = tagSweep + "\n" + pathSweep
        val sweepResult = InstallerShellRunner.run(
            command = sweep,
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
                if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_OPENCODE_INSTANCE=${'$'}tag"; then
                  echo "ETA_OPENCODE_LEFT:${'$'}{p#/proc/}"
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
              first=${'$'}(tr '\0' '\n' < "${'$'}p/cmdline" 2>/dev/null | sed -n 1p)
              case "${'$'}first" in
                /usr/local/bin/opencode|/opt/eta/bin/opencode|$PROGRAM_ROOT/*/opencode|/root/.cache/opencode/bin/*|/workspace/eta/data/opencode/cache/opencode/bin/*|opencode)
                  [ "${'$'}(stat -L -c '%d:%i' "${'$'}p/root" 2>/dev/null || true)" = "${'$'}self_root" ] || continue
                  echo "ETA_OPENCODE_LEFT:${'$'}{p#/proc/}"
                  ;;
              esac
            done
        """.trimIndent()
        val check = tagCheck + "\n" + pathCheck
        val verify = InstallerShellRunner.run(
            command = check,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 输出里可能混入 shell 提示或警告，只认纯数字行，避免把已停干净误判成有残留。
        // 只认带前缀的行：登录 shell 的 /etc/profile 可能往 stdout 打裸数字，
        // 按「整行是数字」判断会把已停干净误判成有残留。
        val leftoverPids = verify.output.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith(LEFT_PREFIX) }
            .map { it.removePrefix(LEFT_PREFIX) }
            .toList()
        val clean = allStopped && verify.exitCode == 0 && leftoverPids.isEmpty()
        if (clean) {
            instanceTag = null
            SettingsDataStore.clearOpenCodePanel()
        }
        // 扫尾与回读的退出码必须进日志：否则「扫尾壳没起来」和「确实有残留」长得一样。
        AndroidAgentLogger.info(
            "OpenCode action=stop-sweep outcome=${if (clean) "succeeded" else "failed"} " +
                "tags=${tags.size} sweepExit=${sweepResult.exitCode} verifyExit=${verify.exitCode} " +
                "leftover=${leftoverPids.size}",
        )
        clean
    }

    /**
     * 卸载：先停进程，再删程序、包装脚本、数据目录与完成标记，最后回读确认。
     *
     * 自更新保持上游默认行为，它可能把程序换到别的版本目录，所以这里按**整个程序根**
     * 删，不按版本号逐个点；数据目录按它自己的 XDG 约定四处加 curl 式安装目录。
     */
    suspend fun uninstall(): Boolean = mutex.withLock {
        uninstallLocked()
    }

    private suspend fun uninstallLocked(): Boolean = withContext(Dispatchers.IO) {
        // 停不干净就不动文件，但要把「还有进程在跑」和「扫尾校验本身失败」区分开：
        // 后者（rootfs 异常、chroot 起不来）并不代表有进程残留，一律阻断会让用户卡死。
        if (!stopLocked() && running()) return@withContext false
        // 这些路径都在 rootfs 内、属主是 root，App 进程的 File.delete() 删不动，
        // 与安装时写 marker 一样在 Linux 环境内以默认身份执行。
        val paths = listOf(
            // 包装脚本与程序目录（含自更新换过的版本目录）。
            "/opt/eta/bin/opencode",
            "/workspace/eta/data/opencode",
            "/usr/local/bin/opencode",
            "/usr/local/bin/opencode2",
            PROGRAM_ROOT,
            // 安装中途失败留下的暂存目录；不删的话下次安装会带着旧残渣。
            "/opt/eta/opencode.installing",
            // curl 式安装器自己的目录（它会建 ~/.opencode/bin）。
            "/root/.opencode",
            // Opencode 的四类 XDG 目录：配置、数据（会话库/日志/repos）、缓存、状态（service.json、锁）。
            "/root/.config/opencode",
            "/root/.local/share/opencode",
            "/root/.cache/opencode",
            "/root/.local/state/opencode",
            // 它把 os.tmpdir()/opencode 当临时根；里面是运行时 socket 与临时文件。
            "/tmp/opencode",
            "/${LinuxPackageProfiles.OPENCODE.markerName}",
        )
        // `/tmp/opencode-pty-<n>` 按实例编号命名，写不死，单独用前缀清。
        val command = "rm -rf " + paths.joinToString(" ") { shellQuote(it) } +
            " /tmp/opencode-pty-*"
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = UNINSTALL_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // rm -rf 对不存在的路径也返回 0，光看退出码证明不了删干净，删完要回读固定清单。
        val leftovers = if (result.exitCode != 0) {
            emptyList()
        } else {
            InstallerShellRunner.run(
                command = "for f in " + paths.joinToString(" ") { shellQuote(it) } +
                    "; do { [ -e \"${'$'}f\" ] || [ -L \"${'$'}f\" ]; } && echo \"${'$'}f\"; done; " +
                    "for d in /tmp/opencode-pty-*; do [ -e \"${'$'}d\" ] && echo \"${'$'}d\"; done; exit 0",
                timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
                environment = environment(),
                linuxRootfsPath = rootfsPath(),
            ).output.lineSequence().map { it.trim() }.filter { it.startsWith("/") }.toList()
        }
        val removed = result.exitCode == 0 && leftovers.isEmpty()
        val hostCleanup = if (removed && toolLayoutReady()) {
            LinuxToolHostCleanup.remove(
                rootfsPath(),
                listOf("opt/eta/opencode", "opt/eta/opencode.installing"),
            )
        } else {
            true
        }
        // 删除命令本身失败时没有回读结果，remaining 记 -1，别让它和「回读为空」共用 0。
        val remaining = if (result.exitCode == 0) leftovers.size else -1
        val success = removed && hostCleanup
        AndroidAgentLogger.info(
            "OpenCode action=uninstall outcome=${if (success) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} remaining=$remaining hostCleanup=$hostCleanup outputChars=${result.output.length}",
        )
        if (success) {
            instanceTag = null
            SettingsDataStore.clearOpenCodePanel()
            SettingsDataStore.clearOpenCodeServerPassword()
        }
        success
    }

    /** 任务日志里的面板地址与服务密码。 */
    private data class Panel(val url: String, val password: String?)

    companion object {
        private const val TASK_DESCRIPTION = "opencode-runtime"
        private const val HOST = "127.0.0.1"

        /**
         * 面板端口固定：Web UI 的登录态存在浏览器 localStorage，按 origin 分区，
         * 端口一变就成了另一个站点，用户每次点开都要重新登录。
         * 取 4096（opencode 自己的默认是 0xc0de=49374，这里避开常见服务端口段）。
         * 被占用时 [launchOnce] 会退回到随机端口，此时登录态会重来一次。
         */
        private const val PANEL_PORT = 4096

        /** 端口预检的连接超时；本机回环，800ms 足够。 */
        private const val PORT_PROBE_TIMEOUT_MS = 800
        private const val PROGRAM_ROOT = "/opt/eta/opencode"
        private const val AUTH_USER = "opencode"
        /** 启动命令里的 rootfs 身份标记名；停止时据此区分两个发行版。 */
        private const val ROOTFS_ENV = "ETA_OPENCODE_ROOTFS="

        /** 回读时打印的行前缀；只认它，避免把登录 shell 的裸数字当成残留 pid。 */
        private const val LEFT_PREFIX = "ETA_OPENCODE_LEFT:"

        /**
         * 等面板地址的上限。首次启动要在容器里建数据库与插件树，
         * 低端机上比之后每次启动慢得多，给足两分钟，避免把「慢」误判成「起不来」。
         */
        private const val START_TIMEOUT_MS = 120_000L
        private const val POLL_INTERVAL_MS = 500L
        /** 收到 SIGTERM 后有序退出的宽限，留余量给进程组回收。 */
        private const val STOP_GRACE_MS = 10_000L
        private const val SWEEP_TIMEOUT_SECONDS = 15L
        private const val UNINSTALL_TIMEOUT_SECONDS = 30L

        /** 启动命令里的实例标记，stop 扫尾与 App 重启后的恢复都靠它。 */
        private val INSTANCE_TAG_REGEX = Regex("""ETA_OPENCODE_INSTANCE=([0-9a-fA-F-]{36})""")

        /** pairing 只走本机回环，连接/读取都短超时，失败就让面板退回裸地址。 */
        private val pairingClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
