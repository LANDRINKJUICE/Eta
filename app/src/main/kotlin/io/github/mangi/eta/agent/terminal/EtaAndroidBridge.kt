package io.github.mangi.eta.agent.terminal

import java.io.File

/**
 * Linux 里的 `android` 命令桥：chroot 进 `/proc/1/root`（Android 的根）用它自己的 `/system/bin/sh`，
 * 这样 Linux 侧的 agent（dsh / opencode 等）也能直接 `pm` / `am` / `input` / `dumpsys`。
 *
 * 每个发行版的工具根 `/opt/eta/bin` 各放一份，Linux 的 PATH 里本来就有这个目录。
 */
internal object EtaAndroidBridge {
    const val FILE_NAME = "android"

    private val script: String = """
        #!/bin/sh
        # android —— 在 Linux 环境里直接跑 Android 侧命令（仅 chroot + root 后端可用）
        #   android pm list packages
        #   android am start -n com.android.settings/.Settings
        #   android "pm list packages | head -3"
        # 原理：/proc/1/root 是 Android 的根（init），chroot 进去用它的 /system/bin/sh。
        set -e
        if [ "${'$'}#" -eq 0 ]; then
          echo "usage: android <command...>" >&2
          exit 2
        fi
        if [ ! -x /proc/1/root/system/bin/sh ]; then
          echo "android: /proc/1/root/system 不可用（需要 chroot + root 后端）" >&2
          exit 1
        fi
        exec chroot /proc/1/root /system/bin/sh -c 'PATH=/system/bin:/system/xbin:/vendor/bin:/product/bin:${'$'}PATH; export PATH; if [ "${'$'}#" -eq 1 ]; then exec /system/bin/sh -c "${'$'}1"; fi; exec "${'$'}@"' android "${'$'}@"
    """.trimIndent() + "\n"

    fun ensure(filesDir: File): Boolean = LinuxDistribution.entries.all { distribution ->
        val bin = File(EtaLayout.toolsHost(filesDir, distribution), "bin")
        if (!bin.isDirectory && !bin.mkdirs() && !bin.isDirectory) return@all false
        val file = File(bin, FILE_NAME)
        val current = runCatching { file.readText() }.getOrNull()
        if (current == script && file.canExecute()) {
            true
        } else {
            runCatching {
                file.writeText(script)
                file.setExecutable(true, false)
            }.getOrDefault(false)
        }
    }
}
