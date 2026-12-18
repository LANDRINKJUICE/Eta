package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import java.io.File
import java.util.TimeZone
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths

internal enum class LinuxExecutionBackend(val wireName: String) {
    CHROOT("chroot"),
    PROOT("proot"),
}

/** App 进程的终端运行条件；读取能力不会触发 su 授权。 */
internal object TerminalRuntime {
    const val ROOT_WORKSPACE_PATH = EtaLayout.LEGACY_ROOT_WORKSPACE_PATH
    const val LINUX_WORKSPACE_PATH = EtaLayout.LINUX_WORKSPACE_PATH

    @Volatile private var appContext: Context? = null
    private var backgroundJobs: BackgroundTerminalJobs? = null

    @Synchronized
    fun backgroundJobs(context: Context): BackgroundTerminalJobs {
        val app = context.applicationContext
        return backgroundJobs ?: BackgroundTerminalJobs(
            supervisor = DetachedTaskSupervisor(AndroidAgentLogger, DetachedTaskSupervisor.defaultRecordsFile(app)),
            logger = AndroidAgentLogger,
            acquireLease = { onStop -> AgentExecutionService.acquire(app, "terminal-background-commands", onStop = onStop) },
            releaseLease = { AgentExecutionService.release("terminal-background-commands") },
            onCompleted = { BackgroundCommandNotification.show(app, it) },
            completionNotificationsEnabled = { app.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() },
        ).also { backgroundJobs = it }
    }

    fun acquireUserTask(id: String, onStop: () -> Unit): Boolean =
        appContext?.let { AgentExecutionService.acquire(it, id, onStop = onStop) } ?: true

    fun releaseUserTask(id: String) {
        if (appContext != null) AgentExecutionService.release(id)
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
        File(userWorkspacePath).mkdirs()
        if (layoutMode == EtaLayoutMode.V2) {
            EtaLayout.runtimeHost(context.filesDir).mkdirs()
        }
    }

    val rootAvailable: Boolean get() = RootAccess.isGranted
    val publicStorageGranted: Boolean get() = appContext != null && android.os.Environment.isExternalStorageManager()
    val nativeLibraryDir: File? get() = appContext?.applicationInfo?.nativeLibraryDir?.let(::File)
    val layoutMode: EtaLayoutMode get() = appContext?.let { EtaLayout.mode(it.filesDir) } ?: EtaLayoutMode.LEGACY

    val toolLayoutReady: Boolean get() = appContext?.let { EtaLayout.toolLayoutReady(it.filesDir) } ?: false

    val homeLayoutReady: Boolean get() = appContext?.let { EtaLayout.homeLayoutReady(it.filesDir) } ?: false

    val homeHostPath: String? get() = appContext?.let {
        val filesDir = it.filesDir
        if (EtaLayout.homeLayoutReady(filesDir)) EtaLayout.homeHost(filesDir).absolutePath else null
    }

    val tmpHostPath: String? get() = appContext?.let { EtaLayout.tmpHost(it.filesDir).absolutePath }

    fun toolDistroRoot(distribution: LinuxDistribution): String? =
        appContext?.let { context ->
            val filesDir = context.filesDir
            if (EtaLayout.toolLayoutReady(filesDir)) {
                EtaLayout.toolsHost(filesDir, distribution).absolutePath
            } else {
                null
            }
        }

    val userWorkspacePath: String get() = appContext?.let {
        EtaLayout.workspaceHost(it.filesDir, EtaLayout.mode(it.filesDir)).absolutePath
    } ?: File(System.getProperty("java.io.tmpdir"), "eta-terminal-workspace").absolutePath

    val runtimePath: String get() = appContext?.let {
        when (EtaLayout.mode(it.filesDir)) {
            EtaLayoutMode.V2 -> EtaLayout.runtimeHost(it.filesDir).absolutePath
            EtaLayoutMode.LEGACY -> ROOT_WORKSPACE_PATH
        }
    } ?: ROOT_WORKSPACE_PATH

    val temporaryDirectory: File get() = appContext?.let { File(it.cacheDir, "terminal/proot") }
        ?: File(System.getProperty("java.io.tmpdir"), "eta-proot")

    fun defaultIdentity(environment: TerminalEnvironment, rootfsPath: String? = null): String = when {
        environment.isLinux -> if (LinuxEnvironmentPaths.backendOf(rootfsPath) == LinuxExecutionBackend.PROOT) "user" else "root"
        rootAvailable -> "root"
        else -> "user"
    }

    fun workspace(identity: String): String = when {
        layoutMode == EtaLayoutMode.V2 -> userWorkspacePath
        identity == "root" -> ROOT_WORKSPACE_PATH
        else -> userWorkspacePath
    }

    /** 合法时区名的字符集；用于挡住会把 shell 命令改坏的输入。 */
    private val TIME_ZONE_PATTERN = Regex("""[A-Za-z0-9/_+-]{1,64}""")

    fun nativeExecutable(name: String): File? = nativeLibraryDir?.let { File(it, name) }
        ?.takeIf { it.isFile && it.canExecute() }

    /**
     * 要注入容器的 `TZ` 值；取不到合法时区时返回 null，由调用方退回容器默认（UTC）。
     *
     * rootfs 的 `/etc/localtime` 指向 `Etc/UTC`，容器里的日志时间戳会比手机时间差几个小时，
     * 排查问题时极易把「刚写的日志」看成「几小时前就停了」，所以把手机当前时区带进去。
     * 时区名会拼进 shell 命令，必须只放行 `[A-Za-z0-9/_+-]`，其余一律丢弃。
     */
    fun containerTimeZone(): String? =
        TimeZone.getDefault().id.takeIf { it.isNotEmpty() && TIME_ZONE_PATTERN.matches(it) }
}
