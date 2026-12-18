package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 一次性布局迁移：工作区/运行时收进 v2 布局，随后把工具程序/数据收进 `eta` 工具根。
 *
 * 只在没有 Eta Shell/工具进程占用旧工作区时执行；失败或占用时不写版本标记，
 * 旧布局保持可用，dsh/opencode/magpie 仍能按 legacy 路径启动。
 * 工作区版本与工具根版本分开提交，工具根迁移失败时工作区仍可继续用 legacy 工具路径。
 */
internal object EtaLayoutMigration {
    private const val MIGRATION_TIMEOUT_MILLIS = 120_000L
    private const val TOOL_MIGRATION_TIMEOUT_MILLIS = 180_000L
    private const val HOME_MIGRATION_TIMEOUT_MILLIS = 600_000L
    private const val RESULT_PREFIX = "ETA_MIGRATION="
    private const val TOOL_RESULT_PREFIX = "ETA_TOOL_MIGRATION="
    private const val HOME_RESULT_PREFIX = "ETA_HOME_MIGRATION="

    private val mutex = Mutex()

    @Volatile
    private var fallbackThisProcess = false

    /** 本进程里已经试过一次 home 迁移并且失败：别在每次 start() 时再重跑一遍把启动卡住。 */
    @Volatile
    private var homeAttemptFailed = false

    /** home 迁移期间拒绝新 shell，避免迁移扫描通过后又有进程写旧路径。 */
    @Volatile
    var homeMigrationRunning: Boolean = false
        private set

    suspend fun ensure(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        if (EtaLayout.mode(filesDir) == EtaLayoutMode.V2) return@withContext true
        if (fallbackThisProcess) return@withContext false
        if (!RootAccess.isGranted) {
            AndroidAgentLogger.warn("Eta layout migration skipped: root unavailable")
            return@withContext false
        }
        // 别的迁移正在跑（App 启动后台预热）就不排队等：服务启动直接用当前可用布局。
        if (!mutex.tryLock()) return@withContext false
        try {
            if (EtaLayout.mode(filesDir) == EtaLayoutMode.V2) return@withContext true
            return@withContext migrateLocked(appContext)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun ensureToolLayout(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        if (EtaLayout.toolLayoutReady(filesDir)) return@withContext true
        if (EtaLayout.mode(filesDir) != EtaLayoutMode.V2) return@withContext false
        if (fallbackThisProcess) return@withContext false
        if (!RootAccess.isGranted) {
            AndroidAgentLogger.warn("Eta tool layout migration skipped: root unavailable")
            return@withContext false
        }
        if (!mutex.tryLock()) return@withContext false
        try {
            if (EtaLayout.toolLayoutReady(filesDir)) return@withContext true
            return@withContext migrateToolLayoutLocked(appContext)
        } finally {
            mutex.unlock()
        }
    }

    suspend fun ensureHomeLayout(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        if (EtaLayout.homeLayoutReady(filesDir)) return@withContext true
        // 上次合并已经把 home 内容做完、只差版本标记（超时/进程被杀）：补标记即可，不重跑合并。
        if (EtaLayout.homeReadyFlag(filesDir).isFile) {
            return@withContext writeHomeLayoutMarker(filesDir)
        }
        if (!EtaLayout.toolLayoutReady(filesDir)) return@withContext false
        if (fallbackThisProcess || homeAttemptFailed) return@withContext false
        if (!RootAccess.isGranted) {
            AndroidAgentLogger.warn("Eta home layout migration skipped: root unavailable")
            return@withContext false
        }
        if (!mutex.tryLock()) return@withContext false
        try {
            if (EtaLayout.homeLayoutReady(filesDir)) return@withContext true
            homeMigrationRunning = true
            try {
                when (migrateHomeLayoutLocked(appContext)) {
                    HomeMigrationOutcome.COPIED -> return@withContext true
                    HomeMigrationOutcome.IN_USE -> return@withContext false
                    HomeMigrationOutcome.FAILED -> {
                        homeAttemptFailed = true
                        return@withContext false
                    }
                }
            } finally {
                homeMigrationRunning = false
            }
        } finally {
            mutex.unlock()
        }
    }

    /** 用户在界面上主动点「重试迁移」：清掉本进程的失败记忆，按顺序再走一遍。 */
    suspend fun retry(context: Context): Boolean = withContext(Dispatchers.IO) {
        homeAttemptFailed = false
        fallbackThisProcess = false
        val appContext = context.applicationContext
        if (!ensure(appContext)) return@withContext false
        if (!ensureToolLayout(appContext)) return@withContext false
        ensureHomeLayout(appContext)
    }

    private suspend fun migrateLocked(context: Context): Boolean {
        val filesDir = context.filesDir
        val uid = android.os.Process.myUid()
        val script = migrationScript(filesDir, uid)
        val result = BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
            executor.execute(
                command = script,
                timeoutMillis = MIGRATION_TIMEOUT_MILLIS,
                maxOutputBytes = 4096,
            )
        }
        val marker = result.stdout.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith(RESULT_PREFIX) }
            ?.substringAfter(RESULT_PREFIX)
            .orEmpty()
        writeMigrationLog(filesDir, result.exitCode, marker, result.errorCode, result.stderr)
        if (result.exitCode != 0 || marker.isEmpty()) {
            AndroidAgentLogger.warn(
                "Eta layout migration failed: exit=${result.exitCode} marker=${marker.ifEmpty { "none" }} " +
                    "error=${result.errorCode.ifBlank { "none" }} stderr=${result.stderr.take(160)}",
            )
            return false
        }
        return when (marker) {
            "IN_USE" -> {
                AndroidAgentLogger.info("Eta layout migration deferred: legacy workspace still in use")
                false
            }
            "FRESH" -> {
                if (!createFreshLayout(filesDir)) {
                    AndroidAgentLogger.warn("Eta layout migration failed: cannot create v2 layout")
                    return false
                }
                true
            }
            "COPIED" -> {
                val workspace = File(filesDir, "linux/workspace")
                if (!workspace.isDirectory) {
                    AndroidAgentLogger.warn("Eta layout migration failed: copied workspace missing")
                    return false
                }
                if (!writeVersionMarker(filesDir)) {
                    AndroidAgentLogger.warn("Eta layout migration failed: cannot write version marker")
                    return false
                }
                true
            }
            else -> {
                AndroidAgentLogger.warn("Eta layout migration failed: unknown marker=$marker")
                false
            }
        }
    }

