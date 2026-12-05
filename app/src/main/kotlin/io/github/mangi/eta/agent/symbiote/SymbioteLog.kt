package io.github.mangi.eta.agent.symbiote

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Symbiote 操作日志。
 *
 * 模块进程（目标应用）不能写 Eta 私有目录，所以这里只记录主进程侧能看到的事件：
 * `app_operate` 指令结果、安装/删除、仓库刷新。插件加载细节仍然在 logcat。
 */
internal object SymbioteLog {
    private const val DIR = "symbiotes/logs"
    private const val FILE = "events.log"
    private const val MAX_LINES = 200
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun append(context: Context, message: String) {
        runCatching {
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val file = File(dir, FILE)
            val lines = if (file.isFile) file.readLines().takeLast(MAX_LINES - 1) else emptyList()
            file.writeText((lines + "${timeFormat.format(Date())} $message").joinToString("\n"))
        }
    }

    fun read(context: Context, limit: Int = 100): List<String> = runCatching {
        val file = File(File(context.filesDir, DIR), FILE)
        if (!file.isFile) emptyList() else file.readLines().takeLast(limit.coerceIn(1, MAX_LINES))
    }.getOrDefault(emptyList())
}
