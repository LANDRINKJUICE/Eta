package io.github.mangi.eta.agent.tool

import android.content.Context
import android.content.Intent
import io.github.mangi.eta.agent.symbiote.SymbioteClient
import io.github.mangi.eta.agent.symbiote.SymbioteLog
import org.json.JSONObject

/**
 * `app_operate` 工具：一个入口覆盖对目标应用的绝大多数操作。
 *
 * 设计原则：
 * 1. 只有应用生命周期相关动作（launch / stop / info）在主进程完成；
 * 2. 其余动作统一转发到目标进程内的 SymbioteBridge，避免跨进程重复实现；
 * 3. 任何失败都返回结构化错误，不抛出到 Agent 运行时。
 */
internal class AppOperateTool(
    private val context: Context,
) {

    fun execute(args: JSONObject): JSONObject {
        val packageName = args.optString("package").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 package")
        if (!PACKAGE_PATTERN.matches(packageName)) {
            return error("INVALID_ARGUMENT", "package 名不合法: $packageName")
        }
        val action = args.optString("action").takeIf { it.isNotBlank() }
            ?: return error("INVALID_ARGUMENT", "缺少 action")

        return when (action) {
            "launch" -> launch(packageName)
            "stop" -> stop(packageName)
            "info" -> info(packageName)
            "screenshot" -> error("NOT_SUPPORTED", "screenshot 暂未开放，请先使用 observe_screen")
            else -> forward(packageName, action, args)
        }
    }

    private fun forward(packageName: String, action: String, args: JSONObject): JSONObject {
        val client = SymbioteClient(packageName)
        val result = client.call(action, args)
        if (result.has("error")) {
            val error = result.getJSONObject("error")
            val alive = client.isAlive()
            error.put("package", packageName)
            error.put("action", action)
            error.put("bridge_alive", alive)
            if (!alive) {
                error.put("hint", "目标应用未运行或 Symbiote 通道未就绪，先调用 app_operate(action=launch)")
            }
            SymbioteLog.append(
                context,
                "$action $packageName 失败: ${error.optString("code")}",
            )
        } else {
            SymbioteLog.append(context, "$action $packageName 成功")
        }
        return result
    }

    private fun launch(packageName: String): JSONObject = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return error("NOT_FOUND", "应用未安装或没有启动入口: $packageName")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        JSONObject().put("ok", true).put("package", packageName)
    }.getOrElse { throwable ->
        error("LAUNCH_FAILED", throwable.message ?: "启动失败")
    }

    private fun stop(packageName: String): JSONObject = runCatching {
        val process = Runtime.getRuntime()
            .exec(arrayOf("su", "-c", "am force-stop $packageName"))
        val finished = process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            return error("STOP_TIMEOUT", "am force-stop 超时")
        }
        val exit = process.exitValue()
        if (exit != 0) {
            return error("STOP_FAILED", "am force-stop 退出码 $exit")
        }
        JSONObject().put("ok", true).put("package", packageName)
    }.getOrElse { throwable ->
        error("STOP_FAILED", throwable.message ?: "停止失败")
    }

    private fun info(packageName: String): JSONObject = runCatching {
        val packageInfo = context.packageManager.getPackageInfo(packageName, 0)
        JSONObject()
            .put("package", packageName)
            .put("version", packageInfo.versionName.orEmpty())
            .put("uid", packageInfo.applicationInfo?.uid ?: -1)
            .put("label", packageInfo.applicationInfo?.loadLabel(context.packageManager)?.toString().orEmpty())
            .put("bridge_ready", SymbioteClient(packageName).isAlive())
    }.getOrElse { throwable ->
        error("INFO_FAILED", throwable.message ?: "读取应用信息失败")
    }

    private fun error(code: String, message: String): JSONObject =
        JSONObject().put("error", JSONObject().put("code", code).put("message", message))

    companion object {
        private val PACKAGE_PATTERN = Regex("[a-zA-Z0-9._]+")
    }
}
