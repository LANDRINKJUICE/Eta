package io.github.mangi.eta.agent.symbiote

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.eta.core.ModuleLogger
import java.lang.reflect.Method

/**
 * 声明式规则引擎：把 manifest 里的 [HookRule] 直接翻译成 hook。
 *
 * 不依赖任何解释器；按方法返回类型做默认值转换，
 * 避免对 void / 基本类型方法返回 null 导致目标应用崩溃。
 */
internal class RuleEngine(
    private val module: XposedModule,
    private val classLoader: ClassLoader,
    private val logger: ModuleLogger,
    symbioteId: String,
) {
    // setId 只接受 [a-z0-9._-]，manifest 里的 id 可能带大写或特殊字符。
    private val safeSymbioteId: String = symbioteId
        .lowercase()
        .replace(Regex("[^a-z0-9._-]"), "_")
        .ifBlank { "symbiote" }

    fun apply(rules: List<HookRule>): Int {
        var installed = 0
        rules.forEachIndexed { index, rule ->
            runCatching { installRule(index, rule) }
                .onSuccess {
                    installed++
                }
                .onFailure { throwable ->
                    logger.warn(
                        "RuleEngine: 规则安装失败 #$index, " +
                            "class=${rule.className}, method=${rule.methodName}, " +
                            "error=${throwable.javaClass.simpleName}: ${throwable.message}"
                    )
                }
        }
        return installed
    }

    private fun installRule(index: Int, rule: HookRule) {
        val clazz = Class.forName(rule.className, false, classLoader)
        val method = findMethod(clazz, rule.methodName, rule.paramCount)
            ?: throw NoSuchMethodException(
                "class=${rule.className}, method=${rule.methodName}, paramCount=${rule.paramCount}"
            )
        val replacement = coerceReturn(method, rule.action, rule.value)
        module.hook(method)
            .setId("eta.symbiote.$safeSymbioteId.rule.$index")
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { _ -> replacement }
        logger.debug {
            "RuleEngine: 已安装 ${rule.className}.${rule.methodName} -> ${rule.action}"
        }
    }

    private fun findMethod(clazz: Class<*>, name: String, paramCount: Int): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            val candidates = current.declaredMethods.filter {
                it.name == name && (paramCount < 0 || it.parameterCount == paramCount)
            }
            if (candidates.size == 1) return candidates.first()
            if (candidates.size > 1) {
                throw IllegalArgumentException(
                    "class=${clazz.name}, method=$name 有 ${candidates.size} 个重载，请指定 paramCount"
                )
            }
            current = current.superclass
        }
        return null
    }

    private fun coerceReturn(method: Method, action: String, value: String?): Any? {
        val type = method.returnType
        return when (action) {
            HookRule.ACTION_RETURN_TRUE -> true
            HookRule.ACTION_RETURN_FALSE -> false
            HookRule.ACTION_RETURN_VALUE -> parseValue(type, value)
            HookRule.ACTION_RETURN_NULL, HookRule.ACTION_SKIP -> defaultValue(type)
            else -> defaultValue(type)
        }
    }

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        Void.TYPE -> null
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> null
    }

    private fun parseValue(type: Class<*>, value: String?): Any? {
        if (value == null) return defaultValue(type)
        return when (type) {
            java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> value.toBoolean()
            java.lang.Integer.TYPE, java.lang.Integer::class.java -> value.toIntOrNull() ?: 0
            java.lang.Long.TYPE, java.lang.Long::class.java -> value.toLongOrNull() ?: 0L
            java.lang.Float.TYPE, java.lang.Float::class.java -> value.toFloatOrNull() ?: 0f
            java.lang.Double.TYPE, java.lang.Double::class.java -> value.toDoubleOrNull() ?: 0.0
            String::class.java -> value
            else -> value
        }
    }
}
