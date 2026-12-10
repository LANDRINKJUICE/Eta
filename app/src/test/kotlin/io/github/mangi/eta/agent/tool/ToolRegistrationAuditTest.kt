package io.github.mangi.eta.agent.tool

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 写死的工具必须四处齐全：目录、要求表、执行分支、工具列表页。
 * 少任何一处都等于没做完：模型看得见却执行不了、权限表查不到、或者用户关不掉。
 *
 * 只读源码文本，不加载任何 Android 类，所以不需要模拟器或 Robolectric。
 */
class ToolRegistrationAuditTest {

    /**
     * 旧别名在列表页故意不显示：Prefs.canonicalToolSwitchId 已经把它们折叠到主工具的开关上，
     * 再给一张卡会让用户以为能单独关掉它。
     * input_text / replace_text / clear_text / paste_text 连目录都不再声明，只剩要求表和执行分支，不需要例外。
     */
    private val KNOWN_EXCEPTIONS = mapOf(
        "tap" to "旧别名，折叠到 tap_area 的开关",
        "long_press_element" to "旧别名，折叠到 long_press 的开关",
        "scroll_element" to "旧别名，折叠到 scroll 的开关",
        "wait" to "旧别名，折叠到 wait_for_text 的开关",
        "wait_for_package" to "旧别名，折叠到 wait_for_text 的开关",
    )

    @Test
    fun everyHardCodedCatalogToolIsRegisteredInRequirementsExecutionAndToolList() {
        val root = sourceRoot()
        val tools = hardCodedTools(root.resolve(CATALOG_DIR))
        val sites = registrationSites(root)

        val gaps = tools.entries
            .filterNot { (name, _) -> name in KNOWN_EXCEPTIONS }
            .mapNotNull { (name, catalog) ->
                val missing = sites.filterNot { it.registers(name, catalog) }.map { it.label }
                if (missing.isEmpty()) null else name to missing
            }
        // 白名单只该遮住真实缺口；工具补齐或从目录删掉后，条目要跟着删，否则会越攒越多。
        val obsoleteExceptions = KNOWN_EXCEPTIONS.keys.filter { name ->
            name !in tools || sites.all { it.registers(name, tools.getValue(name)) }
        }

        assertTrue(report(tools, gaps, obsoleteExceptions), gaps.isEmpty())
    }

    private fun report(
        tools: Map<String, String>,
        gaps: List<Pair<String, List<String>>>,
        obsoleteExceptions: List<String>,
    ): String =
        buildString {
            appendLine("目录里 ${tools.size} 个写死工具有 ${gaps.size} 个没有四处齐全：")
            gaps.forEach { (name, missing) ->
                appendLine("  $name（${tools[name]}）缺：${missing.joinToString("、")}")
            }
            appendLine("白名单 ${KNOWN_EXCEPTIONS.size} 条：${KNOWN_EXCEPTIONS.keys.joinToString("、")}")
            if (obsoleteExceptions.isNotEmpty()) {
                appendLine(
                    "其中 ${obsoleteExceptions.size} 条已不需要例外（目录里没有或四处已齐全），请删掉：" +
                        obsoleteExceptions.joinToString("、"),
                )
            }
        }

    /** 单测的工作目录通常是 app/，向上找是为了从仓库根或 IDE 启动时也能跑。 */
    private fun sourceRoot(): Path {
        val start = Paths.get("").toAbsolutePath()
        var current: Path? = start
        while (current != null) {
            if (Files.isRegularFile(current.resolve(EXECUTION_FILE))) return current
            current = current.parent
        }
        throw AssertionError("从 $start 向上找不到 $EXECUTION_FILE")
    }

