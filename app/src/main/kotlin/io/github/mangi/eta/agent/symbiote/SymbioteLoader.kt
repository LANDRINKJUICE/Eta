package io.github.mangi.eta.agent.symbiote

import io.github.libxposed.api.XposedModule
import io.github.mangi.eta.core.ModuleLogger

/**
 * 按 manifest 声明的引擎加载并安装 Symbiote。
 *
 * 两类引擎共用同一份运行时元信息；失败只记录日志，不影响目标应用启动。
 */
internal object SymbioteLoader {

    fun load(
        module: XposedModule,
        logger: ModuleLogger,
        classLoader: ClassLoader,
        runtime: SymbioteRuntimeMeta,
    ) {
        when (runtime.engine) {
            SymbioteMeta.ENGINE_RULES -> {
                if (runtime.rules.isEmpty()) {
                    logger.warn("SymbioteLoader: ${runtime.id} 没有规则")
                    return
                }
                val installed = RuleEngine(module, classLoader, logger, runtime.id).apply(runtime.rules)
                logger.info(
                    "SymbioteLoader: ${runtime.id} rules 引擎, 安装 $installed/${runtime.rules.size}"
                )
            }

            SymbioteMeta.ENGINE_BEANSHELL -> {
                val script = runtime.script
                if (script.isNullOrBlank()) {
                    logger.warn("SymbioteLoader: ${runtime.id} 没有脚本内容")
                    return
                }
                runCatching {
                    BeanShellRunner(module, classLoader, logger).run(script)
                }.onFailure { throwable ->
                    logger.warn(
                        "SymbioteLoader: ${runtime.id} BeanShell 执行失败: " +
                            "${throwable.javaClass.simpleName}: ${throwable.message}"
                    )
                }
            }

            else -> logger.warn("SymbioteLoader: ${runtime.id} 未知引擎 ${runtime.engine}")
        }
    }
}
