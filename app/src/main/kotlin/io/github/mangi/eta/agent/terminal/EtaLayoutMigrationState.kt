package io.github.mangi.eta.agent.terminal

import java.io.File

/**
 * 布局迁移的当前状态：Linux 环境页据此显示"成没成、还差哪一步"，不必翻日志文件。
 *
 * 只读版本标记和迁移日志最后一条 marker —— 这两样都在 App 私有目录里，app uid 自己就能读，
 * 不需要 root，也不去扫 /proc（那需要 root，界面线程拿不到）。
 */
internal data class EtaLayoutMigrationState(
    val workspaceDone: Boolean,
    val toolDone: Boolean,
    val homeDone: Boolean,
    val lastResult: String,
) {
    val done: Boolean get() = workspaceDone && toolDone && homeDone

    /** 还差的那一步；全部完成时为 null。 */
    val pendingStep: EtaMigrationStep?
        get() = when {
            !workspaceDone -> EtaMigrationStep.WORKSPACE
            !toolDone -> EtaMigrationStep.TOOL_ROOT
            !homeDone -> EtaMigrationStep.HOME
            else -> null
        }
}

internal enum class EtaMigrationStep { WORKSPACE, TOOL_ROOT, HOME }

internal object EtaLayoutMigrationStateReader {
    private const val MIGRATION_LOG = "eta-layout-migration.log"

    fun read(filesDir: File): EtaLayoutMigrationState = EtaLayoutMigrationState(
        workspaceDone = EtaLayout.mode(filesDir) == EtaLayoutMode.V2,
        toolDone = EtaLayout.toolLayoutReady(filesDir),
        homeDone = EtaLayout.homeLayoutReady(filesDir),
        lastResult = lastResult(filesDir),
    )

    /** 迁移日志最后一条的 marker（如 `HOME:COPIED`、`TOOL:IN_USE`）；没有日志时为空串。 */
    fun lastResult(filesDir: File): String = runCatching {
        File(filesDir, MIGRATION_LOG).readLines()
            .lastOrNull { it.isNotBlank() }
            ?.split(' ')
            ?.firstOrNull { it.startsWith("marker=") }
            ?.substringAfter("marker=")
            .orEmpty()
    }.getOrDefault("")
}
