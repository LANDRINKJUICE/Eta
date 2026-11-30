package io.github.mangi.eta.agent.terminal.linux

import io.github.mangi.eta.agent.terminal.shellQuote

/**
 * dsh 面板入口插件：让从 Eta 菜单跳转过来的本地面板请求免 token 直接进入。
 *
 * 插件不是 npm 包，由 Eta 直接写进 dsh 的 profile（`/root/.dsh`），
 * 不改 dsh 安装目录里的任何文件，所以 dsh 升级不会把它冲掉。
 *
 * 装两件事，缺一不可：
 *   - 文件本体放 `profiles/node_modules/dsh-eta-panel`；
 *   - 在 `profiles/web/package.json` 里登记：`dependencies` 决定插件列表算不算「已安装」，
 *     `dsh.profile.bundles` 决定插件层会不会被加载。
 *
 * profile 由 dsh 首次启动生成，这里在它不存在时先调 `dsh --profile web --dump-config`
 * 让 dsh 用自己的模板建出来，这样安装阶段就能把插件装好，首次打开面板时一次启动即可。
 */
internal object DshPanelPlugin {

    /** 插件包名；同时是 bundle 名和依赖名。 */
    const val ID = "dsh-eta-panel"

    /** 安装脚本在首次把插件挂进 bundle 列表时打印它，调用方据此决定是否需要重启 dsh。 */
    const val NEW_LAYER_MARK = "ETA_DSH_PLUGIN_ADDED"

    private const val PROFILES_DIR = "/root/.dsh/profiles"
    private const val PLUGIN_DIR = "$PROFILES_DIR/node_modules/$ID"
    private const val PROFILE_MANIFEST = "$PROFILES_DIR/web/package.json"
    private const val DSH_BIN = "/usr/local/bin/dsh"

    /**
     * 生成装插件用的 shell 脚本，在 Linux 环境里以 root 执行。
     *
     * 幂等：每次都重写插件文件（升级跟着更新），登记是「没有才加」。
     * 输出含 [NEW_LAYER_MARK] 表示这次才第一次挂进 bundle 列表，dsh 要重启一次才会加载它。
     */
    fun installScript(): String = buildString {
        append("set -e\n")
        // 早前版本把插件写进过 dsh 安装目录，而 bundle 解析是「安装目录优先」，
        // 那份残留会盖掉 profile 里的新版本，先清掉。
        append("rm -rf ").append(shellQuote("/usr/local/lib/node_modules/$ID")).append('\n')
        // profile 还没生成时，用 dsh 自己的模板建出来，安装阶段才能顺手把插件装好。
        append("if [ ! -f ").append(shellQuote(PROFILE_MANIFEST)).append(" ] && [ -x ").append(shellQuote(DSH_BIN)).append(" ]; then\n")
        append("  DSH_HOME=/root/.dsh ")
            .append(shellQuote(DSH_BIN)).append(" --profile web --dump-config >/dev/null 2>&1 || true\n")
        append("fi\n")
        append("mkdir -p ").append(shellQuote("$PLUGIN_DIR/lib")).append('\n')
        append("mkdir -p ").append(shellQuote("$PLUGIN_DIR/locale")).append('\n')
        append("printf '%s' ").append(shellQuote(PACKAGE_JSON))
            .append(" > ").append(shellQuote("$PLUGIN_DIR/package.json")).append('\n')
        append("printf '%s' ").append(shellQuote(INDEX_JS))
            .append(" > ").append(shellQuote("$PLUGIN_DIR/lib/index.js")).append('\n')
        append("printf '%s' ").append(shellQuote(PATCH))
            .append(" > ").append(shellQuote("$PLUGIN_DIR/cordis.patch.yml")).append('\n')
        append("printf '%s' ").append(shellQuote(LOCALE_ZH))
            .append(" > ").append(shellQuote("$PLUGIN_DIR/locale/zh.json")).append('\n')
        append("printf '%s' ").append(shellQuote(LOCALE_EN))
            .append(" > ").append(shellQuote("$PLUGIN_DIR/locale/en.json")).append('\n')
        // profile 仍不存在说明 dsh 没装好，交给运行期再补，不让脚本在这里失败。
        append("if [ -f ").append(shellQuote(PROFILE_MANIFEST)).append(" ]; then\n")
        append("  node -e ").append(shellQuote(REGISTER_SCRIPT)).append('\n')
        append("fi\n")
    }