    /** 名字 -> 声明它的目录对象；目录对象名就是文件名，动态登记靠它对应回去。 */
    private fun hardCodedTools(catalogDir: Path): Map<String, String> {
        val tools = linkedMapOf<String, String>()
        Files.walk(catalogDir).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".kt") }
                .sorted()
                .forEach { file ->
                    val catalog = file.fileName.toString().removeSuffix(".kt")
                    DECLARED_NAME.findAll(Files.readString(file)).forEach { match ->
                        // 同名工具出现在两个目录时动态登记只能认一个；排序后取第一个，结果不随遍历顺序变。
                        tools.putIfAbsent(match.groupValues[1], catalog)
                    }
                }
        }
        return tools
    }

    private fun registrationSites(root: Path): List<RegistrationSite> {
        val requirements = Files.readString(root.resolve(REQUIREMENTS_FILE))
        val execution = Files.readString(root.resolve(EXECUTION_FILE))
        val toolList = Files.readString(root.resolve(TOOL_LIST_FILE))
        return listOf(
            RegistrationSite(
                label = "要求表 AgentToolRequirements.kt",
                dynamicCatalogs = catalogsExpandedIn(requirements, EXPANDED_BY_FOREACH),
            ) { name -> requirements.contains("\"$name\"") },
            RegistrationSite(
                label = "执行分支 AgentLocalTools.kt",
                dynamicCatalogs = catalogsRoutedToBranches(execution),
            ) { name -> execution.contains("\"$name\"") },
            RegistrationSite(
                label = "工具列表页 AgentToolsCatalogUi.kt",
                dynamicCatalogs = catalogsExpandedIn(toolList, EXPANDED_TO_CARDS),
            ) { name ->
                Regex("ToolItemUi\\(\\s*(?:id\\s*=\\s*)?\"${Regex.escape(name)}\"").containsMatchIn(toolList)
            },
        )
    }

    /**
     * 目录对象的名字成员和逐个展开的动作写在一起，才算动态登记。
     * 按空行切块而不是按行：链式调用一换行，按行匹配就会把整批工具误报成缺口。
     */
    private fun catalogsExpandedIn(source: String, expansion: Regex): Set<String> =
        source.split(BLANK_LINE)
            .filter { expansion.containsMatchIn(it) }
            .flatMap { block -> NAME_BEARING_MEMBER.findAll(block).map { it.groupValues[1] } }
            .toSet()

    /** `in 集合 ->` 的集合可能由别的集合拼成，跟着 val 展开才能找到真正引用的目录。 */
    private fun catalogsRoutedToBranches(source: String): Set<String> {
        val initializers = SET_INITIALIZER.findAll(source).associate { it.groupValues[1] to it.groupValues[2] }
        val pending = java.util.ArrayDeque<String>()
        EXECUTION_SET_BRANCH.findAll(source).forEach { pending.addLast(it.groupValues[1]) }
        val visited = mutableSetOf<String>()
        val catalogs = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            val setName = pending.removeFirst()
            if (!visited.add(setName)) continue
            val initializer = initializers[setName] ?: continue
            NAME_BEARING_MEMBER.findAll(initializer).forEach { catalogs += it.groupValues[1] }
            IDENTIFIER.findAll(initializer).forEach { word ->
                if (word.groupValues[1] in initializers) pending.addLast(word.groupValues[1])
            }
        }
        return catalogs + EXECUTION_CATALOG_BRANCH.findAll(source).map { it.groupValues[1] }.toSet()
    }

    private companion object {
        const val SOURCE_PACKAGE_DIR = "src/main/kotlin/io/github/mangi/eta"
        const val CATALOG_DIR = "$SOURCE_PACKAGE_DIR/agent/model/catalog"
        const val REQUIREMENTS_FILE = "$SOURCE_PACKAGE_DIR/agent/tool/AgentToolRequirements.kt"
        const val EXECUTION_FILE = "$SOURCE_PACKAGE_DIR/agent/tool/AgentLocalTools.kt"
        const val TOOL_LIST_FILE = "$SOURCE_PACKAGE_DIR/ui/state/AgentToolsCatalogUi.kt"

        val DECLARED_NAME = Regex("\\bname\\s*=\\s*\"([^\"]+)\"")
        val NAME_BEARING_MEMBER = Regex("""(\w+)\.(?:entries|names|direct|reads|writes|searches)\b""")
        val BLANK_LINE = Regex("""\n\s*\n""")
        val EXPANDED_BY_FOREACH = Regex("""\.forEach\b""")
        val EXPANDED_TO_CARDS = Regex("""ToolItemUi\(\s*\w+\.name""")
        val EXECUTION_SET_BRANCH = Regex("""in (\w+) ->""")
        val EXECUTION_CATALOG_BRANCH = Regex("""in (\w+)\.(?:entries|names|direct|reads|writes) ->""")
        val SET_INITIALIZER = Regex("""val (\w+) =([\s\S]*?)(?=\n\s*val \w+ =|\n\s*\}|\z)""")
        val IDENTIFIER = Regex("""\b(\w+)\b""")
    }
}

/**
 * 动态登记按目录整体认：执行分支只按 direct/reads/writes 分组分流，
 * 少掉其中一组这里看不出来，只能守住"这个目录整体还在执行分支里"。
 */
private class RegistrationSite(
    val label: String,
    private val dynamicCatalogs: Set<String>,
    private val listsLiterally: (String) -> Boolean,
) {
    fun registers(name: String, catalog: String): Boolean = listsLiterally(name) || catalog in dynamicCatalogs
}
