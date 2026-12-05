package io.github.mangi.eta.agent.symbiote

import android.net.LocalSocket
import android.net.LocalSocketAddress
import org.json.JSONObject

/**
 * Eta 主进程侧的目标应用指令客户端。
 *
 * 每次调用建立一次短连接，请求-响应后立即关闭。
 * 连接失败统一返回 BRIDGE_UNAVAILABLE，由工具层决定是否降级到无障碍。
 */
internal class SymbioteClient(private val packageName: String) {

    fun call(method: String, params: JSONObject, timeoutMs: Int = DEFAULT_TIMEOUT_MS): JSONObject {
        val socket = LocalSocket()
        return try {
            socket.connect(
                LocalSocketAddress(
                    SymbioteBridge.socketName(packageName),
                    LocalSocketAddress.Namespace.ABSTRACT,
                ),
            )
            socket.soTimeout = timeoutMs
            val writer = socket.outputStream.bufferedWriter()
            val reader = socket.inputStream.bufferedReader()
            writer.write(
                JSONObject()
                    .put("id", 1)
                    .put("method", method)
                    .put("params", params)
                    .toString(),
            )
            writer.newLine()
            writer.flush()
            val line = reader.readLine() ?: return error("BRIDGE_ERROR", "目标进程无响应")
            JSONObject(line).optJSONObject("result") ?: error("BRIDGE_ERROR", "目标进程无结果")
        } catch (throwable: Throwable) {
            error(
                "BRIDGE_UNAVAILABLE",
                "package=$packageName, error=${throwable.javaClass.simpleName}: ${throwable.message ?: "连接失败"}"
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    fun isAlive(): Boolean {
        val socket = LocalSocket()
        return try {
            socket.connect(
                LocalSocketAddress(
                    SymbioteBridge.socketName(packageName),
                    LocalSocketAddress.Namespace.ABSTRACT,
                ),
            )
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("error", JSONObject().put("code", code).put("message", message))

    companion object {
        private const val DEFAULT_TIMEOUT_MS = 5_000
    }
}
