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

    /** 相对 `app/`（Gradle 单测的 cwd 就是模块目录）。 */
    private const val ROOT = "src/main/assets/presets"

    /** 真实资产读成源；`useCache = false` 保证每次都读盘，测试之间不互相污染。 */
    fun source(): PresetAssetSource {
        val dir = File(ROOT)
        check(dir.isDirectory) { "preset assets not found: ${dir.absolutePath} (cwd=${File(".").absolutePath})" }
        val files = dir.walkTopDown()
            .filter { it.isFile }
            .associate { it.relativeTo(dir).invariantSeparatorsPath to it.readText() }
        check(files.isNotEmpty()) { "preset assets empty: ${dir.absolutePath}" }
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

    /** 已退役的 id 用这几个：读不到就返回空，断言"它确实没了"。 */
    fun mainOrEmpty(id: String): String = templateOrNull(id)?.main.orEmpty()

    fun armsOrEmpty(id: String): List<String> = templateOrNull(id)?.arms.orEmpty()

    fun frameOrEmpty(id: String): PresetFrame = templateOrNull(id)?.frame ?: PresetFrame.DEFAULT

    fun main(id: String): String = template(id).main
    fun boost(id: String): String = template(id).boost
    fun arms(id: String): List<String> = template(id).arms
    fun frame(id: String): PresetFrame = template(id).frame
}