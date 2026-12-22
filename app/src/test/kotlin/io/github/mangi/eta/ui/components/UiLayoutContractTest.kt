package io.github.mangi.eta.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * startAction 行内图标的布局契约门禁。
 *
 * EtaNavItem / EtaInfoItem 不会替 startAction 追加尾部间距；直接放 EtaIcon 时必须自带
 * padding(end = ...)，否则图标会与文字零间距贴合。已封装的 helper 自行持有间距，
 * 因此按白名单放行。本测试只做源码文本扫描，不依赖 Robolectric 或编译产物。
 */
class UiLayoutContractTest {

    @Test
    fun directEtaIconStartActionMustHaveEndPadding() {
        val failures = mutableListOf<String>()
        forEachStartActionBlock { file, lineNumber, block ->
            if (block.startsSpacingOwningHelper()) return@forEachStartActionBlock
            if (!block.contains("EtaIcon(")) return@forEachStartActionBlock
            if (!block.contains("padding(end =")) {
                failures += "$file:$lineNumber startAction 直接调用 EtaIcon 但没有 padding(end = ...)"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun startActionEndPaddingMustUseMToken() {
        val failures = mutableListOf<String>()
        forEachStartActionBlock { file, lineNumber, block ->
            if (block.startsSpacingOwningHelper()) return@forEachStartActionBlock
            UNDER_SPEC_END_PADDING.firstOrNull { block.contains(it) }?.let { offending ->
                failures += "$file:$lineNumber startAction 的 end padding 不符合 12dp 规范：$offending"
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun blockScannerHandlesNewlinesAndNestedBraces() {
        val nested = listOf(
            "startAction = {",
            "    Box(modifier = Modifier.padding(end = EtaSpacing.m)) {",
            "        EtaIcon(icon = Icons.Rounded.Add)",
            "    }",
            "},",
            "onClick = { println(\"x\") },",
        )
        val nestedBlock = extractLambdaBlock(nested, 0)
        assertTrue("多行块应包含 EtaIcon", nestedBlock.contains("EtaIcon("))
        assertTrue("多行块应包含 end padding", nestedBlock.contains("padding(end ="))
        assertTrue("块扫描不能越过 startAction 的闭合括号", !nestedBlock.contains("onClick"))

        val singleLine = listOf("startAction = { EtaIcon(icon = Icons.Rounded.Add) },")
        assertTrue("单行块应完整截取", extractLambdaBlock(singleLine, 0).contains("EtaIcon("))
    }

    private fun forEachStartActionBlock(visit: (String, Int, String) -> Unit) {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin"))
            .firstOrNull { it.isDirectory }
            ?: error("找不到 Kotlin 主源码目录（src/main/kotlin 或 app/src/main/kotlin）")
        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val lines = file.readLines()
                val relative = file.relativeTo(root).path.replace(File.separatorChar, '/')
                lines.forEachIndexed { index, line ->
                    if (line.contains("startAction = {")) {
                        visit(relative, index + 1, extractLambdaBlock(lines, index))
                    }
                }
            }
    }

    private fun String.startsSpacingOwningHelper(): Boolean =
        SPACING_OWNING_HELPERS.any { contains("$it(") }

    /** 按花括号配对截取 lambda 块，避免“只看 10 行”误吃进下一个 startAction。 */
    private fun extractLambdaBlock(lines: List<String>, startIndex: Int): String {
        val block = StringBuilder()
        var depth = 0
        for (i in startIndex until minOf(startIndex + MAX_BLOCK_LINES, lines.size)) {
            val line = lines[i]
            block.append(line).append('\n')
            depth += braceDelta(line)
            if (depth <= 0) break
        }
        return block.toString()
    }

    /** 只数代码括号：跳过 // 注释与字符串字面量里的括号，避免换行和模板字符串误判。 */
    private fun braceDelta(line: String): Int {
        var delta = 0
        var inString = false
        var escaped = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '/' -> if (i + 1 < line.length && line[i + 1] == '/') return delta
                    '{' -> delta++
                    '}' -> delta--
                }
            }
            i++
        }
        return delta
    }

    private companion object {
        const val MAX_BLOCK_LINES = 16
        val SPACING_OWNING_HELPERS = listOf(
            "SettingsIcon",
            "ProviderBrandIcon",
            "ProviderIcon",
            "PresetIcon",
            "StatusDot",
            "SiteAvatar",
            "CapabilityRadio",
        )
        val UNDER_SPEC_END_PADDING = listOf(
            "padding(end = EtaSpacing.xxs)",
            "padding(end = EtaSpacing.xs)",
            "padding(end = EtaSpacing.s)",
            "padding(end = 4.dp)",
            "padding(end = 8.dp)",
        )
    }
}
