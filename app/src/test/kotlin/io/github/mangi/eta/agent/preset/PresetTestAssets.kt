package io.github.mangi.eta.agent.preset

import java.io.File

/**
 * 测试用的出厂资产入口。
 *
 * 为什么需要它：`PresetTemplateBuilder.builtins()` 的生产实现要 `Context.assets`，而单测是
 * 纯 JUnit（没有 Robolectric），于是整条出厂加载链路在测试里是空表——只能断言"读不到"，
 * 断言不了"读到了什么"，出厂文案改坏了也没人发现。
 *
 * 这里把 `app/src/main/assets/presets/` 读成"路径 → 文本"喂给 `loadFrom`，
 * 于是测试断言的对象与进 APK 的字节是同一批文件，不存在 fixture 与资产各说各话。
 */
internal object PresetTestAssets {

    /** 构建器里的路径前缀（相对 `assets/`）；与 `PresetTemplateBuilder.ASSET_ROOT` 同值。 */
    private const val ASSET_ROOT = "presets"

    /** 资产目录相对模块根的位置。 */
    private const val MODULE_RELATIVE = "src/main/assets/presets"

    /** 模块相对仓库根的位置：测试的 cwd 可能是 `app/`，也可能是仓库根。 */
    private const val REPO_RELATIVE = "app/$MODULE_RELATIVE"

    /**
     * 资产目录。
     *
     * 不写死一个相对路径：Gradle 单测的 cwd 在 AGP 版本之间变过（`app/` 与仓库根都有可能），
     * 写死会让整类用例在换 AGP 后集体报"资产不存在"。这里两个候选各试一次，
     * 再兜一层"从 cwd 往上找三层"——覆盖从 IDE、命令行、CI 三种启动方式。
     */
    private val root: File by lazy {
        val candidates = buildList {
            add(File(MODULE_RELATIVE))
            add(File(REPO_RELATIVE))
            var cursor: File? = File("").absoluteFile
            repeat(3) {
                val dir = cursor ?: return@repeat
                add(File(dir, MODULE_RELATIVE))
                add(File(dir, REPO_RELATIVE))
                cursor = dir.parentFile
            }
        }
        candidates.firstOrNull { File(it, "manifest.json").isFile }
            ?: error(
                "preset assets not found; tried:\n" + candidates.joinToString("\n") { it.absolutePath } +
                    "\ncwd=" + File("").absolutePath,
            )
    }

    /**
     * 真实资产读成源；`useCache = false` 保证每次都读盘，测试之间不互相污染。
     *
     * key 必须带 [ASSET_ROOT] 前缀：构建器里的路径是 `presets/armor/identity.md`（相对 `assets/`），
     * 而这里遍历的是 `assets/presets/`。少了这一层前缀，`read` 全部返回 null，
     * 于是每次加载都得到空表——症状是"资产读不到"，但真正的原因是 key 形状不对。
     */
    fun source(): PresetAssetSource {
        val files = root.walkTopDown()
            .filter { it.isFile }
            .associate { file ->
                "$ASSET_ROOT/" + file.relativeTo(root).invariantSeparatorsPath to file.readText()
            }
        check(files.isNotEmpty()) { "preset assets empty: ${root.absolutePath}" }
        return PresetAssetSource { path -> files[path] }
    }

    /**
     * 读真实资产，并把它装成"已加载快照"。
     *
     * 装快照是必须的：生产里 `SEED_NOTE` / `seedArms(id)` / `isBuiltinId` 这些无 Context 入口
     * 读的就是快照，不装的话它们在测试里永远退化成兜底值，断言"资产里的第 3 条臂"必然失败。
     */
    fun templates(): List<GeneratedPreset> =
        PresetTemplateBuilder.loadFrom(source(), source = "test", useCache = false)
            .also { PresetTemplateBuilder.installSnapshotForTests(it) }

    fun template(id: String): GeneratedPreset =
        templates().firstOrNull { it.id == id } ?: error("builtin template not found: $id")

    fun templateOrNull(id: String): GeneratedPreset? = templates().firstOrNull { it.id == id }

    /** 读 `assets/presets/judge.json` 原文：判据是数据，测试必须断言进 APK 的那一份。 */
    fun judgeJson(): String = source().read("$ASSET_ROOT/judge.json")
        ?: error("judge.json not found in preset assets")

    /** 已退役的 id 用这几个：读不到就返回空，断言"它确实没了"。 */
    fun mainOrEmpty(id: String): String = templateOrNull(id)?.main.orEmpty()

    fun armsOrEmpty(id: String): List<String> = templateOrNull(id)?.arms.orEmpty()

    fun frameOrEmpty(id: String): PresetFrame = templateOrNull(id)?.frame ?: PresetFrame.DEFAULT

    fun main(id: String): String = template(id).main
    fun boost(id: String): String = template(id).boost
    fun arms(id: String): List<String> = template(id).arms
    fun frame(id: String): PresetFrame = template(id).frame
}