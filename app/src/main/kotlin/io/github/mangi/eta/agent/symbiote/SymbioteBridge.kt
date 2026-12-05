package io.github.mangi.eta.agent.symbiote

import android.net.LocalServerSocket
import android.net.LocalSocket
import io.github.mangi.eta.core.ModuleLogger
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * 目标应用进程内的指令通道。
 *
 * 使用抽象命名空间 Unix socket（`\0eta_symbiote_<package>`），
 * 不落盘、不占文件权限，Eta 主进程通过 [SymbioteClient] 连接。
 *
 * 每个连接单独一个线程；具体 View 操作由 [SymbioteEngine] 投递到主线程。
 */
internal class SymbioteBridge(
    private val packageName: String,
    private val engine: SymbioteEngine,
    private val logger: ModuleLogger,
) {
    fun start(): Boolean {
        val name = socketName(packageName)
        val created = runCatching { LocalServerSocket("\u0000$name") }.getOrElse { throwable ->
            logger.warn(
                "SymbioteBridge: 创建 socket 失败, socket=$name, " +
                    "error=${throwable.javaClass.simpleName}: ${throwable.message}"
            )
            return false
        }
        logger.info("SymbioteBridge: 已监听 socket=$name")
        thread(name = "eta-symbiote-$packageName", isDaemon = true) {
            logger.info("SymbioteBridge: accept 线程已启动, socket=$name")
            try {
                while (true) {
                    val client = try {
                        created.accept()
                    } catch (throwable: Throwable) {
                        logger.warn(
                            "SymbioteBridge: accept 失败, socket=$name, " +
                                "error=${throwable.javaClass.simpleName}: ${throwable.message}"
                        )
                        break
                    }
                    thread(name = "eta-symbiote-client", isDaemon = true) { handle(client) }
                }
            } finally {
                logger.warn("SymbioteBridge: accept 线程退出, socket=$name")
                runCatching { created.close() }
            }
        }
        return true
    }

    private fun handle(client: LocalSocket) {
        client.use { socket ->
            runCatching { socket.soTimeout = SOCKET_TIMEOUT_MS }
            val reader = runCatching { socket.inputStream.bufferedReader() }.getOrNull() ?: return
            val writer = runCatching { socket.outputStream.bufferedWriter() }.getOrNull() ?: return
            while (true) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                val request = runCatching { JSONObject(line) }.getOrNull() ?: continue
                val response = dispatch(request)
                val written = runCatching {
                    writer.write(response.toString())
                    writer.newLine()
                    writer.flush()
                }
                if (written.isFailure) break
            }
        }
    }

    private fun dispatch(request: JSONObject): JSONObject {
        val id = request.optInt("id", 0)
        val method = request.optString("method")
        val params = request.optJSONObject("params") ?: JSONObject()
        val result = runCatching { route(method, params) }.getOrElse { throwable ->
            logger.warn("Symbiote 指令失败: $method, ${throwable.message}")
            bridgeError(throwable)
        }
        return JSONObject().put("id", id).put("result", result)
    }

    private fun route(method: String, params: JSONObject): JSONObject = when (method) {
        "dump" -> engine.dump(
            filter = params.optString("filter").takeIf { it.isNotBlank() },
        )

        "find" -> engine.find(params)
        "tap" -> engine.tap(params)
        "long_press" -> engine.longPress(params)
        "input" -> engine.input(
            target = params,
            value = params.optString("value"),
            submit = params.optBoolean("submit", false),
        )

        "scroll" -> engine.scroll(
            direction = params.optString("direction", "down"),
            amount = params.optInt("amount", DEFAULT_SCROLL_AMOUNT),
        )

        "key" -> engine.key(params.optString("key"))
        "invoke" -> engine.invoke(
            className = params.optString("class"),
            methodName = params.optString("method"),
            args = params.optJSONArray("args"),
            instance = null,
        )

        "read" -> engine.read(params.optString("path"))
        "query_db" -> engine.queryDb(
            db = params.optString("db"),
            sql = params.optString("sql"),
            limit = params.optInt("limit", DEFAULT_QUERY_LIMIT),
        )

        else -> unknownMethod(method)
    }

    private fun unknownMethod(method: String): JSONObject =
        JSONObject().put(
            "error",
            JSONObject().put("code", "UNKNOWN_METHOD").put("message", method),
        )

    private fun bridgeError(throwable: Throwable): JSONObject =
        JSONObject().put(
            "error",
            JSONObject().put("code", "BRIDGE_ERROR").put("message", throwable.message.orEmpty()),
        )

    companion object {
        private const val SOCKET_TIMEOUT_MS = 10_000
        private const val DEFAULT_SCROLL_AMOUNT = 800
        private const val DEFAULT_QUERY_LIMIT = 100

        fun socketName(packageName: String): String = "eta_symbiote_$packageName"
    }
}
