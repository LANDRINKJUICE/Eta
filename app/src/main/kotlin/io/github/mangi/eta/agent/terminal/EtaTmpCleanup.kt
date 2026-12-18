package io.github.mangi.eta.agent.terminal

import android.content.Context
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.core.AndroidAgentLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 清掉 `/workspace/eta/tmp` 里超过 7 天的条目；跳过 socket，避免删到仍在监听的临时通信。 */
internal object EtaTmpCleanup {
    suspend fun cleanup(context: Context): Boolean = withContext(Dispatchers.IO) {
        val tmp = EtaLayout.tmpHost(context.applicationContext.filesDir)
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
}
