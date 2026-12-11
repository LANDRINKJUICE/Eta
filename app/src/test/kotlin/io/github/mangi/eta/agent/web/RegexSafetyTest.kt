package io.github.mangi.eta.agent.web

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 的 `java.util.regex` 由 ICU 支撑，不认裸 `}`；写成 `}}` 会在**类初始化**时抛
 * PatternSyntaxException，整个单例连带 ExceptionInInitializerError 一起崩，工具直接不可用。
 *
 * 这个坑已经踩过两次（ITEM_MARKER 一次、配置工具的占位符正则一次），所以用源码扫描防回归：
 * 只认「成对的量词 `{n}` / `{n,}` / `{n,m}`」和转义过的 `\}`，其余裸 `}` 一律算错。
 */
class RegexSafetyTest {
    @Test
    fun `kotlin regex literals never contain a bare closing brace`() {
        val sourceRoot = findSourceRoot()
        val offenders = mutableListOf<String>()
        sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                regexLiterals(file.readText()).forEach { raw ->
                    // 源码里的 `\\{` 在正则里是 `\{`：先按 Kotlin 转义解一层，否则会把转义符当成字符串。
                    bareBraces(raw.replace("\\\\", "\\"))?.let { brace ->
                        offenders += "${file.name}: Regex 字面量里有未转义的 `}`（$brace）"
                    }
                }
            }
        assertTrue("Android 正则不接受裸 `}`，请写成 \\}：\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    /** 取出 `Regex("…")` 与 `Regex("""…""")` 两种字面量的内容。 */
    private fun regexLiterals(source: String): List<String> {
        val result = mutableListOf<String>()
        var index = 0
        while (true) {
            val start = source.indexOf("Regex(", index)
            if (start < 0) return result
            index = start + "Regex(".length
            // 跳过 RegexOption 之类的后续参数，只取第一个字符串字面量。
            var cursor = index
            while (cursor < source.length && source[cursor].isWhitespace()) cursor++
            if (cursor >= source.length) return result
            if (source.startsWith("\"\"\"", cursor)) {
                val end = source.indexOf("\"\"\"", cursor + 3)
                if (end < 0) return result
                result += source.substring(cursor + 3, end)
                index = end + 3
            } else if (source[cursor] == '"') {
                val builder = StringBuilder()
                var i = cursor + 1
                while (i < source.length) {
                    val c = source[i]
                    if (c == '\\' && i + 1 < source.length) {
                        builder.append(c).append(source[i + 1])
                        i += 2
                        continue
                    }
                    if (c == '"') break
                    builder.append(c)
                    i += 1
                }
                result += builder.toString()
                index = i + 1
            }
        }
    }

    /**
     * 返回第一个可疑的裸 `}`；null 表示这个正则没问题。
     *
     * 合法的 `}` 只有两种：跟在量词里（`{3}`、`{1,80}`），或前面带反斜杠转义。
     * 字符类 `[ ... ]` 里的花括号是普通字符（`[^{}]` 就这么写），必须跳过，否则全是误报。
     */
    private fun bareBraces(literal: String): String? {
        var quantifierDepth = 0
        var inClass = false
        var i = 0
        while (i < literal.length) {
            val c = literal[i]
            when {
                c == '\\' -> i += 2
                inClass -> {
                    if (c == ']') inClass = false
                    i += 1
                }
                c == '[' -> {
                    inClass = true
                    i += 1
                }
                c == '{' -> {
                    quantifierDepth += 1
                    i += 1
                }
                c == '}' -> {
                    if (quantifierDepth == 0) return literal
                    quantifierDepth -= 1
                    i += 1
                }
                else -> i += 1
            }
        }
        if (quantifierDepth != 0) return literal
        return null
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            val candidate = File(dir, "src/main/kotlin/io/github/mangi/eta")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("找不到 src/main/kotlin/io/github/mangi/eta；测试工作目录可能是 ${System.getProperty("user.dir")}")
    }
}
