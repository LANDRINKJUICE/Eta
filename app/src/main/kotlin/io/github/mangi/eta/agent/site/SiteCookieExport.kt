package io.github.mangi.eta.agent.site

import io.github.mangi.eta.agent.terminal.EtaLayout
import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * 把已登录站点的 cookie 写成 curl 能直接用的 Netscape 文件。
 *
 * 终端与 WebView 是两个世界，拿不到浏览器的登录态。同一份 cookie 落两处：
 * - `/data/local/tmp/eta/.eta-cookies/`：Android 侧物理文件（也方便 adb 看）；
 * - `<rootfs>/root/.eta/cookies/`：Linux 终端 HOME=/root 下的约定路径——终端里
 *   `curl -b /root/.eta/cookies/<站点>.txt` 直接可用。
 *
 * 注意 `/root` 指的是 **rootfs 内** 的 /root，不是 Android 的 /root；这是之前写错的地方。
 * 写入由调用方提供（App 进程没有该目录写权限，走 root 通道），写失败只记日志，不假装成功。
 */
internal object SiteCookieExport {
    const val ANDROID_DIR = EtaLayout.LEGACY_ANDROID_COOKIE_PATH

    /** 终端内的约定目录（供工具描述与提示引用）。 */
    const val LINUX_DIR = EtaLayout.LEGACY_LINUX_COOKIE_PATH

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

    fun androidPath(siteId: String): String = "$ANDROID_DIR/$siteId.txt"

    /** Linux 终端 `/root/.eta/cookies` 对应的宿主路径；rootfs 未知时返回 null。 */
    fun rootfsCookieDir(rootfsPath: String?): String? {
        if (rootfsPath.isNullOrBlank()) return null
        // LINUX_DIR 是终端内的绝对路径；宿主侧等于 rootfs + 同一串路径。
        return rootfsPath.trimEnd('/') + LINUX_DIR
    }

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
