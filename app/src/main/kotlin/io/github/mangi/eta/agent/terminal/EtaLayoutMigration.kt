package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 一次性工作区布局迁移：把 legacy 工作区和运行时收进 v2 布局。
 *
 * 工具程序/数据迁移在后续阶段完成，本阶段不移动 rootfs 内工具。
 * 只在没有 Eta Shell/工具进程占用旧工作区时执行；失败或占用时不写版本标记，
 * 旧布局保持可用，dsh/opencode/magpie 仍能按 legacy 路径启动。
 */
internal object EtaLayoutMigration {
    private const val MIGRATION_TIMEOUT_MILLIS = 120_000L
    private const val RESULT_PREFIX = "ETA_MIGRATION="

    private val mutex = Mutex()

    @Volatile
    private var fallbackThisProcess = false

    suspend fun ensure(context: Context): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val filesDir = appContext.filesDir
        if (EtaLayout.mode(filesDir) == EtaLayoutMode.V2) return@withContext true
        if (fallbackThisProcess) return@withContext false
        if (!RootAccess.isGranted) {
            AndroidAgentLogger.warn("Eta layout migration skipped: root unavailable")
            return@withContext false
        }
        mutex.withLock {
            if (EtaLayout.mode(filesDir) == EtaLayoutMode.V2) return@withLock true
            migrateLocked(appContext)
        }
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

    /**
     * 新布局启动失败时回到 legacy：只删除版本标记，不删除 v2 目录和旧布局，
     * 下一次进程启动仍可重试；本次进程内不再自动迁移，避免反复卡住 dsh/magpie。
     */
    fun fallbackToLegacy(context: Context, reason: String): Boolean {
        val filesDir = context.applicationContext.filesDir
        fallbackThisProcess = true
        val marker = EtaLayout.versionFile(filesDir)
        val removed = !marker.exists() || marker.delete()
        writeMigrationLog(filesDir, -1, "FALLBACK:$reason", "", "")
        AndroidAgentLogger.warn("Eta layout fallback to legacy: reason=$reason markerRemoved=$removed")
        return removed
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
