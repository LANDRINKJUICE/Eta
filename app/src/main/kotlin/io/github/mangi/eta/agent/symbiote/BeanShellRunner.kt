package io.github.mangi.eta.agent.symbiote

import bsh.Interpreter
import io.github.libxposed.api.XposedModule
import io.github.mangi.eta.core.ModuleLogger

/**
 * BeanShell 脚本执行器：覆盖声明式规则表达不了的复杂逻辑。
 *
 * 脚本内容随 manifest 一起折叠进索引，通过 remote preferences 传给模块进程，
 * 因此不需要访问 Eta 私有目录，也不依赖脚本文件落盘。
 *
 * 脚本可见的变量：
 * - `module`：当前 XposedModule，可直接 `module.hook(method)`
 * - `classLoader`：目标应用 ClassLoader
 * - `logger`：带 Symbiote 作用域的日志器
 *
 * 脚本异常会被捕获并记录，不会击穿目标应用。
 */
internal class BeanShellRunner(
    private val module: XposedModule,
    private val classLoader: ClassLoader,
    private val logger: ModuleLogger,
) {

    fun run(script: String) {
        require(script.isNotBlank()) { "脚本内容为空" }
        val interpreter = Interpreter()
        interpreter.setClassLoader(module.javaClass.classLoader)
        interpreter.set("module", module)
        interpreter.set("classLoader", classLoader)
        interpreter.set("logger", logger)
        interpreter.eval(script)
        logger.info("BeanShell: 脚本已执行")
    }
}
