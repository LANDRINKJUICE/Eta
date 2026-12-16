package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.shellQuote

/**
 * 旧版 Eta 装进 dsh 的「面板入口插件」清理器。
 *
 * 那个插件把回环请求直接认成 owner，绕开了 dsh 自带 token 鉴权。现在统一走
 * dsh 官方机制（启动日志里的 `?token=` 链接换 Cookie），所以把它移除。
 *
 * 只在发现残留时执行，幂等；输出含 [REMOVED_MARK] 表示这次确实动过，
 * 需要重启 dsh 才会丢掉已经加载在内存里的旧插件。
 */
internal object DshPanelPlugin {

    /** 插件包名。 */
    const val ID = "dsh-eta-panel"

    /** 输出里出现它表示这次确实清掉了东西，需要重启 dsh 生效。 */
    const val REMOVED_MARK = "ETA_DSH_PLUGIN_REMOVED"

    private const val PROFILES_DIR = "/root/.dsh/profiles"
    private const val PLUGIN_DIR = "$PROFILES_DIR/node_modules/$ID"
    private const val PROFILE_MANIFEST = "$PROFILES_DIR/web/package.json"
    private const val GLOBAL_PLUGIN_DIR = "/usr/local/lib/node_modules/$ID"

    /** 是否存在旧插件（目录或清单登记任意一处）。 */
    fun presenceScript(): String = buildString {
        append("if [ -e ").append(shellQuote(PLUGIN_DIR))
        append(" ] || [ -e ").append(shellQuote(GLOBAL_PLUGIN_DIR))
        append(" ] || grep -q ").append(shellQuote(ID))
        append(' ').append(shellQuote(PROFILE_MANIFEST)).append(" 2>/dev/null; then echo PRESENT; fi\n")
    }

    /**
     * 删插件目录，并从 profile 清单里摘掉依赖与 bundle 登记。
     *
     * 与安装时代一样，全部在 Linux 环境里以 root 执行：`/root` 是 700，App 进程进不去。
     */
    fun removeScript(): String = buildString {
        append("set -e\n")
        append("rm -rf ").append(shellQuote(PLUGIN_DIR)).append(' ').append(shellQuote(GLOBAL_PLUGIN_DIR)).append('\n')
        append("if [ -f ").append(shellQuote(PROFILE_MANIFEST)).append(" ]; then\n")
        append("  node -e ").append(shellQuote(UNREGISTER_SCRIPT)).append('\n')
        append("fi\n")
        append("echo ").append(REMOVED_MARK).append('\n')
    }

    /**
     * 从 profile 的 package.json 摘掉插件：
     * `dependencies` 决定「算不算已安装」，`dsh.profile.bundles` 决定「会不会被加载」，两处都要删。
     */
    private val UNREGISTER_SCRIPT: String =
        """const fs=require("fs");""" +
            """const p=""" + '"' + PROFILE_MANIFEST + '"' + """;""" +
            """const id=""" + '"' + ID + '"' + """;""" +
            """let m;try{m=JSON.parse(fs.readFileSync(p,"utf8"))}catch(e){process.exit(0)}""" +
            """let changed=false;""" +
            """if(m.dependencies&&m.dependencies[id]){delete m.dependencies[id];changed=true}""" +
            """const b=m.dsh&&m.dsh.profile&&m.dsh.profile.bundles;""" +
            """if(Array.isArray(b)){const i=b.indexOf(id);if(i>=0){b.splice(i,1);changed=true}}""" +
            """if(changed)fs.writeFileSync(p,JSON.stringify(m,null,2)+"\n");"""
}