    private fun installedRootfsTargets(context: Context): List<Pair<LinuxDistribution, File>> =
        LinuxDistribution.entries.mapNotNull { distribution ->
            val chroot = LinuxEnvironmentPaths.rootfsDir(context, distribution, LinuxExecutionBackend.CHROOT)
            val proot = LinuxEnvironmentPaths.rootfsDir(context, distribution, LinuxExecutionBackend.PROOT)
            val rootfs = when {
                File(chroot, LinuxEnvironmentPaths.READY_MARKER).isFile -> chroot
                File(proot, LinuxEnvironmentPaths.READY_MARKER).isFile -> proot
                else -> null
            }
            rootfs?.let { distribution to it }
        }

    private suspend fun migrateToolLayoutLocked(context: Context): Boolean {
        val filesDir = context.filesDir
        val targets = installedRootfsTargets(context)
        if (targets.isEmpty()) {
            createEmptyToolLayout(filesDir)
            return false
        }
        val script = toolMigrationScript(filesDir, targets, android.os.Process.myUid())
        val result = BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
            executor.execute(
                command = script,
                timeoutMillis = TOOL_MIGRATION_TIMEOUT_MILLIS,
                maxOutputBytes = 8192,
            )
        }
        val marker = result.stdout.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith(TOOL_RESULT_PREFIX) }
            ?.substringAfter(TOOL_RESULT_PREFIX)
            .orEmpty()
        writeMigrationLog(filesDir, result.exitCode, "TOOL:$marker", result.errorCode, result.stderr)
        if (marker == "IN_USE") {
            AndroidAgentLogger.info("Eta tool layout migration deferred: Eta process still running")
            return false
        }
        if (result.exitCode != 0 || marker != "COPIED") {
            AndroidAgentLogger.warn(
                "Eta tool layout migration failed: exit=${result.exitCode} marker=${marker.ifEmpty { "none" }} " +
                    "error=${result.errorCode.ifBlank { "none" }} stderr=${result.stderr.take(160)}",
            )
            return false
        }
        if (!writeToolLayoutMarker(filesDir)) {
            AndroidAgentLogger.warn("Eta tool layout migration failed: cannot write marker")
            return false
        }
        return true
    }

    private fun createEmptyToolLayout(filesDir: File): Boolean {
        val eta = EtaLayout.etaRootHost(filesDir)
        val directories = listOf(
            eta,
            File(eta, "tools"),
            File(eta, "data"),
            File(eta, "manifests"),
            File(eta, "staging"),
            File(eta, "tmp"),
            File(eta, "logs"),
        )
        return directories.all { it.mkdirs() || it.isDirectory }
    }

    private fun writeToolLayoutMarker(filesDir: File): Boolean = try {
        val target = EtaLayout.toolLayoutVersionFile(filesDir)
        val temporary = File(filesDir, "${EtaLayout.TOOL_LAYOUT_VERSION_FILE_NAME}.tmp")
        temporary.writeText(EtaLayout.VERSION_TOOL_V2)
        if (!temporary.renameTo(target)) {
            target.writeText(EtaLayout.VERSION_TOOL_V2)
            temporary.delete()
        }
        true
    } catch (failure: Exception) {
        AndroidAgentLogger.warn("Eta tool layout marker write failed: ${failure.javaClass.simpleName}")
        false
    }

    private fun toolMigrationScript(
        filesDir: File,
        targets: List<Pair<LinuxDistribution, File>>,
        uid: Int,
    ): String {
        val etaPath = EtaLayout.etaRootHost(filesDir).absolutePath
        val dataPath = EtaLayout.toolDataHost(filesDir).absolutePath
        val manifestsPath = EtaLayout.manifestsHost(filesDir).absolutePath
        val stagingPath = EtaLayout.stagingHost(filesDir).absolutePath
        val builder = StringBuilder()
        builder.appendLine("eta=${shellQuote(etaPath)}")
        builder.appendLine(
            """
            in_use=0
            for p in /proc/[0-9]*; do
              [ -r "${'$'}p/environ" ] || continue
              if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -E '^ETA_PROCESS_OWNER=|^ETA_(DSH|OPENCODE|MAGPIE)_' >/dev/null 2>&1; then
                in_use=1
                break
              fi
            done
            if [ "${'$'}in_use" = 1 ]; then
              echo ETA_TOOL_MIGRATION=IN_USE
              exit 0
            fi
            mkdir -p "${'$'}eta/tools" "${'$'}eta/data" "${'$'}eta/manifests" "${'$'}eta/staging" "${'$'}eta/tmp" "${'$'}eta/logs" || { echo ETA_TOOL_MIGRATION=FAILED_MKDIR; exit 1; }
            """.trimIndent(),
        )
        builder.appendLine(
            """
            copy_item() {
              eta_src=${'$'}1
              eta_dst=${'$'}2
              if [ ! -e "${'$'}eta_src" ] && [ ! -L "${'$'}eta_src" ]; then return 0; fi
              rm -rf "${'$'}eta_dst" || return 1
              mkdir -p "${'$'}(dirname "${'$'}eta_dst")" || return 1
              cp -al "${'$'}eta_src" "${'$'}eta_dst" 2>/dev/null || cp -a "${'$'}eta_src" "${'$'}eta_dst" || return 1
            }
            copy_file() {
              eta_src=${'$'}1
              eta_dst=${'$'}2
              [ -f "${'$'}eta_src" ] || return 0
              mkdir -p "${'$'}(dirname "${'$'}eta_dst")" || return 1
              cp -a "${'$'}eta_src" "${'$'}eta_dst" || return 1
            }
            """.trimIndent(),
        )
        targets.forEachIndexed { index, (distribution, rootfs) ->
            val root = rootfs.absolutePath
            val tools = EtaLayout.toolsHost(filesDir, distribution).absolutePath
            val distro = distribution.wireName
            builder.appendLine("mkdir -p ${shellQuote("$tools/bin")} ${shellQuote("$root/android")} || { echo ETA_TOOL_MIGRATION=FAILED_MKDIR; exit 1; }")
            listOf("node", "opencode", "python", "uv", "uv-tools", "apk-analysis").forEach { name ->
                builder.appendLine(
                    "copy_item ${shellQuote("$root/opt/eta/$name")} ${shellQuote("$tools/$name")} || " +
                        "{ echo ETA_TOOL_MIGRATION=FAILED_${name.uppercase()}; exit 1; }",
                )
            }
            val magpieFromOpt = shellQuote("$root/opt/eta/magpie")
            val magpieFromBin = shellQuote("$root/usr/local/bin/magpie")
            builder.appendLine(
                "if [ -f $magpieFromOpt ]; then copy_item $magpieFromOpt ${shellQuote("$tools/magpie")} || " +
                    "{ echo ETA_TOOL_MIGRATION=FAILED_MAGPIE; exit 1; }; " +
                    "elif [ -f $magpieFromBin ]; then copy_item $magpieFromBin ${shellQuote("$tools/magpie")} || " +
                    "{ echo ETA_TOOL_MIGRATION=FAILED_MAGPIE; exit 1; }; fi",
            )
            val dshSource = shellQuote("$root/usr/local/lib/node_modules/@deepseek-ai/dsh")
            val dshTarget = shellQuote("$tools/lib/node_modules/@deepseek-ai/dsh")
            builder.appendLine(
                "if [ -d $dshSource ]; then copy_item $dshSource $dshTarget || " +
                    "{ echo ETA_TOOL_MIGRATION=FAILED_DSH; exit 1; }; " +
                    "ln -sfn ../lib/node_modules/@deepseek-ai/dsh/lib/bin.js ${shellQuote("$tools/bin/dsh")} || exit 1; fi",
            )
            val panelSource = shellQuote("$root/usr/local/lib/node_modules/dsh-eta-panel")
            val panelTarget = shellQuote("$tools/lib/node_modules/dsh-eta-panel")
            builder.appendLine("if [ -d $panelSource ]; then copy_item $panelSource $panelTarget || exit 1; fi")
            val pnpmSource = shellQuote("$root/usr/local/lib/node_modules/pnpm")
            val pnpmTarget = shellQuote("$tools/lib/node_modules/pnpm")
            builder.appendLine(
                "if [ -d $pnpmSource ]; then copy_item $pnpmSource $pnpmTarget || " +
                    "{ echo ETA_TOOL_MIGRATION=FAILED_PNPM; exit 1; }; " +
                    "ln -sfn ../lib/node_modules/pnpm/bin/pnpm.mjs ${shellQuote("$tools/bin/pnpm")} || exit 1; " +
                    "ln -sfn ../lib/node_modules/pnpm/bin/pnpx.mjs ${shellQuote("$tools/bin/pnpx")} || exit 1; " +
                    "ln -sfn ../lib/node_modules/pnpm/bin/pnpm.mjs ${shellQuote("$tools/bin/pn")} || exit 1; " +
                    "ln -sfn ../lib/node_modules/pnpm/bin/pnpx.mjs ${shellQuote("$tools/bin/pnx")} || exit 1; fi",
            )
            builder.appendLine(
                "copy_file ${shellQuote("$root/usr/local/bin/opencode")} ${shellQuote("$tools/bin/opencode")} || exit 1",
            )
            for (helperName in listOf("eta-apt", "eta-apk")) {
                builder.appendLine(
                    "copy_file ${shellQuote("$root/usr/local/bin/$helperName")} ${shellQuote("$tools/bin/$helperName")} || exit 1",
                )
                builder.appendLine(
                    "chmod 0755 ${shellQuote("$tools/bin/$helperName")} 2>/dev/null || true",
                )
            }
            builder.appendLine(
                "chmod 0755 ${shellQuote("$tools/bin/opencode")} 2>/dev/null || true",
            )
            builder.appendLine(
                """
                for name in uv uvx; do
                  eta_src=${shellQuote("$root/usr/local/bin/")}${'$'}name
                  if [ -f "${'$'}eta_src" ]; then
                    sed -e "s#/usr/local/bin#/opt/eta/bin#g" "${'$'}eta_src" > ${shellQuote("$tools/bin/")}${'$'}name || exit 1
                    chmod 0755 ${shellQuote("$tools/bin/")}${'$'}name || exit 1
                  fi
                done
                """.trimIndent(),
            )
            val magpieWrapper = "#!/bin/sh\nexec /opt/eta/magpie \"${'$'}@\"\n"
            builder.appendLine(
                "printf %s ${shellQuote(magpieWrapper)} > ${shellQuote("$tools/bin/magpie")} && " +
                    "chmod 0755 ${shellQuote("$tools/bin/magpie")} || exit 1",
            )
            builder.appendLine(
                """
                for link in ${shellQuote("$root/usr/local/bin/")}*; do
                  [ -L "${'$'}link" ] || continue
                  eta_name=${'$'}(basename "${'$'}link")
                  eta_target=${'$'}(readlink "${'$'}link") || continue
                  case "${'$'}eta_target" in
                    /opt/eta/*) ln -sfn "${'$'}eta_target" ${shellQuote("$tools/bin/")}${'$'}eta_name ;;
                    ../../../opt/eta/*) ln -sfn "/opt/eta/${'$'}{eta_target#../../../opt/eta/}" ${shellQuote("$tools/bin/")}${'$'}eta_name ;;
                  esac
                done
                """.trimIndent(),
            )
            if (index == 0) {
                val rootPrefix = root
                builder.appendLine(
                    "mkdir -p ${shellQuote("$dataPath/dsh/xdg/config")} ${shellQuote("$dataPath/dsh/xdg/cache")} " +
                        "${shellQuote("$dataPath/dsh/xdg/data")} ${shellQuote("$dataPath/dsh/xdg/state")} " +
                        "${shellQuote("$dataPath/dsh/npm")} ${shellQuote("$dataPath/dsh/bun")} " +
                        "${shellQuote("$dataPath/eta/cookies")} || { echo ETA_TOOL_MIGRATION=FAILED_MKDIR_DATA; exit 1; }",
                )
                listOf(
                    "$rootPrefix/root/.dsh" to "$dataPath/dsh",
                    "$rootPrefix/root/.config" to "$dataPath/dsh/xdg/config",
                    "$rootPrefix/root/.cache" to "$dataPath/dsh/xdg/cache",
                    "$rootPrefix/root/.local/share" to "$dataPath/dsh/xdg/data",
                    "$rootPrefix/root/.local/state" to "$dataPath/dsh/xdg/state",
                    "$rootPrefix/root/.config/opencode" to "$dataPath/opencode/config/opencode",
                    "$rootPrefix/root/.local/share/opencode" to "$dataPath/opencode/data/opencode",
                    "$rootPrefix/root/.cache/opencode" to "$dataPath/opencode/cache/opencode",
                    "$rootPrefix/root/.local/state/opencode" to "$dataPath/opencode/state/opencode",
                    "$rootPrefix/root/.config/magpie" to "$dataPath/magpie/config/magpie",
                    "$rootPrefix/root/.local/share/magpie" to "$dataPath/magpie/data/magpie",
                    "$rootPrefix/root/.cache/magpie" to "$dataPath/magpie/cache/magpie",
                    "$rootPrefix/root/.local/state/magpie" to "$dataPath/magpie/state/magpie",
                    "$rootPrefix/root/.eta/cookies" to "$dataPath/eta/cookies",
                    "$rootPrefix/root/.npm" to "$dataPath/dsh/npm",
                    "$rootPrefix/root/.bun" to "$dataPath/dsh/bun",
                ).forEach { (source, target) ->
                    builder.appendLine(
                        "copy_item ${shellQuote(source)} ${shellQuote(target)} || " +
                            "{ echo ETA_TOOL_MIGRATION=FAILED_DATA; exit 1; }",
                    )
                }
                builder.appendLine(
                    "copy_file ${shellQuote("$rootPrefix/root/.npmrc")} ${shellQuote("$dataPath/dsh/npmrc")} || " +
                        "{ echo ETA_TOOL_MIGRATION=FAILED_NPMRC; exit 1; }",
                )
                builder.appendLine(
                    "[ -f ${shellQuote("$dataPath/dsh/npmrc")} ] || : > ${shellQuote("$dataPath/dsh/npmrc")}",
                )
            }
            builder.appendLine("mkdir -p ${shellQuote("$manifestsPath/$distro")} || exit 1")
            builder.appendLine(
                "for marker in ${shellQuote("$root/")}.eta-*-ready; do " +
                    "[ -f \"${'$'}marker\" ] || continue; cp -a \"${'$'}marker\" ${shellQuote("$manifestsPath/$distro/")} || exit 1; done",
            )
            builder.appendLine("mkdir -p ${shellQuote("$stagingPath/$distro")} || exit 1")
            builder.appendLine(
                "for item in ${shellQuote("$root/opt/eta/")}*.installing; do " +
                    "[ -e \"${'$'}item\" ] || continue; cp -a \"${'$'}item\" ${shellQuote("$stagingPath/$distro/")} || exit 1; done",
            )
        }
        builder.appendLine(
            "chown -R $uid:$uid ${shellQuote(EtaLayout.etaRootHost(filesDir).absolutePath)}/tools " +
                "2>/dev/null || true",
        )
        builder.appendLine(
            "for eta_child in ${shellQuote("${EtaLayout.etaRootHost(filesDir).absolutePath}/data")}/*; do " +
                "[ -e \"${'$'}eta_child\" ] || continue; " +
                "[ \"${'$'}(basename \"${'$'}eta_child\")\" = home ] && continue; " +
                "chown -R $uid:$uid \"${'$'}eta_child\" 2>/dev/null || true; done",
        )
        builder.appendLine("echo ETA_TOOL_MIGRATION=COPIED")
        return builder.toString()
    }

    private enum class HomeMigrationOutcome { COPIED, IN_USE, FAILED }

    private suspend fun migrateHomeLayoutLocked(context: Context): HomeMigrationOutcome {
        val filesDir = context.filesDir
        val targets = installedRootfsTargets(context)
        val selected = LinuxEnvironmentSettingsRepository.current(context)
        val rootfs = targets.firstOrNull { it.first == selected }?.second ?: targets.firstOrNull()?.second
        if (rootfs == null) {
            AndroidAgentLogger.warn("Eta home layout migration skipped: no ready rootfs")
            return HomeMigrationOutcome.FAILED
        }
        val script = homeMigrationScript(filesDir, rootfs, android.os.Process.myUid())
        val result = BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
            executor.execute(
                command = script,
                timeoutMillis = HOME_MIGRATION_TIMEOUT_MILLIS,
                maxOutputBytes = 8192,
            )
        }
        val marker = result.stdout.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith(HOME_RESULT_PREFIX) }
            ?.substringAfter(HOME_RESULT_PREFIX)
            .orEmpty()
        writeMigrationLog(filesDir, result.exitCode, "HOME:$marker", result.errorCode, result.stderr)
        if (marker == "IN_USE") {
            AndroidAgentLogger.info("Eta home layout migration deferred: Eta process still running")
            return HomeMigrationOutcome.IN_USE
        }
        if (result.exitCode != 0 || marker != "COPIED") {
            AndroidAgentLogger.warn(
                "Eta home layout migration failed: exit=${result.exitCode} marker=${marker.ifEmpty { "none" }} " +
                    "error=${result.errorCode.ifBlank { "none" }} stderr=${result.stderr.take(160)}",
            )
            return HomeMigrationOutcome.FAILED
        }
        if (!writeHomeLayoutMarker(filesDir)) {
            AndroidAgentLogger.warn("Eta home layout migration failed: cannot write marker")
            return HomeMigrationOutcome.FAILED
        }
        return HomeMigrationOutcome.COPIED
    }

    private fun writeHomeLayoutMarker(filesDir: File): Boolean = try {
        val target = EtaLayout.homeLayoutVersionFile(filesDir)
        val temporary = File(filesDir, "${EtaLayout.HOME_LAYOUT_VERSION_FILE_NAME}.tmp")
        temporary.writeText(EtaLayout.VERSION_HOME_V2)
        if (!temporary.renameTo(target)) {
            target.writeText(EtaLayout.VERSION_HOME_V2)
            temporary.delete()
        }
        true
    } catch (failure: Exception) {
        AndroidAgentLogger.warn("Eta home layout marker write failed: ${failure.javaClass.simpleName}")
        false
    }

    private fun homeMigrationScript(filesDir: File, rootfs: File, uid: Int): String {
        val home = EtaLayout.homeHost(filesDir).absolutePath
        val stage = "$home.staging"
        val data = EtaLayout.toolDataHost(filesDir).absolutePath
        val tmp = "${EtaLayout.workspaceHost(filesDir).absolutePath}/eta/tmp"
        val rootHome = "${rootfs.absolutePath.trimEnd('/')}/root"
        val rootDir = rootfs.absolutePath.trimEnd('/')
        val builder = StringBuilder()
        builder.appendLine("home=${shellQuote(home)}")
        builder.appendLine("stage=${shellQuote(stage)}")
        builder.appendLine("data=${shellQuote(data)}")
        builder.appendLine("tmp=${shellQuote(tmp)}")
        builder.appendLine("root_home=${shellQuote(rootHome)}")
        builder.appendLine("root_dir=${shellQuote(rootDir)}")
        builder.appendLine(
            """
            in_use=0
            for p in /proc/[0-9]*; do
              [ -r "${'$'}p/environ" ] || continue
              if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -E '^ETA_PROCESS_OWNER=|^ETA_(DSH|OPENCODE|MAGPIE)_' >/dev/null 2>&1; then
                in_use=1
                break
              fi
            done
            if [ "${'$'}in_use" = 1 ]; then
              echo ETA_HOME_MIGRATION=IN_USE
              exit 0
            fi
            mkdir -p "${'$'}root_dir/android" || { echo ETA_HOME_MIGRATION=FAILED_MKDIR_ANDROID; exit 1; }
            rm -rf "${'$'}stage" || { echo ETA_HOME_MIGRATION=FAILED_CLEAN_STAGE; exit 1; }
            mkdir -p "${'$'}stage" || { echo ETA_HOME_MIGRATION=FAILED_MKDIR_STAGE; exit 1; }
            cp -al "${'$'}root_home/." "${'$'}stage/" 2>/dev/null || cp -a "${'$'}root_home/." "${'$'}stage/" || {
              echo ETA_HOME_MIGRATION=FAILED_ROOT_COPY
              exit 1
            }
            copy_one() {
              local eta_src=${'$'}1
              local eta_dst=${'$'}2
              if [ -e "${'$'}eta_dst" ] || [ -L "${'$'}eta_dst" ]; then
                if [ "${'$'}eta_src" -ef "${'$'}eta_dst" ] 2>/dev/null; then return 0; fi
                rm -rf "${'$'}eta_dst" || return 1
              fi
              cp -al "${'$'}eta_src" "${'$'}eta_dst" 2>/dev/null || cp -a "${'$'}eta_src" "${'$'}eta_dst" || return 1
            }
            merge_dir() {
              local eta_src=${'$'}1
              local eta_dst=${'$'}2
              local eta_entry eta_name
              [ -d "${'$'}eta_src" ] || return 0
              mkdir -p "${'$'}eta_dst" || return 1
              for eta_entry in "${'$'}eta_src"/.[!.]* "${'$'}eta_src"/..?* "${'$'}eta_src"/*; do
                [ -e "${'$'}eta_entry" ] || [ -L "${'$'}eta_entry" ] || continue
                eta_name=${'$'}{eta_entry##*/}
                if [ -d "${'$'}eta_entry" ] && [ ! -L "${'$'}eta_entry" ]; then
                  merge_dir "${'$'}eta_entry" "${'$'}eta_dst/${'$'}eta_name" || return 1
                else
                  copy_one "${'$'}eta_entry" "${'$'}eta_dst/${'$'}eta_name" || return 1
                fi
              done
            }
            if [ -d "${'$'}data/dsh" ]; then
              mkdir -p "${'$'}stage/.dsh" || exit 1
              for eta_entry in "${'$'}data/dsh"/.[!.]* "${'$'}data/dsh"/..?* "${'$'}data/dsh"/*; do
                [ -e "${'$'}eta_entry" ] || [ -L "${'$'}eta_entry" ] || continue
                eta_name=${'$'}(basename "${'$'}eta_entry")
                case "${'$'}eta_name" in xdg|npm|bun|npmrc) continue;; esac
                if [ -d "${'$'}eta_entry" ] && [ ! -L "${'$'}eta_entry" ]; then
                  merge_dir "${'$'}eta_entry" "${'$'}stage/.dsh/${'$'}eta_name" || { echo ETA_HOME_MIGRATION=FAILED_DSH; exit 1; }
                else
                  copy_one "${'$'}eta_entry" "${'$'}stage/.dsh/${'$'}eta_name" || { echo ETA_HOME_MIGRATION=FAILED_DSH; exit 1; }
                fi
              done
            fi
            merge_dir "${'$'}data/dsh/xdg/config" "${'$'}stage/.config" || { echo ETA_HOME_MIGRATION=FAILED_DSH_XDG; exit 1; }
            merge_dir "${'$'}data/dsh/xdg/cache" "${'$'}stage/.cache" || { echo ETA_HOME_MIGRATION=FAILED_DSH_XDG; exit 1; }
            merge_dir "${'$'}data/dsh/xdg/data" "${'$'}stage/.local/share" || { echo ETA_HOME_MIGRATION=FAILED_DSH_XDG; exit 1; }
            merge_dir "${'$'}data/dsh/xdg/state" "${'$'}stage/.local/state" || { echo ETA_HOME_MIGRATION=FAILED_DSH_XDG; exit 1; }
            merge_dir "${'$'}data/dsh/npm" "${'$'}stage/.npm" || { echo ETA_HOME_MIGRATION=FAILED_DSH_NPM; exit 1; }
            merge_dir "${'$'}data/dsh/bun" "${'$'}stage/.bun" || { echo ETA_HOME_MIGRATION=FAILED_DSH_BUN; exit 1; }
            if [ -f "${'$'}data/dsh/npmrc" ]; then
              copy_one "${'$'}data/dsh/npmrc" "${'$'}stage/.npmrc" || { echo ETA_HOME_MIGRATION=FAILED_NPMRC; exit 1; }
            fi
            merge_dir "${'$'}data/opencode/config" "${'$'}stage/.config" || { echo ETA_HOME_MIGRATION=FAILED_OPENCODE; exit 1; }
            merge_dir "${'$'}data/opencode/data" "${'$'}stage/.local/share" || { echo ETA_HOME_MIGRATION=FAILED_OPENCODE; exit 1; }
            merge_dir "${'$'}data/opencode/cache" "${'$'}stage/.cache" || { echo ETA_HOME_MIGRATION=FAILED_OPENCODE; exit 1; }
            merge_dir "${'$'}data/opencode/state" "${'$'}stage/.local/state" || { echo ETA_HOME_MIGRATION=FAILED_OPENCODE; exit 1; }
            merge_dir "${'$'}data/magpie/config" "${'$'}stage/.config" || { echo ETA_HOME_MIGRATION=FAILED_MAGPIE; exit 1; }
            merge_dir "${'$'}data/magpie/data" "${'$'}stage/.local/share" || { echo ETA_HOME_MIGRATION=FAILED_MAGPIE; exit 1; }
            merge_dir "${'$'}data/magpie/cache" "${'$'}stage/.cache" || { echo ETA_HOME_MIGRATION=FAILED_MAGPIE; exit 1; }
            merge_dir "${'$'}data/magpie/state" "${'$'}stage/.local/state" || { echo ETA_HOME_MIGRATION=FAILED_MAGPIE; exit 1; }
            merge_dir "${'$'}data/eta/cookies" "${'$'}stage/.eta/cookies" || { echo ETA_HOME_MIGRATION=FAILED_COOKIES; exit 1; }
            if [ -d "${'$'}home" ]; then
              merge_dir "${'$'}home" "${'$'}stage" || { echo ETA_HOME_MIGRATION=FAILED_MERGE_HOME; exit 1; }
            fi
            printf 2 > "${'$'}stage/.eta-home-ready" || { echo ETA_HOME_MIGRATION=FAILED_READY; exit 1; }
            chown -R $uid:$uid "${'$'}stage" || { echo ETA_HOME_MIGRATION=FAILED_CHOWN; exit 1; }
            chmod 700 "${'$'}stage" || true
            chmod 1777 "${'$'}tmp" || true
            rm -rf "${'$'}home.previous" || { echo ETA_HOME_MIGRATION=FAILED_BACKUP; exit 1; }
            if [ -d "${'$'}home" ]; then
              mv "${'$'}home" "${'$'}home.previous" || { echo ETA_HOME_MIGRATION=FAILED_BACKUP; exit 1; }
            fi
            if ! mv "${'$'}stage" "${'$'}home"; then
              [ -d "${'$'}home.previous" ] && mv "${'$'}home.previous" "${'$'}home"
              echo ETA_HOME_MIGRATION=FAILED_REPLACE
              exit 1
            fi
            rm -rf "${'$'}home.previous" || true
            echo ETA_HOME_MIGRATION=COPIED
            """.trimIndent(),
        )
        return builder.toString()
    }

    /**
     * 新布局启动失败时回到 legacy：只删除版本标记，不删除 v2 目录和旧布局，
     * 下一次进程启动仍可重试；本次进程内不再自动迁移，避免反复卡住 dsh/magpie。
     */
    fun fallbackToLegacy(context: Context, reason: String): Boolean {
        val filesDir = context.applicationContext.filesDir
        fallbackThisProcess = true
        // 保留 home 标记：home 数据已经是统一数据，回退时只用 legacy 启动，不能丢 home 写入。
        val markers = listOf(
            EtaLayout.versionFile(filesDir),
            EtaLayout.toolLayoutVersionFile(filesDir),
        )
        val removed = markers.all { marker -> !marker.exists() || marker.delete() }
        writeMigrationLog(filesDir, -1, "FALLBACK:$reason", "", "")
        AndroidAgentLogger.warn("Eta layout fallback to legacy: reason=$reason markersRemoved=$removed")
        return removed
    }

    /** 清理统一 tmp 中超过 7 天的条目；跳过 socket，避免删到仍在监听的临时通信。 */
    suspend fun cleanupTmp(context: Context): Boolean = withContext(Dispatchers.IO) {
        val filesDir = context.applicationContext.filesDir
        if (!EtaLayout.toolLayoutReady(filesDir) && !EtaLayout.homeLayoutReady(filesDir)) {
            return@withContext false
        }
        val tmp = EtaLayout.tmpHost(filesDir)
        if (!tmp.isDirectory) return@withContext false
        val command = "find ${shellQuote(tmp.absolutePath)} -mindepth 1 -maxdepth 1 -mtime +7 " +
            "! -type s -exec rm -rf {} \\;"
        val result = BoundedRootCommandExecutor(AndroidAgentLogger).use { executor ->
            executor.execute(
                command = command,
                timeoutMillis = 30_000L,
                maxOutputBytes = 4096,
            )
        }
        if (result.exitCode != 0) {
            AndroidAgentLogger.warn(
                "Eta tmp cleanup failed: exit=${result.exitCode} error=${result.errorCode.ifBlank { "none" }}",
            )
            return@withContext false
        }
        true
    }

    private fun writeMigrationLog(
        filesDir: File,
        exitCode: Int,
        marker: String,
        errorCode: String,
        stderr: String,
    ) {
        runCatching {
            val line = "${System.currentTimeMillis()} exit=$exitCode marker=${marker.ifEmpty { "none" }} " +
                "error=${errorCode.ifBlank { "none" }} stderr=${stderr.take(200).replace('\n', ' ')}\n"
            File(filesDir, "eta-layout-migration.log").appendText(line)
        }
    }

    private fun createFreshLayout(filesDir: File): Boolean {
        val workspace = File(filesDir, "linux/workspace")
        if (!createLayoutDirs(workspace)) return false
        val runtime = EtaLayout.runtimeHost(filesDir)
        if (!runtime.mkdirs() && !runtime.isDirectory) return false
        return writeVersionMarker(filesDir)
    }

    private fun createLayoutDirs(workspace: File): Boolean {
        if (!workspace.mkdirs() && !workspace.isDirectory) return false
        return listOf(
            "eta/data",
            "eta/manifests",
            "eta/staging",
            "eta/tmp",
            "eta/logs",
            "eta/tools",
        ).all { relative ->
            val directory = File(workspace, relative)
            directory.mkdirs() || directory.isDirectory
        }
    }

    private fun writeVersionMarker(filesDir: File): Boolean = try {
        val target = EtaLayout.versionFile(filesDir)
        val temporary = File(filesDir, "${EtaLayout.VERSION_FILE_NAME}.tmp")
        temporary.writeText(EtaLayout.VERSION_V2)
        if (!temporary.renameTo(target)) {
            target.writeText(EtaLayout.VERSION_V2)
            temporary.delete()
        }
        true
    } catch (failure: Exception) {
        AndroidAgentLogger.warn("Eta layout marker write failed: ${failure.javaClass.simpleName}")
        false
    }

    private fun migrationScript(filesDir: File, uid: Int): String {
        val files = shellQuote(filesDir.absolutePath)
        val workspace = shellQuote(File(filesDir, "linux/workspace").absolutePath)
        val runtime = shellQuote(EtaLayout.runtimeHost(filesDir).absolutePath)
        val legacy = shellQuote(EtaLayout.LEGACY_ROOT_WORKSPACE_PATH)
        val privateWorkspace = shellQuote(TerminalPrivateStorage.workspace(filesDir).absolutePath)
        val privateLegacy = shellQuote(File(filesDir, "terminal/workspace").absolutePath)
        return """
            files=$files
            workspace=$workspace
            runtime=$runtime
            legacy=$legacy
            private_workspace=$privateWorkspace
            private_legacy=$privateLegacy
            in_use=0
            for p in /proc/[0-9]*; do
              [ -r "${'$'}p/environ" ] || continue
              if tr '\0' '\n' < "${'$'}p/environ" 2>/dev/null | grep -E '^ETA_PROCESS_OWNER=|^ETA_(DSH|OPENCODE|MAGPIE)_' >/dev/null 2>&1; then
                in_use=1
                break
              fi
            done
            if [ "${'$'}in_use" = 0 ]; then
              for p in /proc/[0-9]*; do
                cwd=${'$'}(readlink "${'$'}p/cwd" 2>/dev/null) || continue
                case "${'$'}cwd" in
                  /data/local/tmp/eta|/data/local/tmp/eta/*) in_use=1; break;;
                esac
              done
            fi
            if [ "${'$'}in_use" = 1 ]; then
              echo ETA_MIGRATION=IN_USE
              exit 0
            fi
            has_legacy=0
            [ -d "${'$'}legacy" ] && has_legacy=1
            [ -d "${'$'}private_workspace" ] && has_legacy=1
            [ -d "${'$'}private_legacy" ] && has_legacy=1
            [ -d "${'$'}files/terminal" ] && has_legacy=1
            [ -d "${'$'}files/terminal-user" ] && has_legacy=1
            if [ "${'$'}has_legacy" = 0 ]; then
              echo ETA_MIGRATION=FRESH
              exit 0
            fi
            if [ -e "${'$'}legacy/eta" ] || [ -e "${'$'}private_workspace/eta" ] || [ -e "${'$'}private_legacy/eta" ]; then
              echo ETA_MIGRATION=CONFLICT_ETA
              exit 1
            fi
            mkdir -p "${'$'}workspace" "${'$'}runtime" "${'$'}workspace/eta/data" "${'$'}workspace/eta/manifests" "${'$'}workspace/eta/staging" "${'$'}workspace/eta/tmp" "${'$'}workspace/eta/logs" "${'$'}workspace/eta/tools" || {
              echo ETA_MIGRATION=FAILED_MKDIR
              exit 1
            }
            copy_tree() {
              eta_src=${'$'}1
              eta_dst=${'$'}2
              [ -d "${'$'}eta_src" ] || return 0
              for entry in "${'$'}eta_src"/* "${'$'}eta_src"/.[!.]* "${'$'}eta_src"/..?*; do
                [ -e "${'$'}entry" ] || [ -L "${'$'}entry" ] || continue
                eta_name=${'$'}(basename "${'$'}entry")
                case "${'$'}eta_name" in
                  .busybox|daemon|.eta-cookies|mounts|eta) continue;;
                esac
                cp -a "${'$'}entry" "${'$'}eta_dst/" || return 1
              done
            }
            copy_missing() {
              eta_src=${'$'}1
              eta_dst=${'$'}2
              [ -d "${'$'}eta_src" ] || return 0
              for entry in "${'$'}eta_src"/* "${'$'}eta_src"/.[!.]* "${'$'}eta_src"/..?*; do
                [ -e "${'$'}entry" ] || [ -L "${'$'}entry" ] || continue
                eta_name=${'$'}(basename "${'$'}entry")
                case "${'$'}eta_name" in
                  .busybox|daemon|.eta-cookies|mounts|eta) continue;;
                esac
                if [ ! -e "${'$'}eta_dst/${'$'}eta_name" ] && [ ! -L "${'$'}eta_dst/${'$'}eta_name" ]; then
                  cp -a "${'$'}entry" "${'$'}eta_dst/" || return 1
                fi
              done
            }
            if [ -d "${'$'}legacy" ]; then
              copy_tree "${'$'}legacy" "${'$'}workspace" || {
                echo ETA_MIGRATION=FAILED_COPY_LEGACY
                exit 1
              }
            elif [ -d "${'$'}private_workspace" ]; then
              copy_tree "${'$'}private_workspace" "${'$'}workspace" || {
                echo ETA_MIGRATION=FAILED_COPY_PRIVATE
                exit 1
              }
            elif [ -d "${'$'}private_legacy" ]; then
              copy_tree "${'$'}private_legacy" "${'$'}workspace" || {
                echo ETA_MIGRATION=FAILED_COPY_PRIVATE_LEGACY
                exit 1
              }
            fi
            if [ -d "${'$'}legacy" ] && [ -d "${'$'}private_workspace" ] && [ "${'$'}private_workspace" != "${'$'}legacy" ]; then
              copy_missing "${'$'}private_workspace" "${'$'}workspace" || {
                echo ETA_MIGRATION=FAILED_MERGE_PRIVATE
                exit 1
              }
            fi
            if [ -d "${'$'}legacy/.busybox" ]; then
              cp -a "${'$'}legacy/.busybox" "${'$'}runtime/" || {
                echo ETA_MIGRATION=FAILED_RUNTIME_BUSYBOX
                exit 1
              }
            fi
            if [ -d "${'$'}legacy/daemon" ]; then
              cp -a "${'$'}legacy/daemon" "${'$'}runtime/" || {
                echo ETA_MIGRATION=FAILED_RUNTIME_DAEMON
                exit 1
              }
            fi
            chown -R $uid:$uid "${'$'}workspace" "${'$'}runtime" 2>/dev/null || true
            echo ETA_MIGRATION=COPIED
        """.trimIndent()
    }
}
