package io.github.mangi.eta.agent.site

import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * 把已登录站点的 cookie 写成 curl 能直接用的 Netscape 文件。
 *
 * 终端与 WebView 是两个世界，拿不到浏览器的登录态。这里把同一份 cookie 落到
 * `/data/local/tmp/eta/.eta-cookies/`（Linux 侧即 `/workspace/.eta-cookies/`），
 * 终端里 `curl -b /workspace/.eta-cookies/<站点>.txt` 就等于带着登录态。
 *
 * 写入由调用方提供（App 进程没有该目录的写权限，走 root 或终端通道），
 * 写失败只记日志，不假装成功。
 */
internal object SiteCookieExport {
    /** Android 侧落点；Linux 环境里同一份文件出现在 [LINUX_DIR]。 */
    const val ANDROID_DIR = "/data/local/tmp/eta/.eta-cookies"
    const val LINUX_DIR = "/workspace/.eta-cookies"

    fun export(
        sessions: SiteSessions,
        write: (path: String, content: ByteArray) -> Boolean,
    ): List<String> {
        val cookies = sessions.netscapeCookies()
        if (cookies.isEmpty()) return emptyList()
        return cookies.mapNotNull { (siteId, lines) ->
            val content = buildString {
                appendLine("# Netscape HTTP Cookie File")
                lines.forEach { appendLine(it) }
            }.toByteArray()
            val path = "$ANDROID_DIR/$siteId.txt"
            if (write(path, content)) path else null
        }.also { written ->
            if (written.isEmpty()) {
                AndroidAgentLogger.warnThrottled("site_cookie_export_failed") {
                    "站点 cookie 导出失败：${cookies.size} 个站点都没写成功"
                }
            }
        }
    }
}