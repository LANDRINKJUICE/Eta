package io.github.mangi.eta.agent.terminal.linux

/**
 * Opencode 面板的纯文本协议：启动日志、pairing 请求与入口地址。
 *
 * 单独抽出来是为了能写单测：这几处一旦错位，现象只是「面板打不开」或「又要输密码」，
 * 真机上很难看出到底错在哪一行。
 */
internal object OpenCodeProtocol {

    /** `opencode serve` 启动成功后的地址行；`--port 0` 由内核分配随机端口。 */
    private val WEB_URL = Regex("""server listening on (http://127\.0\.0\.1:\d+)""")

    /** 未注入密码时的随机面板密码行。 */
    private val PASSWORD = Regex("""server password (\S+)""")

    /** `POST /api/pair` 的响应体；只取 code，其余字段（expires_in）不用。 */
    private val PAIR_CODE = Regex("\"code\"\\s*:\\s*\"([^\"]+)\"")

    const val PAIR_API_PATH = "/api/pair"
    const val PAIR_ENTRY_PATH = "/auth/connect/"

    /** 取日志里最后一处面板地址：多实例并存时以最新启动的那个为准。 */
    fun panelUrl(log: String): String? =
        WEB_URL.findAll(log).lastOrNull()?.groupValues?.get(1)

    /**
     * 取日志里最后一处面板密码。
     *
     * Eta 正常路径不用它——密码由 Eta 注入 `OPENCODE_SERVER_PASSWORD`，注入后不会再打印。
     * 保留是因为它是公开日志格式的一部分：用户在终端里自己起 `opencode serve` 时，
     * 密码确实只出现在日志里。
     */
    fun panelPassword(log: String): String? =
        PASSWORD.findAll(log).lastOrNull()?.groupValues?.get(1)

    /** 从 pairing 响应体里取 code。 */
    fun pairCode(body: String): String? =
        PAIR_CODE.find(body)?.groupValues?.get(1)

    /** `POST /api/pair` 的完整地址。 */
    fun pairRequestUrl(panelUrl: String): String =
        panelUrl.trimEnd('/') + PAIR_API_PATH

    /** 交给浏览器的一次性入口；code 单次有效、5 分钟过期。 */
    fun pairingEntry(panelUrl: String, code: String): String =
        panelUrl.trimEnd('/') + PAIR_ENTRY_PATH + code
}
