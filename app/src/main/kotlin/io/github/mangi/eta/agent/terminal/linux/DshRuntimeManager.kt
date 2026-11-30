package io.github.mangi.eta.agent.terminal.linux

import android.content.Context
import io.github.mangi.eta.agent.terminal.DaemonStartResult
import io.github.mangi.eta.agent.terminal.DetachedTask
import io.github.mangi.eta.agent.terminal.DetachedTaskSupervisor
import io.github.mangi.eta.agent.terminal.LinuxDistribution
import io.github.mangi.eta.agent.terminal.TerminalEnvironment
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.agent.terminal.shellQuote
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 管理 Linux 环境内的 DeepSeek Harness（dsh）网页面板进程。
 *
 * 程序与 pnpm 由 [LinuxPackageProfiles.DSH] 安装进容器，本类只负责启停与面板入口；
 * 不集成 provider，也不做能力桥，dsh 完全作为外部程序在容器里运行。
 *
 * `dsh web --no-open --port 0` 把面板地址（含随机端口与 token）打到自己的日志，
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
        marked && File(rootfs, "usr/local/lib/node_modules/@deepseek-ai/dsh").isDirectory
    }

    /** 本类启动的守护任务中，优先取仍在运行的那条。 */
    private fun runtimeTask(): DetachedTask? {
        val tasks = supervisor.list().filter { it.task.description == TASK_DESCRIPTION }
        return (tasks.firstOrNull { it.running } ?: tasks.lastOrNull())?.task
    }

    /** 仅取仍在运行的那条；已完成的历史记录不参与“是否在跑”的判断。 */
    private fun runningTask(): DetachedTask? =
        supervisor.list().firstOrNull { it.running && it.task.description == TASK_DESCRIPTION }?.task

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
        supervisor.list().any { it.running && it.task.description == TASK_DESCRIPTION }
    }

    /**
     * 打开面板并返回浏览器地址。
     *
     * 已在运行时直接复用当前日志里的地址，不重启进程——重启会掐断用户正在用的会话。
     * 只有确实没在跑（或日志里拿不到地址）才重新拉起；端口随机，地址只能从日志里取。
     */
    suspend fun start(): String? {
        // supervisor.list() 要读记录文件，不能在主线程上做。
        val active = withContext(Dispatchers.IO) { runningTask() }
        active?.let { task ->
            withContext(Dispatchers.IO) { readUrl(task.id) }?.let { return it }
            // 日志里拿不到地址，说明这条实例已经不可用；先停再重拉。
            // 同样区分"还有进程"和"扫尾校验本身失败"：环境异常不该挡住重新启动。
            if (!stop() && running()) return null
        }
        // profile 已存在就先补齐面板插件；不存在说明 dsh 还没首启过，交给下面补装。
        ensurePanelPlugin()
        var url = launchOnce()
        // 首启会生成 profile，插件只能在那之后装；而插件要重启一次才会被 dsh 加载。
        if (url != null && ensurePanelPlugin()) {
            if (stop()) url = launchOnce() ?: url
        }
        return url
    }

    /** 拉起一次 dsh 并等它把面板地址打到日志里；拿不到就回收进程并返回 null。 */
    private suspend fun launchOnce(): String? {
        val environment = environment()
        val identity = TerminalRuntime.defaultIdentity(environment, rootfsPath())
        val tag = UUID.randomUUID().toString()
        instanceTag = tag
        // supervisor.start 内部用 ProcessBuilder + waitFor，最长阻塞 10 秒，必须离开主线程。
        val started = withContext(Dispatchers.IO) {
            supervisor.start(
                command = "HOME=/root DSH_HOME=/root/.dsh ETA_DSH_INSTANCE=$tag " +
                    "exec /usr/local/bin/dsh web --no-open --port 0",
                cwd = "/root",
                identity = identity,
                environment = environment,
                commandTask = false,
                description = TASK_DESCRIPTION,
            ) as? DaemonStartResult.Started
        }
        AndroidAgentLogger.info(
            "Dsh action=start outcome=${if (started != null) "submitted" else "failed"} identity=$identity",
        )
        val task = started?.task ?: return null
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val logs = withContext(Dispatchers.IO) { supervisor.readLogs(task.id) }
            if (logs.ok) {
                val url = WEB_URL_REGEX.findAll(logs.text).lastOrNull()?.groupValues?.get(1)
                if (url != null) return url
            }
            delay(POLL_INTERVAL_MS)
        }
        // 拿不到地址说明这次启动废了，回收掉刚拉起的进程，别留一个看不见的实例在后台。
        AndroidAgentLogger.info("Dsh action=start outcome=timeout id=${task.id}")
        stop()
        return null
    }

    /** 停止面板：先按 supervisor 记录有序停止，再按实例标记扫掉漏网进程。 */
    suspend fun stop(): Boolean = withContext(Dispatchers.IO) {
        val task = runtimeTask()
        val stopped = if (task == null) {
            true
        } else {
            supervisor.stop(task.id, gracefulWaitMs = STOP_GRACE_MS).also { result ->
                AndroidAgentLogger.info(
                    "Dsh action=stop outcome=${if (result) "succeeded" else "failed"} id=${task.id}",
                )
            }
        }
        // supervisor 按进程组回收；再按实例标记扫一遍 /proc，补掉脱离组漏网的进程。
        // 标记优先用本实例内存里的，App 重启后从任务记录的命令行里取回来。
        // 两者都拿不到时无从识别进程，只能依赖上面的进程组回收。
        val tag = instanceTag ?: task?.let { taskTag(it) }
        if (tag == null) return@withContext stopped
        val sweep = """
            tag=${shellQuote(tag)}
            for p in /proc/[0-9]*; do
              [ -r "${'$'}p/environ" ] || continue
              if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_DSH_INSTANCE=${'$'}tag"; then
                pid=${'$'}{p#/proc/}
                kill -9 "${'$'}pid" 2>/dev/null
              fi
            done
        """.trimIndent()
        InstallerShellRunner.run(
            command = sweep,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 同样条件再跑一遍，只打印剩余 pid；输出为空才算停干净。
        val check = """
            tag=${shellQuote(tag)}
            for p in /proc/[0-9]*; do
              [ -r "${'$'}p/environ" ] || continue
              if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -qx "ETA_DSH_INSTANCE=${'$'}tag"; then
                pid=${'$'}{p#/proc/}
                echo "${'$'}pid"
              fi
            done
        """.trimIndent()
        val verify = InstallerShellRunner.run(
            command = check,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        // 输出里可能混入 shell 提示或警告，只认纯数字行，避免把已停干净误判成有残留。
        val leftover = verify.output.lineSequence().any { it.trim().toIntOrNull() != null }
        val clean = stopped && verify.exitCode == 0 && !leftover
        if (clean) instanceTag = null
        clean
    }

    /**
     * 确保面板入口插件已就位，并把它登记进 profile 清单。
     *
     * 幂等：每次都重写插件文件（升级时自动更新），只在需要重启时返回 true——
     * 即插件层这次才第一次挂进 `dsh.profile.bundles`，dsh 必须重启一次才会加载它。
     * 只是补 `dependencies` 不需要重启：插件列表是每次现读清单算出来的。
     * profile 还不存在说明 dsh 从未启动过，先跳过，下次启动再装。
     */
    private suspend fun ensurePanelPlugin(): Boolean = withContext(Dispatchers.IO) {
        val hostRoot = File(rootfsPath())
        val hostManifest = File(hostRoot, "root/.dsh/profiles/web/package.json")
        if (!hostManifest.isFile) return@withContext false
        // 先看清单里有没有这个 bundle：没有才需要重启，有则只补文件与依赖声明。
        val needsRestart = runCatching { hostManifest.readText() }.getOrNull()
            ?.let { !it.contains("\"$PANEL_PLUGIN_ID\"") } ?: false
        val pluginDir = "/root/.dsh/profiles/node_modules/$PANEL_PLUGIN_ID"
        val command = buildString {
            append("set -e\n")
            // 早前版本曾把插件写进 dsh 安装目录，而 bundle 解析是「安装目录优先」，
            // 那份残留会盖掉 profile 里的新版本，必须先清掉再装。
            append("rm -rf ").append(shellQuote("/usr/local/lib/node_modules/$PANEL_PLUGIN_ID")).append('\n')
            append("mkdir -p ").append(shellQuote("$pluginDir/lib")).append('\n')
            append("mkdir -p ").append(shellQuote("$pluginDir/locale")).append('\n')
            append("printf '%s' ").append(shellQuote(PANEL_PLUGIN_PACKAGE_JSON))
                .append(" > ").append(shellQuote("$pluginDir/package.json")).append('\n')
            append("printf '%s' ").append(shellQuote(PANEL_PLUGIN_INDEX_JS))
                .append(" > ").append(shellQuote("$pluginDir/lib/index.js")).append('\n')
            append("printf '%s' ").append(shellQuote(PANEL_PLUGIN_PATCH))
                .append(" > ").append(shellQuote("$pluginDir/cordis.patch.yml")).append('\n')
            append("printf '%s' ").append(shellQuote(PANEL_PLUGIN_LOCALE_ZH))
                .append(" > ").append(shellQuote("$pluginDir/locale/zh.json")).append('\n')
            append("printf '%s' ").append(shellQuote(PANEL_PLUGIN_LOCALE_EN))
                .append(" > ").append(shellQuote("$pluginDir/locale/en.json")).append('\n')
            append(": > ").append(shellQuote("$pluginDir/.eta-installed")).append('\n')
            append("node -e ").append(shellQuote(BUNDLE_PATCH_SCRIPT)).append('\n')
        }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = SWEEP_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        AndroidAgentLogger.info(
            "Dsh action=install-panel-plugin outcome=${if (result.exitCode == 0) "succeeded" else "failed"} " +
                "exitCode=${result.exitCode} needsRestart=$needsRestart",
        )
        result.exitCode == 0 && needsRestart
    }

    /** 卸载：先停进程，再逐个删掉 dsh、pnpm、用户数据与完成标记，最后回读确认。 */
    suspend fun uninstall(): Boolean = withContext(Dispatchers.IO) {
        // 停不干净就不动文件，但要把"还有进程在跑"和"扫尾校验本身失败"区分开：
        // 后者（比如 rootfs 异常、chroot 起不来）并不代表有进程残留，若一律拒绝，
        // 用户会卡在既卸不掉又装不了的状态。只有确实还有存活任务时才阻断。
        if (!stop() && running()) return@withContext false
        // 这些路径都在 rootfs 内、属主是 root，App 进程的 File.delete() 删不动，
        // 与安装时写 marker 一样在 Linux 环境内以默认身份执行；逐个写全，不用通配符。
        // 只删 dsh 自己的包目录，不删 @deepseek-ai 这个 scope 目录——它下面可能有别的包。
        val paths = listOf(
            "/usr/local/lib/node_modules/@deepseek-ai/dsh",
            "/usr/local/lib/node_modules/pnpm",
            "/usr/local/bin/dsh",
            "/usr/local/bin/pnpm",
            "/usr/local/bin/pnpx",
            // dsh 自己的数据：会话、附件、profiles、凭据、日志全在 DSH_HOME 下。
            "/root/.dsh",
            // pnpm 的全局 store 与元数据缓存，随 pnpm 一起卸。
            "/root/.local/share/pnpm",
            "/root/.cache/pnpm",
            // npm 装 dsh 时写下的包缓存，占安装体积的大头；删掉后 npm 会自行重建。
            "/root/.npm/_cacache",
            "/${LinuxPackageProfiles.DSH.markerName}",
        )
        // rm -rf 对不存在的路径也返回 0，光看退出码证明不了删干净，删完要回读。
        val command = "rm -rf " + paths.joinToString(" ") { shellQuote(it) }
        val result = InstallerShellRunner.run(
            command = command,
            timeoutSeconds = UNINSTALL_TIMEOUT_SECONDS,
            environment = environment(),
            linuxRootfsPath = rootfsPath(),
        )
        val leftovers = if (result.exitCode != 0) {
            emptyList()
        } else {
            InstallerShellRunner.run(
                command = "for f in " + paths.joinToString(" ") { shellQuote(it) } +
                    "; do { [ -e \"${'$'}f\" ] || [ -L \"${'$'}f\" ]; } && echo \"${'$'}f\"; done",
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
        if (removed) instanceTag = null
        removed
    }

    companion object {
        private const val TASK_DESCRIPTION = "dsh-runtime"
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

        /** dsh web 把面板地址打到日志，端口由 --port 0 随机分配。 */
        private val WEB_URL_REGEX = Regex("""dsh web: (http://127\.0\.0\.1:\d+/\?token=\S+)""")

        /** 启动命令里的实例标记，stop 扫尾与 App 重启后的恢复都靠它。 */
        private val INSTANCE_TAG_REGEX = Regex("""ETA_DSH_INSTANCE=([0-9a-fA-F-]{36})""")

        /**
         * 面板入口插件的包名。
         *
         * 为什么需要它：dsh 在 `api-request-trust.ts` 有一层防 DNS-rebinding 的跨站栅栏，
         * 带 `Sec-Fetch-Site: cross-site` 的请求一律 403。Android 从外部应用打开浏览器时，
         * 顶层导航就带这个标记，于是面板加载后被拒成一句 forbidden（实测 curl 与手动输入
         * 地址栏都能进，只有应用跳转不行）。dsh 是插件化架构，这里用官方插件位在请求链最前面
         * 把「来自回环、Host 也是回环」的该标记改写掉，不改 dsh 一行源码，升级也不会被覆盖。
         */
        private const val PANEL_PLUGIN_ID = "dsh-eta-panel"

        /**
         * 插件清单，按官方 bundle 的字段写全。
         *
         * `dsh.bundle.patch` 让它成为可加载的 bundle 层；`exports` 里的 locale 通配
         * 让 dsh 能读到标题和描述（插件列表按 locale 的 meta 显示，缺了只能显示包名）。
         * 注意：KDoc 里不要写出 `斜杠 星号` 这两个字符，Kotlin 的块注释可嵌套，
         * 会提前闭合注释并吃掉紧随其后的声明。
         */
        private val PANEL_PLUGIN_PACKAGE_JSON = """
{
  "name": "dsh-eta-panel",
  "version": "1.0.1",
  "description": "Let loopback panel requests opened from an external host app pass dsh authentication and the cross-site fence.",
  "type": "module",
  "main": "lib/index.js",
  "exports": {
    ".": "./lib/index.js",
    "./package.json": "./package.json",
    "./locale/*.json": "./locale/*.json"
  },
  "files": ["lib", "locale", "cordis.patch.yml"],
  "license": "MIT",
  "dsh": { "bundle": { "patch": "./cordis.patch.yml" } }
}
        """.trimIndent()

        /** 插件列表里显示的中文标题与描述；结构与官方 bundle 的 locale/zh.json 一致。 */
        private val PANEL_PLUGIN_LOCALE_ZH = """
{
  "meta": {
    "title": "Eta 面板入口",
    "description": "让从 Eta 菜单跳转过来的本地面板请求直接通过 dsh 的认证与跨站检查，无需手动粘贴 token。"
  }
}
        """.trimIndent()

        /** 英文回退；dsh 找不到当前语言时用它，也作为其它语言的兜底。 */
        private val PANEL_PLUGIN_LOCALE_EN = """
{
  "meta": {
    "title": "Eta Panel Entry",
    "description": "Let loopback panel requests opened from Eta pass dsh authentication and the cross-site fence without pasting a token."
  }
}
        """.trimIndent()

        private val PANEL_PLUGIN_INDEX_JS = """
/**
 * Eta 本地面板入口插件。
 *
 * 背景
 * dsh 的网页面板只认「带一次性 token 的入口地址」：访问 `/` 时用 token 换一个
 * 签名 cookie，之后靠 cookie 识别。从 Eta 菜单用 Intent 打开浏览器时：
 *   - 顶层导航被浏览器标成 cross-site，dsh 的跨站栅栏直接 403；
 *   - 且 SameSite=Strict 的 cookie 不会被发送，跳转后停在登录页。
 * 于是每次都得手动粘贴带 token 的地址。
 *
 * 做法
 * dsh 的根页面在 `readRoot` 里调用 `connection.authentication.authenticate()`，
 * 这是公开的凭证注册表：注册的认证器按顺序被询问，第一个返回 peer 的生效。
 * 这里注册一个只认本机的认证器，把面板请求视为 owner。
 *   - 走 dsh 自己的认证通道，不伪造 cookie，也不动 dsh 源码；
 *   - 只依赖公开 service 与公开事件，dsh 升级不会失效。
 *
 * 判定依据（实测得出，不是推测）
 * `authenticate()` 收到的是 WebServer 内部构造的对象，形如
 * `{ headers, method, url, signal }`：没有 socket，而且 headers 里**没有 host**。
 * 所以这里不能用 Host 或远端地址判断，只能靠「调用方没给 Host」+「Host 若是给了必须是回环」：
 *   - headers 里没有 host → 是本机 WebServer 内部的调用，放行；
 *   - 有 host → 必须是回环地址，否则不认。
 * 若把 dsh 绑到 0.0.0.0 且外部请求会带 host，则外部来源仍然会被拒绝。
 */

export const name = 'eta-panel-access'

/** 依赖的 dsh 服务；与内置认证插件同形。 */
export const inject = ['connection', 'connection.authentication']

/** 回环 Host 匹配；带不带端口都算。 */
const LOOPBACK_HOST = /^(127\.0\.0\.1|\[::1\]|localhost)(:\d+)?${"$"}/

/**
 * 该请求是否应当被视作本机已登录。
 *
 * @param headers 认证器收到的请求头；可能为空对象。
 * @returns 没有 Host（本机内部调用）或 Host 指向回环时为 true。
 */
function isLocalRequest(headers) {
  const host = headers?.host ?? headers?.Host
  if (host === undefined || host === '') return true
  return LOOPBACK_HOST.test(String(host))
}

export function apply(ctx) {
  // 凭证注册表：本机面板请求直接认作 owner。
  ctx['connection.authentication'].register({
    authenticate(request) {
      if (!isLocalRequest(request?.headers)) return undefined
      return ctx.connection.createPeer({ principal: { kind: 'owner' } })
    },
  })

  // 让本机请求能过 dsh 的跨站栅栏。
  ctx.inject(['webServer'], (webCtx) => {
    webCtx.on('webserver/request', async (request, response, next) => {
      if (!isLocalRequest(request.headers)) return next()
      if (request.headers['sec-fetch-site'] === 'cross-site') {
        request.headers['sec-fetch-site'] = 'none'
      }
      return next()
    })
  })
}
        """.trimIndent()

        private val PANEL_PLUGIN_PATCH = """
# Eta panel entry layer, inserted before the user patch layer.
- insert:
    - id: eta-panel-access
      name: "dsh-eta-panel"
        """.trimIndent()

        /**
         * 把插件登记进 profile 清单。
         *
         * 两处都要写，缺一不可：
         *   - `dependencies` 决定插件列表是否算「已安装」——dsh 的 listBundles() 用
         *     `dependencies.includes(name)` 判定，只挂 bundles 会加载但不出现在列表里；
         *   - `dsh.profile.bundles` 决定插件层是否被加载，顺序靠前以便最早接管请求。
         * `link:` 指向同目录下的实体包，pnpm 不会再联网拉取。
         */
        private val BUNDLE_PATCH_SCRIPT =
            """const fs=require("fs");""" +
                """const p="/root/.dsh/profiles/web/package.json";""" +
                """const d=JSON.parse(fs.readFileSync(p,"utf8"));""" +
                """const id="${PANEL_PLUGIN_ID}";""" +
                """d.dependencies=d.dependencies||{};""" +
                """if(d.dependencies[id]!=="link:../node_modules/"+id)d.dependencies[id]="link:../node_modules/"+id;""" +
                """const b=d.dsh.profile.bundles;""" +
                """if(!b.includes(id))b.unshift(id);""" +
                """fs.writeFileSync(p,JSON.stringify(d,null,2)+"\n")"""
    }
}
