package io.github.mangi.eta.agent.site

import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File

/**
 * 把已登录站点的 cookie 写成 curl 能直接用的 Netscape 文件。
 *
 * 落在宿主 home 的 `.eta/cookies`；Linux 内同一目录映射为 `/root/.eta/cookies`。
 * 写入由调用方提供（App 进程没有该目录写权限，走 root 通道），写失败只记日志，不假装成功。
 */
internal object SiteCookieExport {
    data class CookieFile(val siteId: String, val content: ByteArray)

    fun files(sessions: SiteSessions): List<CookieFile> =
        sessions.netscapeCookies().map { (siteId, lines) ->
            CookieFile(
                siteId = siteId,
                content = buildString {
                    appendLine("# Netscape HTTP Cookie File")
                    lines.forEach { appendLine(it) }
                }.toByteArray(),
            )
        }

    fun androidPath(siteId: String, directory: String): String = "$directory/$siteId.txt"

    /** 宿主侧 cookie 目录；Linux 内同一目录是 `/root/.eta/cookies`。 */
    fun androidDir(filesDir: File): String =
        File(EtaLayout.homeHost(filesDir), ".eta/cookies").absolutePath

    fun warnIfNothingWritten(attempted: Int, written: Int) {
        if (attempted == 0) return
        if (written == 0) {
            AndroidAgentLogger.warnThrottled("site_cookie_export_failed") {
                "站点 cookie 导出失败：$attempted 个站点都没写成功"
            }
        } else if (written < attempted) {
            AndroidAgentLogger.warnThrottled("site_cookie_export_partial") {
                "站点 cookie 只写了 $written/$attempted 个，剩下的失败"
            }
        }
    }
}
