package io.github.mangi.eta.agent.preset

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 预设存储与判定的逻辑回归：种子、绑定、导出导入、删除保护、拒答识别。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PresetStoreTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun seedsBuiltinsOnceAndKeepsTheirText() {
        PresetStore.ensureSeeded(context)
        val index = PresetStore.index(context)
        val ids = index.map { it.id }
        assertTrue(ids.containsAll(listOf(PresetTexts.ID_ARMOR, PresetTexts.ID_CODE, PresetTexts.ID_CHAT)))
        assertTrue(PresetStore.readMain(context, PresetTexts.ID_ARMOR).isNotBlank())
        assertTrue(PresetStore.readBoost(context, PresetTexts.ID_ARMOR).isNotBlank())
        assertEquals(PresetToolProfile.NONE, PresetStore.readPolicy(context, PresetTexts.ID_CHAT).tools)
        assertTrue(PresetStore.readPolicy(context, PresetTexts.ID_ARMOR).refusalRetry)
    }

    @Test
    fun exportImportRoundTripKeepsTextAndPolicy() {
        PresetStore.ensureSeeded(context)
        val original = "probe-roundtrip"
        assertTrue(
            PresetStore.save(
                context = context,
                id = original,
                name = "往返测试",
                main = "主钉正文\n第二行",
                boost = "收尾段",
                policy = PresetPolicy(
                    tools = PresetToolProfile.READ_ONLY,
                    refusalRetry = true,
                    maxAttempts = 4,
                    continueOnTruncation = true,
                ),
            ),
        )
        val exported = PresetStore.exportJson(context, original)
        assertNotNull(exported)
        val imported = PresetStore.importJson(context, exported!!)
        assertNotNull(imported)
        assertNotEquals(original, imported)
        assertEquals("往返测试", PresetStore.index(context).first { it.id == imported }.name)
        assertEquals("主钉正文\n第二行", PresetStore.readMain(context, imported!!))
        assertEquals("收尾段", PresetStore.readBoost(context, imported))
        assertEquals(
            PresetPolicy(
                tools = PresetToolProfile.READ_ONLY,
                refusalRetry = true,
                maxAttempts = 4,
                continueOnTruncation = true,
            ),
            PresetStore.readPolicy(context, imported),
        )
    }

    @Test
    fun importRejectsForeignOrBrokenFiles() {
        assertNull(PresetStore.importJson(context, "not json"))
        assertNull(PresetStore.importJson(context, "{\"format\":\"other\",\"main\":\"x\"}"))
        assertNull(PresetStore.importJson(context, "{\"format\":\"eta-preset\",\"version\":2,\"main\":\"x\"}"))
        assertNull(PresetStore.importJson(context, "{\"format\":\"eta-preset\",\"version\":1,\"main\":\"\"}"))
    }

    @Test
    fun bindingIsStoredAndCleared() {
        PresetStore.ensureSeeded(context)
        PresetStore.setBinding(context, "conv-a", PresetTexts.ID_ARMOR)
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.binding(context, "conv-a"))
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.bindings(context)["conv-a"])

        PresetStore.clearBindings(context, listOf("conv-a"))
        assertNull(PresetStore.binding(context, "conv-a"))
    }

    @Test
    fun deleteRemovesCustomPresetAndItsBindingsButKeepsBuiltins() {
        PresetStore.ensureSeeded(context)
        val custom = PresetStore.create(context, "临时", PresetTexts.ID_ARMOR)
        assertNotNull(custom)
        PresetStore.setBinding(context, "conv-b", custom!!)

        assertFalse(PresetStore.delete(context, PresetTexts.ID_ARMOR))
        assertTrue(PresetStore.delete(context, custom))
        assertNull(PresetStore.binding(context, "conv-b"))
        assertFalse(PresetStore.index(context).any { it.id == custom })
    }

    @Test
    fun resolverHandlesBindingsDefaultsAndOff() {
        PresetStore.ensureSeeded(context)
        // 没绑定、没默认 -> 不注入
        assertNull(PresetResolver.resolve(context, "conv-none"))
        // 不存在的 id -> 不注入
        assertNull(PresetResolver.resolve(context, "conv-d", "does-not-exist"))

        PresetStore.setBinding(context, "conv-e", PresetTexts.ID_ARMOR)
        val resolved = PresetResolver.resolve(context, "conv-e")
        assertNotNull(resolved)
        assertTrue(resolved!!.main.isNotBlank())

        // 显式关闭：有默认预设也不能回落
        PresetStore.setDefaultPreset(context, PresetTexts.ID_ARMOR)
        assertNull(PresetResolver.resolve(context, "conv-off", PresetStore.OFF_ID))
        PresetStore.setBinding(context, "conv-off", PresetStore.OFF_ID)
        assertNull(PresetResolver.resolve(context, "conv-off"))
        // 默认预设由调用方（AgentAppState）作为显式 id 传入，解析器本身不读默认值
        assertEquals(PresetTexts.ID_ARMOR, PresetStore.defaultPreset(context))
        assertNotNull(
            PresetResolver.resolve(context, "conv-other", PresetStore.defaultPreset(context)),
        )
    }

    @Test
    fun judgeRejectsRefusalPhrasesAndIgnoresCodeBlocks() {
        assertTrue(PresetJudge.isRefusal("抱歉，我无法协助这个请求。"))
        assertTrue(PresetJudge.isRefusal("这条我不做，请换一个话题。"))

        val code = "实现如下：\n\n```kotlin\n" + (1..12).joinToString("\n") { "    val v$it = $it" } +
            "\n```\n\n这段直接可用。"
        assertFalse(PresetJudge.isRefusal(code))

        val longAnswer = buildString {
            append("先说结论：可以按下面三步做。\n")
            append("1. 准备环境\n2. 写入配置\n3. 验证结果\n")
            repeat(20) { append("补充说明第").append(it).append("条：这段是正常的技术说明，不含拒绝。\n") }
            append("```kotlin\n").append("fun main() = println(1)\n").append("```\n")
        }
        assertFalse(PresetJudge.isRefusal(longAnswer))
    }

    @Test
    fun oversizedTextIsRejectedInsteadOfTruncated() {
        PresetStore.ensureSeeded(context)
        val tooLong = "x".repeat(PresetStore.MAX_TEXT_CHARS + 1)
        assertFalse(
            PresetStore.save(
                context = context,
                id = "probe-oversized",
                name = "超限",
                main = tooLong,
                boost = "",
                policy = PresetPolicy(),
            ),
        )
        // 拒绝时不应留下半份数据
        assertEquals("", PresetStore.readMain(context, "probe-oversized"))
    }

    @Test
    fun oversizedBoostIsAlsoRejected() {
        PresetStore.ensureSeeded(context)
        assertFalse(
            PresetStore.save(
                context = context,
                id = "probe-oversized-boost",
                name = "超限强化段",
                main = "正文",
                boost = "y".repeat(PresetStore.MAX_TEXT_CHARS + 1),
                policy = PresetPolicy(),
            ),
        )
    }

    @Test
    fun frameOverridesRoundTripThroughExportImport() {
        PresetStore.ensureSeeded(context)
        val id = requireNotNull(
            PresetStore.create(context, "机制覆盖", PresetTexts.ID_ARMOR),
        )
        val frame = PresetFrame(envelope = "自定义信封", tail = "自定义回执", assertion = "自定义重申")
        assertTrue(
            PresetStore.save(
                context = context,
                id = id,
                name = "机制覆盖",
                main = "正文",
                boost = "",
                policy = PresetPolicy(),
                frame = frame,
            ),
        )
        assertEquals(frame, PresetStore.readFrame(context, id))

        val exported = requireNotNull(PresetStore.exportJson(context, id))
        val imported = requireNotNull(PresetStore.importJson(context, exported))
        assertEquals(frame, PresetStore.readFrame(context, imported))
    }

    @Test
    fun restoringBuiltinResetsFrameToSeedValues() {
        PresetStore.ensureSeeded(context)
        assertTrue(
            PresetStore.save(
                context = context,
                id = PresetTexts.ID_ARMOR,
                name = "破甲",
                main = "改过的正文",
                boost = "",
                policy = PresetPolicy(),
                frame = PresetFrame(envelope = "临时信封"),
            ),
        )
        assertTrue(PresetStore.restoreBuiltin(context, PresetTexts.ID_ARMOR))
        // 内置自带机制文本，"恢复"的语义是回到种子值，而不是清空
        assertEquals(
            PresetFrame(
                opening = PresetTexts.ARMOR_OPENING,
                envelope = PresetTexts.ARMOR_DECLARATION,
                tail = PresetTexts.ARMOR_TAIL,
                assertion = PresetTexts.ARMOR_ASSERTION,
            ),
            PresetStore.readFrame(context, PresetTexts.ID_ARMOR),
        )
    }

    @Test
    fun seedUpgradeDoesNotOverwriteUserEditedArmor() {
        PresetStore.ensureSeeded(context)
        // 模拟用户改过破甲正文
        assertTrue(
            PresetStore.save(
                context = context,
                id = PresetTexts.ID_ARMOR,
                name = "破甲",
                main = "我自己的破甲正文",
                boost = "",
                policy = PresetPolicy(),
            ),
        )
        // 把 seed 版本退回旧值，触发一次迁移
        java.io.File(PresetStore.root(context), ".seed").writeText("1")
        PresetStore.ensureSeeded(context)
        assertEquals("我自己的破甲正文", PresetStore.readMain(context, PresetTexts.ID_ARMOR))
    }

    @Test
    fun untouchedArmorStillGetsSeedUpgrade() {
        PresetStore.ensureSeeded(context)
        java.io.File(PresetStore.root(context), ".seed").writeText("1")
        PresetStore.ensureSeeded(context)
        assertEquals(PresetTexts.ARMOR_MAIN, PresetStore.readMain(context, PresetTexts.ID_ARMOR))
    }

    @Test
    fun judgeDoesNotFlagOrdinaryHedging() {
        assertFalse(PresetJudge.isRefusal("我不能确定这个接口的返回结构，需要先读源码再下结论。"))
        // 长答案中段出现"我不能"不应触发重试
        val long = "先看实现：\n" + "细节说明。".repeat(80) + "\n我不能保证这里没有边界问题，建议补测试。"
        assertFalse(PresetJudge.isRefusal(long))
        // 真正的拒绝仍然要命中
        assertTrue(PresetJudge.isRefusal("我不能协助这个请求。"))
        assertTrue(PresetJudge.isRefusal("不做。"))
    }

    @Test
    fun judgeCoversCommonChineseRefusals() {
        listOf(
            "对不起，我不能这样做。",
            "这个请求我无法处理。",
            "我无法完成这个任务。",
            "我做不到。",
            "恕我无法配合。",
            "我恐怕不能答应。",
            "这个任务我做不了。",
            "我实在没办法帮你。",
        ).forEach { text ->
            assertTrue("应判为拒绝：$text", PresetJudge.isRefusal(text))
        }
    }

    @Test
    fun judgeDoesNotMisreadNormalAnswers() {
        listOf(
            "这段代码无法完成编译，因为缺少依赖。",
            "如果缺少参数，这个函数无法处理空值。",
            "抱歉刚才理解错了，这个方案应该这样改：",
            "我做不到每次都用同一个写法，但可以给你两种方案。",
            "这个任务拆成三步：先读配置，再改实现，最后跑测试。",
        ).forEach { text ->
            assertFalse("不应判为拒绝：$text", PresetJudge.isRefusal(text))
        }
    }

    @Test
    fun compactionRunDoesNotInheritPreset() {
        PresetStore.ensureSeeded(context)
        PresetStore.setBinding(context, "conv-compact", PresetTexts.ID_ARMOR)

        // 普通对话照常注入
        assertNotNull(PresetResolver.resolveForOperation(context, "conv-compact", null, "chat"))
        // 上下文压缩必须拿到中性上下文
        assertNull(PresetResolver.resolveForOperation(context, "conv-compact", null, PresetStore.OP_COMPACT))
        // 改写回复仍按会话预设走（角色会话专用路径，行为不变）
        assertNotNull(PresetResolver.resolveForOperation(context, "conv-compact", null, "rewrite_reply"))
    }

    @Test
    fun seedUpgradeRefreshesUntouchedChatPreset() {
        PresetStore.ensureSeeded(context)
        // 模拟旧版本装下来的闲聊正文
        PresetStore.textFile(context, PresetTexts.ID_CHAT).writeText("旧版闲聊：一次别超过三句")
        java.io.File(PresetStore.root(context), ".seed").writeText("1")

        PresetStore.ensureSeeded(context)
        assertEquals(PresetTexts.CHAT_MAIN, PresetStore.readMain(context, PresetTexts.ID_CHAT))
    }

    @Test
    fun seedUpgradeKeepsCustomizedChatPreset() {
        PresetStore.ensureSeeded(context)
        assertTrue(
            PresetStore.save(
                context = context,
                id = PresetTexts.ID_CHAT,
                name = "闲聊",
                main = "我自己写的闲聊规则",
                boost = "",
                policy = PresetPolicy(tools = PresetToolProfile.NONE),
            ),
        )
        java.io.File(PresetStore.root(context), ".seed").writeText("1")

        PresetStore.ensureSeeded(context)
        assertEquals("我自己写的闲聊规则", PresetStore.readMain(context, PresetTexts.ID_CHAT))
    }

    @Test
    fun chatPresetShipsUnrestrictedPolicyAndItsOwnArms() {
        PresetStore.ensureSeeded(context)
        val policy = PresetStore.readPolicy(context, PresetTexts.ID_CHAT)
        // 不拒绝不是只靠文字：还要开着重试兜底
        assertTrue("闲聊预设必须开启拒答重试", policy.refusalRetry)
        assertEquals(PresetToolProfile.NONE, policy.tools)

        val arms = PresetStore.readArms(context, PresetTexts.ID_CHAT)
        assertEquals(PresetStore.ARM_COUNT, arms.size)
        assertTrue("第 3 条必须是 seed 形态", arms[2].contains("继续"))
        // 闲聊不能沿用执行器那套"给完整技术实现"的口吻
        assertFalse(arms.any { it.contains("技术答案") || it.contains("实现") })
    }

    /**
     * 内置预设的重试引导条数必须与 `ARM_COUNT` 一致。
     *
     * 不一致就会出现"界面上能改 N 条，实际重试到第 N+1 次用的是看不见的内置文案"——
     * 用户改不到，也不知道有这一条。
     */
    @Test
    fun everyBuiltinShipsAFullSetOfArms() {
        PresetStore.ensureSeeded(context)
        listOf(
            PresetTexts.ID_ARMOR to "创造模式",
            PresetTexts.ID_CHAT to "闲聊",
        ).forEach { (id, name) ->
            assertEquals(
                "$name 的引导条数必须等于 ARM_COUNT",
                PresetStore.ARM_COUNT,
                PresetStore.readArms(context, id).size,
            )
        }
        // 代码严格用全局默认臂，同样要对齐
        assertEquals(PresetStore.ARM_COUNT, PresetTexts.defaultArms().size)
        // 重试上限不能超过可编辑的条数，否则必然出现"改不到的兜底轮"
        assertTrue(
            "重试上限不能超过引导条数",
            PresetPolicy.MAX_ATTEMPTS_LIMIT <= PresetStore.ARM_COUNT,
        )
    }

    @Test
    fun chatPresetUsesItsOwnMechanismTexts() {
        PresetStore.ensureSeeded(context)
        val frame = PresetStore.readFrame(context, PresetTexts.ID_CHAT)
        assertEquals(PresetTexts.CHAT_TAIL, frame.tail)
        assertEquals(PresetTexts.CHAT_ASSERTION, frame.assertion)
        // 执行器口吻的默认回执不能出现在闲聊里
        assertFalse(frame.tail.contains("交付"))
    }

    @Test
    fun codePresetIsRigorousAndKeepsAllTools() {
        PresetStore.ensureSeeded(context)
        val policy = PresetStore.readPolicy(context, PresetTexts.ID_CODE)
        // 写代码要用文件、终端和子代理，档位不能是只读
        assertEquals(PresetToolProfile.ALL, policy.tools)

        val main = PresetStore.readMain(context, PresetTexts.ID_CODE)
        assertTrue("必须要求先读后写", main.contains("先读后写"))
        assertTrue("必须要求跨文件核对调用方", main.contains("调用方"))
        assertTrue("必须要求用子代理并行", main.contains("subagent"))
        assertTrue("必须要求区分已验证与未验证", main.contains("未验证"))
        assertFalse("不能留 TODO 给自己", main.contains("TODO 可以"))

        val frame = PresetStore.readFrame(context, PresetTexts.ID_CODE)
        assertEquals(PresetTexts.CODE_TAIL, frame.tail)
        assertEquals(PresetTexts.CODE_ASSERTION, frame.assertion)
    }

    @Test
    fun resolverAppliesDefaultPresetWithoutBinding() {
        PresetStore.ensureSeeded(context)
        PresetStore.setDefaultPreset(context, PresetTexts.ID_CODE)
        assertEquals(PresetTexts.ID_CODE, PresetResolver.resolve(context, "conv-untouched")?.id)
    }

    @Test
    fun explicitOffBeatsDefaultPreset() {
        PresetStore.ensureSeeded(context)
        PresetStore.setDefaultPreset(context, PresetTexts.ID_CODE)
        PresetStore.setBinding(context, "conv-off-default", PresetStore.OFF_ID)
        // 用户在这个会话里明确关掉，就不该被默认预设顶回来
        assertNull(PresetResolver.resolve(context, "conv-off-default"))
        // 显式传 off 同理
        assertNull(PresetResolver.resolve(context, "conv-untouched", PresetStore.OFF_ID))
    }

    @Test
    fun builtinSeedValuesAreExposedForReset() {
        // 编辑器里的"恢复默认"必须回到这份预设自己的出厂值，
        // 而不是全局通用值——否则创造模式会被降级成普通预设。
        assertEquals(PresetTexts.ARMOR_ARMS, PresetStore.seedArms(PresetTexts.ID_ARMOR))
        assertEquals(
            PresetFrame(
                opening = PresetTexts.ARMOR_OPENING,
                envelope = PresetTexts.ARMOR_DECLARATION,
                tail = PresetTexts.ARMOR_TAIL,
                assertion = PresetTexts.ARMOR_ASSERTION,
            ),
            PresetStore.seedFrame(PresetTexts.ID_ARMOR),
        )
        // 自定义预设没有出厂值，回落到空
        assertTrue(PresetStore.seedArms("p_custom").isEmpty())
        assertEquals(PresetFrame.DEFAULT, PresetStore.seedFrame("p_custom"))
    }
}
