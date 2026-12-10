package io.github.mangi.eta.core

import android.util.Log

internal interface AgentLogger {
    /**
     * 记录仅用于开发期诊断的信息。
     *
     * supplier 只能构造诊断文本，不能承担程序正确性依赖的副作用；Release 构建会删除整次调用。
     */
    fun debug(message: () -> String)

    fun info(message: String)
    fun warn(message: String)
    fun error(message: String, throwable: Throwable? = null)
}

internal object AndroidAgentLogger : AgentLogger {
    private val logThrottle = LogThrottle()

    // JVM 单测里 android.util.Log 是抛异常的 stub；日志失败不能让业务逻辑失败。
    private fun log(level: String, write: () -> Unit) {
        runCatching(write).getOrElse {
            if (System.getProperty("eta.unit.test") != null) {
                println("Eta/$level: ${it.message?.take(160)}")
            }
        }
    }

    override fun debug(message: () -> String) {
        log("D") { Log.d(ModuleConfig.TAG, message()) }
    }

    override fun info(message: String) {
        log("I") { Log.i(ModuleConfig.TAG, message) }
    }

    override fun warn(message: String) {
        log("W") { Log.w(ModuleConfig.TAG, message) }
    }

    fun warnThrottled(
        key: String,
        windowMs: Long = ModuleConfig.HOT_PATH_LOG_WINDOW_MS,
        message: () -> String
    ) {
        // 节流器用 SystemClock，JVM 单测里是抛异常的 stub；日志链路整体不能影响业务。
        runCatching {
            if (logThrottle.shouldLog("warn:$key", windowMs)) warn(message())
        }
    }

    override fun error(message: String, throwable: Throwable?) {
        log("E") {
            if (throwable == null) {
                Log.e(ModuleConfig.TAG, message)
            } else {
                Log.e(ModuleConfig.TAG, message, throwable)
            }
        }
    }

    fun errorThrottled(
        key: String,
        throwable: Throwable? = null,
        windowMs: Long = ModuleConfig.HOT_PATH_LOG_WINDOW_MS,
        message: () -> String
    ) {
        runCatching {
            if (logThrottle.shouldLog("error:$key", windowMs)) error(message(), throwable)
        }
    }
}