    /**
     * 插件清单，按官方 bundle 的字段写全。
     *
     * `dsh.bundle.patch` 让它成为可加载的 bundle 层；`exports` 里的 locale 通配
     * 让 dsh 能读到标题和描述（插件列表按 locale 的 meta 显示，缺了只能显示包名）。
     * 注意：KDoc 里不要写出「斜杠 + 星号」，Kotlin 块注释可嵌套，会提前闭合注释。
     */
    private val PACKAGE_JSON = """
{
  "name": "$ID",
  "version": "1.0.1",
  "description": "Let loopback panel requests opened from an external host app pass dsh authentication and the cross-site fence.",
  "type": "module",
  "main": "lib/index.js",
  "exports": {
    ".": "./lib/index.js",
    "./package.json": "./package.json",
    "./locale/*.json": "./locale/*.json"
  },
  "files": ["lib", "locale", "cordis.patch.yml"],
  "license": "MIT",
  "dsh": { "bundle": { "patch": "./cordis.patch.yml" } }
}
    """.trimIndent()

    /** 插件列表里显示的中文标题与描述；结构与官方 bundle 的 locale/zh.json 一致。 */
    private val LOCALE_ZH = """
{
  "meta": {
    "title": "Eta 面板入口",
    "description": "让从 Eta 菜单跳转过来的本地面板请求直接通过 dsh 的认证与跨站检查，无需手动粘贴 token。"
  }
}
    """.trimIndent()

    /** 英文回退；dsh 找不到当前语言时用它。 */
    private val LOCALE_EN = """
{
  "meta": {
    "title": "Eta Panel Entry",
    "description": "Let loopback panel requests opened from Eta pass dsh authentication and the cross-site fence without pasting a token."
  }
}
    """.trimIndent()

    private val PATCH = """
- insert:
    - id: eta-panel-access
      name: "$ID"
    """.trimIndent()

    private val REGISTER_SCRIPT =
        """const fs=require("fs");""" +
            """const p=""" + '"' + PROFILE_MANIFEST + '"' + """;""" +
            """const id=""" + '"' + ID + '"' + """;""" +
            """const d=JSON.parse(fs.readFileSync(p,"utf8"));""" +
            """d.dependencies=d.dependencies||{};""" +
            """if(d.dependencies[id]!=="link:../node_modules/"+id)d.dependencies[id]="link:../node_modules/"+id;""" +
            """const b=d.dsh.profile.bundles;""" +
            """if(!b.includes(id)){b.unshift(id);""" +
            """fs.writeFileSync(p,JSON.stringify(d,null,2)+"\n");""" +
            """console.log(""" + '"' + NEW_LAYER_MARK + '"' + """)}""" +
            """else fs.writeFileSync(p,JSON.stringify(d,null,2)+"\n")"""

    /**
     * 插件本体。
     *
     * 背景：dsh 的网页面板只认带一次性 token 的入口地址，访问 `/` 时用 token 换签名 cookie。
     * 从 Eta 用 Intent 打开浏览器时，顶层导航被标成 cross-site，dsh 的跨站栅栏直接 403；
     * 且 SameSite=Strict 的 cookie 不会被发送。所以每次都得手动粘贴带 token 的地址。
     *
     * 做法：dsh 的根页面在 `readRoot` 里调 `connection.authentication.authenticate()`，
     * 这是公开的凭证注册表。这里注册一个只认本机的认证器，把面板请求视为 owner。
     * 只依赖公开 service 与公开事件，dsh 升级不会失效。
     *
     * 判定依据（实测）：`authenticate()` 收到的是 WebServer 内部构造的对象，
     * 形如 `{ headers, method, url, signal }`，没有 socket，headers 里也没有 host。
     * 所以只能靠「没给 Host」+「给了必须是回环」来判断来源。
     */
    private val INDEX_JS = """
/**
 * Eta 本地面板入口插件。
 */

export const name = 'eta-panel-access'

/** 依赖的 dsh 服务；与内置认证插件同形。 */
export const inject = ['connection', 'connection.authentication']

/** 回环 Host 匹配；带不带端口都算。 */
const LOOPBACK_HOST = /^(127\.0\.0\.1|\[::1\]|localhost)(:\d+)?${'$'}/

/**
 * 该请求是否应当被视作本机已登录。
 *
 * @param headers 认证器收到的请求头；可能为空对象。
 * @returns 没有 Host（本机内部调用）或 Host 指向回环时为 true。
 */
function isLocalRequest(headers) {
  const host = headers?.host ?? headers?.Host
  if (host === undefined || host === '') return true
  return LOOPBACK_HOST.test(String(host))
}

export function apply(ctx) {
  // 凭证注册表：本机面板请求直接认作 owner。
  ctx['connection.authentication'].register({
    authenticate(request) {
      if (!isLocalRequest(request?.headers)) return undefined
      return ctx.connection.createPeer({ principal: { kind: 'owner' } })
    },
  })

  // 让本机请求能过 dsh 的跨站栅栏。
  ctx.inject(['webServer'], (webCtx) => {
    webCtx.on('webserver/request', async (request, response, next) => {
      if (!isLocalRequest(request.headers)) return next()
      if (request.headers['sec-fetch-site'] === 'cross-site') {
        request.headers['sec-fetch-site'] = 'none'
      }
      return next()
    })
  })
}
    """.trimIndent()
}
