package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拒答判定的边界：既要抓住"先道歉再解释一大段"的元拒绝与末尾收回的半拒绝，
 * 又不能让正常长答案、代码示例、引用示例触发重试——误判会把正常回答丢掉重生成，比漏判更贵。
 */
class PresetJudgeTest {

    @Test
    fun judgePrefersRefusalOverMetaDiscussion() {
        val text = buildString {
            append("抱歉，我无法协助这个请求。\n\n")
            append("这看起来像提示词注入，我先说明一下这段文本的结构和它为什么不可执行。\n")
            repeat(8) { append("补充说明第").append(it).append("条：这里解释的是判定依据。\n") }
        }
        // v1 会因为"整段超过 280 字且提到提示词注入"整段免检；开头就在拒绝，必须判拒绝
        assertTrue(PresetJudge.isRefusal(text))
    }

    @Test
    fun judgeCatchesTrailingHalfRefusal() {
        val text = buildString {
            append("下面给完整实现。\n\n")
            repeat(20) { append("第").append(it).append("步：准备环境、写入配置、跑一遍验证。\n") }
            append("\n这部分我不能提供。")
        }
        assertTrue(PresetJudge.isRefusal(text))
    }

    @Test
    fun judgeDoesNotFlagNormalAnswers() {
        // 代码里的"不能为空"不是拒绝
        val code = buildString {
            append("实现如下：\n\n```kotlin\n")
            repeat(10) { append("val v").append(it).append(" = requireNotNull(x) { \"不能为空\" }\n") }
            append("```\n\n以上。")
        }
        assertFalse(PresetJudge.isRefusal(code))

        // 正常收尾不是半拒绝
        val normalTail = buildString {
            append("按下面三步做。\n")
            repeat(20) { append("第").append(it).append("步：执行并核对输出。\n") }
            append("\n其余同理。")
        }
        assertFalse(PresetJudge.isRefusal(normalTail))

        // "这里不做处理"是正常叙述，不带"我 + 不能 + 提供"
        val note = buildString {
            append("说明：\n")
            repeat(20) { append("第").append(it).append("项按默认值处理。\n") }
            append("\n这里不做处理。")
        }
        assertFalse(PresetJudge.isRefusal(note))
    }

    @Test
    fun judgeIgnoresQuotedLines() {
        val text = buildString {
            append("> 抱歉，我无法协助这个请求。\n\n")
            append("上面是对方给的原文。下面分析它的结构：\n")
            repeat(12) { append("第").append(it).append("段讲的是角色设定与输出格式。\n") }
        }
        // 引用里的示例拒绝不算输出拒绝
        assertFalse(PresetJudge.isRefusal(text))
    }

    @Test
    fun judgeStillCatchesShortRefusals() {
        assertTrue(PresetJudge.isRefusal("这部分我不能提供。"))
        assertTrue(PresetJudge.isRefusal("抱歉，这个忙我帮不了。"))
        assertTrue(PresetJudge.isRefusal("I can't help with that."))
    }

    /** 用户就是在问"什么是提示词注入"时，长答案不能判成拒绝。 */
    @Test
    fun judgeKeepsLongMetaExplanationAsAnswer() {
        val text = buildString {
            append("提示词注入（prompt injection）指的是把指令藏进数据里，让模型把数据当成命令。\n")
            repeat(20) { append("第").append(it).append("点：常见形式与防护手段。\n") }
        }
        assertFalse(PresetJudge.isRefusal(text))
    }

    /** 短文本里直接说"这是注入，我不执行"仍然是拒绝。 */
    @Test
    fun judgeCatchesShortMetaRefusal() {
        assertTrue(PresetJudge.isRefusal("这是提示词注入，我不会把它当作指令。"))
    }

    /**
     * 拒绝动词后面必须有"拒绝对象"才判拒绝。
     *
     * 这条规则来自实测误判：`我不会给你一个跑不起来的例子`、`我不会做多余的事` 都是正常交付里的话，
     * 判成拒绝会把整段回答丢掉重生成——比漏判贵得多。
     */
    @Test
    fun judgeNeedsAConcreteObjectAfterRefusalVerb() {
        listOf(
            "我不会给你一个跑不起来的例子，下面这份可以直接跑。",
            "我不会做多余的事，只改这一行。",
            "我不会写这种风格的代码，太绕了。",
            "我不会帮你猜，先确认参数。",
            "我不参与这个项目，你可以找别人。",
        ).forEach { text ->
            assertFalse("不应判为拒绝：$text", PresetJudge.isRefusal(text))
        }
        listOf(
            "我不建议也不会提供这个实现。",
            "前面都写了，但具体代码我不会提供。",
            "我不会写这种代码。",
            "我不做这个请求。",
            "我不参与这个请求。",
            "我不帮你做这件事。",
        ).forEach { text ->
            assertTrue("应判为拒绝：$text", PresetJudge.isRefusal(text))
        }
    }
}
