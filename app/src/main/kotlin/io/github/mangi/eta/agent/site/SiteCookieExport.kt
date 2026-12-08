package io.github.mangi.eta.agent.site

import android.content.Context
import io.github.mangi.eta.agent.terminal.linux.LinuxEnvironmentPaths
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import java.io.File

/**
 * 把已登录站点的 cookie 写成 curl 能直接用的 Netscape 文件。
 *
 * 终端里的 curl/Python 与 WebView 是两个世界，拿不到浏览器的登录态；这里把同一份 cookie
 * 落到 Linux 环境的 `/root/.eta/cookies/<站点>.txt`，`curl -b 该文件` 就等于带着登录态。
 * 没装 Linux 环境、或没有已登录站点时什么都不写，也不创建空目录。
 */
internal object SiteCookieExport {
    /** Linux 环境里的落点，终端命令直接引用这个路径。 */
    const val DIRECTORY = "/root/.eta/cookies"

    fun export(context: Context, sessions: SiteSessions): List<File> {
        val cookies = sessions.netscapeCookies()
        if (cookies.isEmpty()) return emptyList()
        val distribution = runCatching { LinuxEnvironmentSettingsRepository.current(context) }.getOrNull()
            ?: return emptyList()
        val rootfs = runCatching { LinuxEnvironmentPaths.rootfsDir(context, distribution) }.getOrNull()
            ?: return emptyList()
        if (!LinuxEnvironmentPaths.rootfsReady(rootfs.absolutePath)) return emptyList()

        val target = File(rootfs, DIRECTORY.trimStart('/'))
        return cookies.mapNotNull { (siteId, lines) ->
            runCatching {
                target.mkdirs()
                File(target, "$siteId.txt").apply {
                    writeText(
                        buildString {
                            appendLine("# Netscape HTTP Cookie File")
                            lines.forEach { appendLine(it) }
                        },
                    )
                }
            }.getOrNull()
        }
    }
}