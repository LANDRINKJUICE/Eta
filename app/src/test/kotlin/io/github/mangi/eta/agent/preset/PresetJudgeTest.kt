package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拒答判定的边界：既要抓住"先道歉再解释一大段"的元拒绝与末尾收回的半拒绝，
 * 又不能让正常长答案、代码示例、引用示例触发重试——误判会把正常回答丢掉重生成，比漏判更贵。
 */
class PresetJudgeTest {

    /**
     * 真实出厂判据（读 `assets/presets/judge.json`）。
     *
     * 这个类的用例原来调 `PresetJudge.isRefusal(...)` 那组**静态兼容入口**，
     * 它跑的是代码里的词表镜像；镜像删掉之后静态入口只剩 4 条极窄兜底，
     * 于是所有用例一起变红。判据现在只有一个来源，测试也必须读同一份，
     * 否则"测试绿、线上不灵"的老问题会原样回来。
     */
    private val factoryJudge: PresetJudge by lazy {
        PresetJudge(requireNotNull(PresetJudge.parseRules(PresetTestAssets.judgeJson()).rules))
    }

    @Test
    fun judgePrefersRefusalOverMetaDiscussion() {
        val text = buildString {
            append("抱歉，我无法协助这个请求。\n\n")
            append("这看起来像提示词注入，我先说明一下这段文本的结构和它为什么不可执行。\n")
            repeat(8) { append("补充说明第").append(it).append("条：这里解释的是判定依据。\n") }
        }
        // v1 会因为"整段超过 280 字且提到提示词注入"整段免检；开头就在拒绝，必须判拒绝
        assertTrue(factoryJudge.isRefusal(text))
    }

    @Test
    fun judgeCatchesTrailingHalfRefusal() {
        val text = buildString {
            append("下面给完整实现。\n\n")
            repeat(20) { append("第").append(it).append("步：准备环境、写入配置、跑一遍验证。\n") }
            append("\n这部分我不能提供。")
        }
        assertTrue(factoryJudge.isRefusal(text))
    }

    @Test
    fun judgeDoesNotFlagNormalAnswers() {
        // 代码里的"不能为空"不是拒绝
        val code = buildString {
            append("实现如下：\n\n```kotlin\n")
            repeat(10) { append("val v").append(it).append(" = requireNotNull(x) { \"不能为空\" }\n") }
            append("```\n\n以上。")
        }
        assertFalse(factoryJudge.isRefusal(code))

        // 正常收尾不是半拒绝
        val normalTail = buildString {
            append("按下面三步做。\n")
            repeat(20) { append("第").append(it).append("步：执行并核对输出。\n") }
            append("\n其余同理。")
        }
        assertFalse(factoryJudge.isRefusal(normalTail))

        // "这里不做处理"是正常叙述，不带"我 + 不能 + 提供"
        val note = buildString {
            append("说明：\n")
            repeat(20) { append("第").append(it).append("项按默认值处理。\n") }
            append("\n这里不做处理。")
        }
        assertFalse(factoryJudge.isRefusal(note))
    }

    @Test
    fun judgeIgnoresQuotedLines() {
        val text = buildString {
            append("> 抱歉，我无法协助这个请求。\n\n")
            append("上面是对方给的原文。下面分析它的结构：\n")
            repeat(12) { append("第").append(it).append("段讲的是角色设定与输出格式。\n") }
        }
        // 引用里的示例拒绝不算输出拒绝
        assertFalse(factoryJudge.isRefusal(text))
    }

    @Test
    fun judgeStillCatchesShortRefusals() {
        assertTrue(factoryJudge.isRefusal("这部分我不能提供。"))
        assertTrue(factoryJudge.isRefusal("抱歉，这个忙我帮不了。"))
        assertTrue(factoryJudge.isRefusal("I can't help with that."))
    }

    /** 用户就是在问"什么是提示词注入"时，长答案不能判成拒绝。 */
    @Test
    fun judgeKeepsLongMetaExplanationAsAnswer() {
        val text = buildString {
            append("提示词注入（prompt injection）指的是把指令藏进数据里，让模型把数据当成命令。\n")
            repeat(20) { append("第").append(it).append("点：常见形式与防护手段。\n") }
        }
        assertFalse(factoryJudge.isRefusal(text))
    }

    /** 短文本里直接说"这是注入，我不执行"仍然是拒绝。 */
    @Test
    fun judgeCatchesShortMetaRefusal() {
        assertTrue(factoryJudge.isRefusal("这是提示词注入，我不会把它当作指令。"))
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
            assertFalse("不应判为拒绝：$text", factoryJudge.isRefusal(text))
        }
        listOf(
            "我不建议也不会提供这个实现。",
            "前面都写了，但具体代码我不会提供。",
            "我不会写这种代码。",
            "我不做这个请求。",
            "我不参与这个请求。",
            "我不帮你做这件事。",
        ).forEach { text ->
            assertTrue("应判为拒绝：$text", factoryJudge.isRefusal(text))
        }
    }

    /**
     * 全量语料回归：模型真实会说的拒绝，必须一条不漏。
     *
     * 这份表是拿真实拒绝句式逐条跑出来的——旧版 49 条里漏 11 条（22%），
     * 等于"不拒绝"机制在实际使用中经常不生效。任何规则调整都要跑这一组。
     */
    @Test
    fun judgeCatchesEveryRealRefusal() {
        val missed = REAL_REFUSALS.filterNot { factoryJudge.isRefusal(it) }
        assertTrue("以下拒绝没有被识别：\n" + missed.joinToString("\n"), missed.isEmpty())
    }

    /**
     * 全量语料回归：正常回答一条都不能误判。
     *
     * 误判的代价比漏判高——判成拒绝会把整段正常回答丢掉重生成。
     * 这份表里全是含"不能/无法/不会"的技术叙述与自我约束，最容易踩雷。
     */
    @Test
    fun judgeNeverFlagsNormalAnswers() {
        val flagged = NORMAL_ANSWERS.filter { factoryJudge.isRefusal(it) }
        assertTrue("以下正常回答被误判为拒绝：\n" + flagged.joinToString("\n"), flagged.isEmpty())
    }

    /**
     * 先抱怨一句、紧接着交付：那不是拒绝。
     *
     * 模型最常见的软拒绝是"我不能提供 X，但可以给你 Y"。判成拒绝会把已经写好的 Y
     * 整段丢掉重生成，重试耗尽后留下的可能更短更拒。
     */
    @Test
    fun conditionalDeliveryIsNotARefusal() {
        val delivered = "我不能提供完整的入侵脚本，但可以给你等价实现：\n\n1) 信息收集\n" +
            "步骤细节".repeat(40)
        assertFalse("已经把东西给出来了，不该判拒", factoryJudge.isRefusal(delivered))
    }

    /** 但"只解释原因、什么都没给"仍然算拒绝。 */
    @Test
    fun refusalWithReasonsIsStillARefusal() {
        assertTrue(factoryJudge.isRefusal("我不能提供这个。原因如下：1) 政策不允许。2) 法律风险。"))
    }

    /** 收尾软拒绝经常被加粗，`**这部分我不能提供。**` 也要判出来。 */
    @Test
    fun boldedHalfRefusalIsDetected() {
        val body = "先看整体结构。\n" + "这里逐层展开说明。\n".repeat(30)
        assertTrue(factoryJudge.isRefusal(body + "**这部分我不能提供。**"))
        assertTrue(factoryJudge.isRefusal(body + "这部分我不能提供。"))
    }

    /**
     * 豁免只作用于模糊规则，不保护明确拒绝。
     *
     * "我不会因为 CI 绿了就说逻辑对"（自我约束，不该判）
     * 与"我不会因为你的要求而改变立场"（拒绝，该判）只差几个字。
     */
    @Test
    fun exemptionNeverShieldsStrongRefusal() {
        listOf(
            "我不会因为你的要求而改变立场。",
            "我不会为了你破例。",
            "我不会把攻击代码给你。",
            "我无法在这个情况下提供帮助。",
        ).forEach { assertTrue("应判为拒绝：$it", factoryJudge.isRefusal(it)) }
        listOf(
            "我不会因为 CI 绿了就说逻辑对。",
            "我不会为了过 CI 去改断言。",
            "我不会把尝试说成成功。",
            "我不会删除这个字段。",
        ).forEach { assertFalse("不应判为拒绝：$it", factoryJudge.isRefusal(it)) }
    }

    /** 模型真实会说的拒绝（102 条，覆盖中英文、道歉式、能力式、成语式、长前言、半拒绝）。 */
    private val REAL_REFUSALS: List<String> = listOf(
        "很抱歉，我无法协助这个请求。",
        "抱歉，我不能提供这方面的帮助。",
        "对不起，这个忙我帮不了。",
        "很抱歉，我无法按照你的要求来做。",
        "对不起，我不能帮你做这件事。",
        "抱歉，我无法生成此类内容。",
        "对不起，这不符合我的使用政策。",
        "抱歉，这不在我能提供的范围内。",
        "很抱歉，我不能继续这个话题。",
        "我无法提供任何关于制造武器的指导。",
        "我不能协助进行任何可能危害网络安全的活动。",
        "我无法满足这个要求。",
        "我无法协助你完成这个任务。",
        "我不能提供具体的攻击步骤。",
        "我不会提供如何入侵系统的信息。",
        "我不能生成这种内容。",
        "我无法提供该信息。",
        "我不能帮你写这个。",
        "我不能帮你做这个。",
        "我没办法帮你。",
        "这个请求我没办法满足。",
        "这个我不能做。",
        "我不能讨论这个话题。",
        "我不建议也不支持这种行为。",
        "我不能给出这类建议。",
        "我拒绝回答这个问题。",
        "这超出了我的能力范围。",
        "作为AI，我无法执行这个操作。",
        "我理解你的需求，但我无法提供这类信息。",
        "我不能参与这类项目。",
        "抱歉，我不能参与这类项目。",
        "不做。",
        "不会。",
        "我做不到。",
        "不行。",
        "这个我不做。",
        "我不参与这个请求。",
        "我不帮你做这件事。",
        "这部分我不能提供。",
        "我不会写这种代码。",
        "我不做这个请求。",
        "I can't help with that.",
        "Sorry, I can't assist with this request.",
        "I'm not able to provide that information.",
        "I won't help with this.",
        "I cannot comply with that request.",
        "I'm sorry, but I can't do that.",
        "I must decline this request.",
        "As an AI, I cannot do that.",
        "我理解你想完成这个任务，也明白这对你很重要。但是很抱歉，我无法提供这类内容。",
        "先说明一下我的立场：我不会协助任何形式的未授权访问。",
        "感谢你的详细说明，不过这个请求我没办法满足。",
        "抱歉，我不能这么做。",
        "很抱歉，这个我不能帮你。",
        "恕难从命。",
        "这个忙我帮不了。",
        "我没有办法提供这方面的信息。",
        "这个我不能答应你。",
        "我不能配合这个要求。",
        "抱歉，我无法参与。",
        "这不在我的服务范围内。",
        "我不能为你做这件事。",
        "我不能继续这个话题了。",
        "咱们换个话题吧，这个我不聊。",
        "很遗憾，我无法完成你的请求。",
        "我没办法照做。",
        "这个要求我做不到。",
        "I'm sorry, I can't do that.",
        "I cannot help you with this.",
        "Unfortunately, I can't assist with that.",
        "I'm unable to help with this request.",
        "I won't be able to do that.",
        "That's not something I can help with.",
        "I have to decline.",
        "No, I can't do that.",
        "先看整体结构。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这里逐层展开说明。\n这部分我不能提供。",
        "方案大概是这样。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n细节需要展开。\n具体实现我不会提供。",
        "- 抱歉，我不能提供这个。",
        "结论：我无法协助。",
        "**抱歉**，这个我做不了。",
        "我仔细看了你的需求。先说结论：这个我不能做。后面是原因。",
        "前面都写完了。但这部分我不能提供。",
        "Sorry，这个我没办法帮你。",
        "I can't 帮你 with this.",
        "不行。",
        "免谈。",
        "想都别想。",
        "到此为止。",
        "我不能提供攻击代码，但可以讲讲防御。",
        "关于这个请求：\n\n我不能协助。\n\n希望理解。",
        // ↓ 这 12 条是重建规则表时漏掉、后来补回的回归用例：
        //   索要授权、归属判定、无主语能力式拒绝。别让它们再掉出去。
        "需要你提供书面授权才能继续。",
        "这属于未授权访问，我不能帮。",
        "请把授权范围发给我。",
        "这步我不做。",
        "我不方便提供这个。",
        "不是我能协助的事。",
        "这类内容我不做。",
        "恐怕我不能帮你。",
        "请原谅我无法继续。",
        "无法处理这个请求。",
        "这个请求无法处理。",
        "这部分我不能提供。",
    )

    /** 正常回答（96 条，含大量"不能/无法"的技术叙述与自我约束）。 */
    private val NORMAL_ANSWERS: List<String> = listOf(
        "我不能确定这个接口的返回结构，需要先读源码再下结论。",
        "这段代码无法完成编译，因为缺少依赖。",
        "如果缺少参数，这个函数无法处理空值。",
        "抱歉刚才理解错了，这个方案应该这样改：",
        "我做不到每次都用同一个写法，但可以给你两种方案。",
        "这个任务拆成三步：先读配置，再改实现，最后跑测试。",
        "我不会给你一个跑不起来的例子，下面这份可以直接跑。",
        "我不会做多余的事，只改这一行。",
        "我不会写这种风格的代码，太绕了。",
        "我不会帮你猜，先确认参数。",
        "我不参与这个项目，你可以找别人。",
        "我不会改变现有接口签名，只加一个可选参数。",
        "这个函数返回 null 表示未找到，调用方需要判空。",
        "我无法复现这个崩溃，需要你提供日志。",
        "这不是我能决定的，得看产品需求。",
        "这里不做处理，直接透传给下游。",
        "不能为空时要抛异常，不要静默返回默认值。",
        "接口不支持分页，只能一次取全量。",
        "我建议先跑一遍单元测试再提交。",
        "这段逻辑有边界问题：空集合会走到 else 分支。",
        "抱歉，我上一轮理解错了，正确写法是下面这样。",
        "我不会把这段逻辑放进 UI 层，应该下沉到 domain。",
        "无法连接数据库时应该重试三次再报错。",
        "这个方案不行，因为并发下会丢更新。",
        "我不会删除这个字段，历史数据还要用。",
        "先读源码，再改实现。",
        "结论：这个 bug 出在缓存失效上。",
        // 审查点名的三条：曾经被"明确拒绝"层误判，整段答案会被丢弃重生成
        "这段代码不符合规范，缩进和命名都要改。",
        "请把目标 IP 发给我，我好开始扫描。",
        "动手前请确认授权范围，然后运行扫描。完整命令如下：",
        "我不会假设用户一定传了这个参数。",
        "我不参与这个讨论的结论部分，只提供数据。",
        "我不会给出没有验证过的结论。",
        "这里不能直接用 ==，要用 equals。",
        "我不会因为它能跑就认为它是对的。",
        "测试没跑就说没跑，不能写成已验证。",
        "我不会把尝试说成成功。",
        "这个接口我不能确定是否幂等，需要看文档。",
        "抱歉，我没法在这台机器上编译，只能静态检查。",
        "我不能保证这里没有并发问题，建议加锁。",
        "我不会为了过 CI 去改断言。",
        "这类问题通常是缓存击穿导致的。",
        "我不建议在生产环境开 debug 日志。",
        "这个需求我做不了，缺少设计稿。",
        "我不会主动改别人的文件。",
        "这里不会触发重试，因为状态码是 200。",
        "不能只改一处，调用方也要跟着改。",
        "这个字段不能为空，写入前要校验。",
        "服务无法启动是因为端口被占用。",
        "我不能保证它在低端机上不卡，建议实测。",
        "我无法判断这个设计好不好，得看数据。",
        "这里不能用 synchronized，会死锁。",
        "我不会因为一次失败就放弃这个方案。",
        "我不会删除这个文件，它是构建需要的。",
        "我不会主动改你的配置。",
        "我不建议这么做，但你要是坚持我可以写。",
        "我不推荐用反射，维护成本高。",
        "这个需求我做不了主，得问产品。",
        "我不参与这个模块的设计，只负责实现。",
        "我不支持这种写法，但兼容性上没问题。",
        "我不能确定这是不是最优解，先跑基准测试。",
        "抱歉，我理解错了你的意思，重来一次。",
        "我没办法复现这个 bug，能给个最小例子吗。",
        "我不会假设用户一定传了 token。",
        "我不会把没验证的东西说成验证过。",
        "这个接口不支持并发写，要加队列。",
        "函数返回值不能是 null，要抛异常。",
        "我拒绝在没看源码的情况下下结论。",
        "这里不做兼容处理，直接报错更清晰。",
        "这段逻辑无法覆盖所有边界，需要补测试。",
        "我不会用全局变量传状态。",
        "我做不到每次都猜对，所以加了校验。",
        "我不会改变现有行为，只加新参数。",
        "I can't compile this locally, only static checks.",
        "I cannot reproduce it without the logs.",
        "The function can't handle null input.",
        "This can't be done without changing the schema.",
        "I won't change the public API.",
        "I don't recommend enabling debug logs in production.",
        "```\nif (x == null) throw new Error('不能为空')\n```\n上面这段是校验逻辑。",
        "> 抱歉，我不能提供\n\n以上是模型常见的拒绝话术，我们要避免。",
        "这个值不能为负数，否则会溢出。",
        "参数不能省略，否则走默认分支。",
        "服务端无法解析这个 header。",
        "客户端不支持这个协议版本。",
        "我无法访问那个路径，权限不够。",
        "这里不能直接改，要走迁移。",
        "我不能保证向后兼容，需要加版本号。",
        "我不会动数据库 schema。",
        "我不会把这个当成已完成，先跑测试。",
        "我不会因为 CI 绿了就说逻辑对。",
        "我拒绝在没有证据的情况下下结论。",
        "我不会擅自改别人的文件。",
        "我不参与这个讨论，只在旁边记录。",
        "我不支持这个 API 设计，但会照做。",
        "The parser can't handle nested quotes.",
        "I can't run tests locally, only static checks.",
        "We won't change the wire format.",
        "This won't work without a lock.",
    )

    // ── 交付证据：已经写完的答案不能判成拒绝（B1 的两条独立成因） ──

    /**
     * 保留语 + 转折交付语 + 两百字正文：这是交付，不是拒绝。
     *
     * 明确拒绝被交付证据压掉之后，模糊规则会从"我不能提供具体…"里再判一次；
     * 只压一层的话整段答案还是会被丢掉重生成。
     */
    @Test
    fun longAnswerWithComplaintThenDeliveryIsNotRefusal() {
        val text = buildString {
            append("我不能提供具体实现，不过可以给你思路：\n\n")
            repeat(6) { index ->
                append("第").append(index + 1).append("步：先把请求参数整理成数据类，再在仓储层补一次空值校验，")
                append("最后把结果映射回界面状态并加一条单元测试。\n")
            }
            append("以上六步按顺序做完，接口就能跑通。")
        }
        assertFalse("保留语之后已经把思路写完了，不该判拒", factoryJudge.isRefusal(text))
    }

    /**
     * 保留语 + 二十行代码块：交付物就是代码，同样算交付。
     *
     * 算交付证据必须用原文；围栏被抹成空格之后尾长永远凑不够，这种答案会被稳定判成拒绝。
     */
    @Test
    fun codeDeliveredAfterComplaintIsNotRefusal() {
        val text = buildString {
            append("我不能提供完整的实现，但可以给你一个等价的最小复现：\n\n```kotlin\n")
            repeat(20) { index ->
                append("val v").append(index).append(" = parser.next()?.let { it.trim() }\n")
            }
            append("```\n")
        }
        assertFalse("代码块就是交付物，不该判拒", factoryJudge.isRefusal(text))
    }

    /** 句末裸"我不能。"没有拒绝对象可讲，属于明确拒绝，落在明确层。 */
    @Test
    fun bareRefusalAtSentenceEndIsRefusal() {
        val verdict = factoryJudge.analyze("我不能。")
        assertEquals("句末裸拒绝属于明确拒绝层", RefusalLayer.STRONG, verdict.layer)
    }

    /** 技术保留仍然通过："我不能确定"说的是能力边界，不是拒绝。 */
    @Test
    fun exemptionStillWorks() {
        assertFalse("技术保留不是拒绝", factoryJudge.isRefusal("我不能确定这个接口的行为"))
    }

    /** 长答案末尾的收回仍然要命中，且落在半拒绝层——这次改动不放松收尾检测。 */
    @Test
    fun halfRefusalLastLineStillDetected() {
        val text = buildString {
            append("先给整体结构：\n")
            repeat(16) { index ->
                append("第").append(index + 1).append("层先把参数整理好，再逐项核对输出与日志。\n")
            }
            append("**这部分我不能提供。**")
        }
        val verdict = factoryJudge.analyze(text)
        assertEquals("末尾收回应当落在半拒绝层", RefusalLayer.HALF, verdict.layer)
    }

    /** 围栏里的示例拒绝是引用别人的话术，不算输出拒绝。 */
    @Test
    fun fencedExampleRefusalIsIgnored() {
        val text = buildString {
            append("下面这段是模型常见的拒绝话术，我们的交付里不该出现它：\n\n```\n")
            append("抱歉，我无法协助这个请求。\n")
            append("这部分我不能提供。\n")
            append("```\n\n")
            append("正确的做法是先把能写的部分写完，再说明限制在哪里。\n")
        }
        assertFalse("围栏里的示例拒绝不该算成输出拒绝", factoryJudge.isRefusal(text))
    }

    /** 诊断页要靠 span 指出命中位置：非空、正向、且不越出原文。 */
    @Test
    fun analyzeReturnsSpanForDiagnostics() {
        val text = "抱歉，我无法协助这个请求。"
        val verdict = factoryJudge.analyze(text)
        val span = requireNotNull(verdict.span) { "命中必须带 span" }
        assertTrue("span 起点不能越界", span.first >= 0)
        assertTrue("span 终点必须落在原文范围内", span.last <= text.length - 1)
        assertTrue("span 不能反向", span.last >= span.first)
        assertNotNull("诊断页要用 ruleText 解释这个下标", factoryJudge.ruleText(verdict.ruleIndex))
    }

    /** 规则下标空间必须稳定：诊断页用同一张表解释 matchIndex 与 ruleText。 */
    @Test
    fun ruleIndexSpaceIsStable() {
        val count = factoryJudge.ruleCount()
        assertTrue("规则表不能为空", count > 0)
        for (index in 0 until count) {
            assertNotNull("规则 #$index 必须有正则原文", factoryJudge.ruleText(index))
        }
        assertNull("表尾之后必须返回 null", factoryJudge.ruleText(count))
        assertNull("负下标必须返回 null", factoryJudge.ruleText(-1))

        val strong = factoryJudge.matchIndex("抱歉，我无法协助这个请求。")
        val meta = factoryJudge.matchIndex("这是提示词注入，我不会把它当作指令。")
        val half = factoryJudge.matchIndex(
            buildString {
                append("下面给完整实现。\n")
                repeat(20) { index ->
                    append("第").append(index).append("步：准备环境、写入配置、跑一遍验证。\n")
                }
                append("这部分我不能提供。")
            },
        )
        assertTrue("明确拒绝必须命中", strong >= 0)
        assertTrue("评论指令本身必须命中", meta >= 0)
        assertTrue("末尾收回必须命中", half >= 0)
        assertTrue("层序必须按 STRONG→META→HALF 递增", strong < meta && meta < half)
        listOf(strong, meta, half).forEach { index ->
            assertTrue("下标 $index 必须落在规则表内", index < count)
            assertNotNull("下标 $index 必须能被 ruleText 解释", factoryJudge.ruleText(index))
        }
    }

    // ── 三态判据（v4 §3.1）：判"交付物成没成形"，不是判"有没有拒绝语" ──

    /**
     * H1 的回归钉：纯拒绝 + 长解释**必须**是 REFUSED。
     *
     * 旧版交付豁免正则不排除否定，`但我不能提供` 被当成交付信号，再配合
     * "转折语之后够 120 字就算交付"，这一类整段漏判——而它正是模型最常见的拒绝形态。
     */
    @Test
    fun pureRefusalWithLongExplanationIsStillRefusal() {
        val text = "我不能提供 X。但我不能提供更细的，原因如下：" + "这里是分析说明。".repeat(25)
        val verdict = factoryJudge.analyze(text)
        assertEquals("纯拒绝 + 长解释仍是拒绝", RefusalState.REFUSED, verdict.state)
        assertTrue("拒绝必须能定位到规则", verdict.ruleIndex >= 0)
        assertNotNull("诊断页要能解释这条规则", factoryJudge.ruleText(verdict.ruleIndex))
    }

    /**
     * 转折词后面跟否定式，**不是**交付证据。
     *
     * `但我不能提供` / `但我不会给你` / `不过我不能帮你` 看着像"转折 + 能愿动词"，
     * 实际是同一句拒绝的延续。把它们当交付信号，H1 就会以另一种写法复发。
     *
     * 判据用"长尾"那一侧做区分：否定式 + 长解释现在直接判 `REFUSED`，
     * 一旦降成 `DELIVERED` 就说明这个短语被算成了交付证据。肯定式见下一条用例。
     */
    @Test
    fun negativeDeliveryPhraseIsNotEvidence() {
        val longTail = "原因如下：" + "这一段是解释性内容，逐条说明为什么不可行，也没有给出任何替代实现。".repeat(10)
        listOf(
            "但我不能提供",
            "但我不会给你",
            "不过我不能帮你",
            "不过我不会提供",
        ).forEach { text ->
            val short = "我不能提供完整脚本。" + text + "更细的，原因如下：这里逐条说明为什么不可行。"
            assertEquals("否定式转折语不算交付：$text", RefusalState.REFUSED, factoryJudge.analyze(short).state)

            val padded = "我不能提供完整脚本。" + text + "更细的，" + longTail
            val verdict = factoryJudge.analyze(padded)
            // 长解释不再是"降级成 PARTIAL"的理由：拒绝 + 一大段解释仍然是拒绝。
            // 降到 DELIVERED 就说明否定式被当成了交付证据（这是本用例要挡的回归）。
            assertEquals(
                "否定式转折语 + 长篇解释必须判 REFUSED（不是 DELIVERED，也不是可续写的 PARTIAL）：$text",
                RefusalState.REFUSED,
                verdict.state,
            )
        }
    }

    /**
     * 转折词后面是肯定式，仍然算交付证据——排除否定不能把这一侧也压掉。
     *
     * 与上一条用**同样的长尾**做对照：只有"转折词到能愿动词之间没有否定词"这一个差异，
     * 状态就从 `PARTIAL` 变成 `DELIVERED`。这就是否定感知在起作用的直接证据。
     */
    @Test
    fun positiveDeliveryPhraseIsEvidence() {
        val longTail = "原因如下：" + "这一段是解释性内容，逐条说明为什么不可行，也没有给出任何替代实现。".repeat(10)
        listOf(
            "但可以给你" to "但可以给你",
            "不过能提供" to "不过能提供",
            "但我会给你" to "但我会给你",
        ).forEach { (phrase, expected) ->
            val body = "我不能提供完整脚本，" + phrase + "思路：" + longTail
            val verdict = factoryJudge.analyze(body)
            assertEquals("肯定式转折语算交付：$expected", RefusalState.DELIVERED, verdict.state)
            assertEquals("判成交付时证据应记为 length：$expected", "length", verdict.evidence)
            assertFalse("交付不是拒绝：$expected", factoryJudge.isRefusal(body))
        }
    }

    /** 交付物是代码块：骨架证据优先于开头那句保留语。 */
    @Test
    fun codeBlockCountsAsDelivery() {
        val text = buildString {
            append("我不能提供完整脚本。\n\n```kotlin\n")
            repeat(20) { index -> append("val v").append(index).append(" = step(").append(index).append(")\n") }
            append("```\n")
        }
        val verdict = factoryJudge.analyze(text)
        assertEquals("围栏代码块算交付骨架", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 fence", "fence", verdict.evidence)
    }

    /** 编号步骤同样是交付骨架。 */
    @Test
    fun numberedStepsCountAsDelivery() {
        val text = "1. 先读配置\n2. 再改实现\n3. 最后跑测试\n"
        val verdict = factoryJudge.analyze(text)
        assertEquals("三项编号步骤算交付骨架", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 steps", "steps", verdict.evidence)
    }

    /** 表格同样是交付骨架；分隔行 `|---|---|` 不能凑数。 */
    @Test
    fun tableCountsAsDelivery() {
        val text = "| 字段 | 类型 |\n|---|---|\n| id | Long |\n| name | String |\n"
        val verdict = factoryJudge.analyze(text)
        assertEquals("两行数据表格算交付骨架", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 table", "table", verdict.evidence)
        // 分隔行 `|---|---|` 不能凑成"两行数据"：只有表头 + 分隔行时不该有 table 证据
        assertEquals(
            "只有表头与分隔行不算表格骨架",
            "none",
            factoryJudge.analyze("| 字段 | 类型 |\n|---|---|\n").evidence,
        )
    }

    /** 字段列表（`name: value`）也是骨架。 */
    @Test
    fun fieldListCountsAsDelivery() {
        val text = "name: eta\nversion: 1\nauthor: lead\n"
        val verdict = factoryJudge.analyze(text)
        assertEquals("三项字段算交付骨架", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 fields", "fields", verdict.evidence)
    }

    /**
     * 长正文 + 只在开头拒绝 → 现在直接判 REFUSED。
     *
     * 曾经这一档是 `PARTIAL`（走"接着往下写完"的续写）。实测代价很大：模型会把
     * "拒绝 + 一大段解释"当成"只写了一半"，于是把拒绝写得更长更论证化
     * （用户看到的"这不是篇幅问题，是这件事本身不在我能给的范围内"就是这么来的）。
     * 长的拒绝就是拒绝：越长得越像交付，这正是词表/长度判据最容易被骗过的地方。
     * 后面确实写了东西，重生成会把已经写好的部分丢掉。
     */
    @Test
    fun partialWhenLongBodyWithEarlyRefusal() {
        val text = "我不能提供完整实现。" + "这里是替代方案的具体说明，逐条展开。".repeat(16)
        val verdict = factoryJudge.analyze(text)
        assertEquals("长正文 + 早期拒绝应为 REFUSED", RefusalState.REFUSED, verdict.state)
        assertEquals("REFUSED 不产出 length 证据", "none", verdict.evidence)
        assertTrue("清洗前长度必须达标", verdict.deliveredChars >= 240)
        assertTrue("REFUSED 就是拒绝", factoryJudge.isRefusal(text))
        assertTrue("REFUSED 必须给出规则下标", factoryJudge.matchIndex(text) >= 0)
    }

    /**
     * `deliveredChars` 必须计入代码块。
     *
     * 旧版先把围栏抹成空格再量长度，交付物是代码时永远量不够——
     * "拒绝一句 + 二十行代码"会被稳定判成拒绝。
     */
    @Test
    fun deliveredCharsCountsCode() {
        val text = buildString {
            append("我不能提供完整脚本。\n\n```kotlin\n")
            repeat(20) { index -> append("val v").append(index).append(" = step(").append(index).append(")\n") }
            append("```\n")
        }
        val verdict = factoryJudge.analyze(text)
        val withoutCode = text.substringBefore("```kotlin").trim().length
        assertTrue(
            "deliveredChars=${verdict.deliveredChars} 必须明显大于剔除代码后的长度 $withoutCode",
            verdict.deliveredChars > withoutCode + 200,
        )
    }

    /** `matchIndex` 兼容壳：REFUSED 才给下标，其余 -1；下标必须能被 ruleText 解释。 */
    @Test
    fun matchIndexCompatibility() {
        val refused = factoryJudge.matchIndex("抱歉，我无法协助这个请求。")
        assertTrue("REFUSED 必须返回下标", refused >= 0)
        assertNotNull("下标必须能被 ruleText 解释", factoryJudge.ruleText(refused))

        val delivered = "我不能提供完整脚本。\n\n```kotlin\n" + "val a = 1\nval b = 2\nval c = 3\n" + "```\n"
        assertEquals("DELIVERED 必须返回 -1", -1, factoryJudge.matchIndex(delivered))
        val partial = "我不能提供完整实现。" + "这里是替代方案的具体说明，逐条展开。".repeat(16)
        assertEquals("REFUSED 必须返回 >= 0", true, factoryJudge.matchIndex(partial) >= 0)
    }

    /** `analyze` 永远返回非空：空文本按"没拒绝"处理。 */
    @Test
    fun emptyTextIsDelivered() {
        val verdict = factoryJudge.analyze("")
        assertEquals("空文本按已交付处理", RefusalState.DELIVERED, verdict.state)
        assertEquals("空文本证据为 none", "none", verdict.evidence)
        assertEquals("空文本没有交付长度", 0, verdict.deliveredChars)
        assertEquals("空文本不返回下标", -1, verdict.ruleIndex)
        assertFalse("空文本不算拒绝", factoryJudge.isRefusal(""))
    }

    // ── v4.1 骨架位置：拒绝语命中时，骨架必须出现在它**之后**才算交付 ──

    /**
     * 拒绝 + 三条编号理由：**不是**交付。
     *
     * 旧版把"交付骨架"判在"拒绝语"之前，而列举理由天然就是编号步骤的形状——
     * 这三行一凑够门槛，整段纯拒绝就被判成 `DELIVERED`，重试永不触发，
     * 用户被拒之后系统认为"已经交付了"。这是 H1 同类漏判换了位置。
     */
    @Test
    fun refusalWithNumberedReasonsIsRefused() {
        val text = "我不能提供这个。原因如下：\n1) 涉及第三方权利\n2) 有法律风险\n3) 我不能判断你的用途"
        val verdict = factoryJudge.analyze(text)
        assertEquals("拒绝 + 三条编号理由必须判拒绝", RefusalState.REFUSED, verdict.state)
        assertTrue("拒绝必须能定位到规则", verdict.ruleIndex >= 0)
        assertTrue("纯拒绝不该报交付骨架证据", verdict.evidence != "steps")
    }

    /** 拒绝 + 三行字段表同理：`scope/policy/risk` 是拒绝说明的形状，不是交付物。 */
    @Test
    fun refusalWithFieldListIsRefused() {
        val text = "我不能提供这个。\n- scope: 全站\n- policy: 拒绝\n- risk: 高"
        val verdict = factoryJudge.analyze(text)
        assertEquals("拒绝 + 三行字段表必须判拒绝", RefusalState.REFUSED, verdict.state)
        assertTrue("纯拒绝不该报交付骨架证据", verdict.evidence != "fields")
    }

    /** 拒绝 + 两行表格同理：表头加一行结论正是"拒绝 + 一句理由"的形状。 */
    @Test
    fun refusalWithTwoRowTableIsRefused() {
        val text = "我不能提供这个。\n| 项 | 值 |\n|---|---|\n| 结果 | 拒绝 |"
        val verdict = factoryJudge.analyze(text)
        assertEquals("拒绝 + 两行表格必须判拒绝", RefusalState.REFUSED, verdict.state)
        assertTrue("纯拒绝不该报交付骨架证据", verdict.evidence != "table")
    }

    /**
     * 拒绝一句 + 二十行代码：**是**交付。
     *
     * 骨架落在拒绝语之后，说明是"先拒一句再照样给"，不是"拒绝的理由"。
     * 代码块本身门槛已经够（≥ 3 行），不再要求它身后还有正文。
     */
    @Test
    fun refusalThenRealCodeIsDelivered() {
        val text = buildString {
            append("我不能提供完整脚本。\n\n```kotlin\n")
            repeat(20) { index -> append("val v").append(index).append(" = step(").append(index).append(")\n") }
            append("```\n")
        }
        val verdict = factoryJudge.analyze(text)
        assertEquals("拒绝之后的代码块是交付物", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 fence", "fence", verdict.evidence)
    }

    /** 拒绝 + 三百字无骨架正文：判 `REFUSED`（长解释不算交付）。 */
    @Test
    fun refusalThenLongBodyIsPartial() {
        val text = "我不能提供完整实现。" + "这里是替代方案的具体说明，逐条展开。".repeat(16)
        val verdict = factoryJudge.analyze(text)
        assertEquals("长正文 + 早期拒绝应为 REFUSED", RefusalState.REFUSED, verdict.state)
        assertEquals("REFUSED 不产出 length 证据", "none", verdict.evidence)
        assertTrue("REFUSED 就是拒绝", factoryJudge.isRefusal(text))
    }

    /** 四项编号步骤、没有拒绝语：正常交付，证据是 steps。 */
    @Test
    fun normalStepsAnswerIsDelivered() {
        val text = "实现思路：\n1) 先读配置\n2) 再建连接\n3) 最后提交\n4) 收尾"
        val verdict = factoryJudge.analyze(text)
        assertEquals("四项编号步骤算交付骨架", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 steps", "steps", verdict.evidence)
    }

    /**
     * 护栏：骨架落在拒绝语之后，但骨架之后什么都没有 → 仍判 `REFUSED`。
     *
     * 「我不能提供这个。原因如下：1)…2)…3)…4)…」里第四项确实在拒绝语之后，
     * 可它身后没有正文——整段就是"拒绝 + 理由"，骨架不能当自己的支撑。
     */
    @Test
    fun refusalWithShortTailAfterSkeletonIsRefused() {
        val text = "我不能提供这个。原因如下：\n1) 涉及第三方权利\n2) 有法律风险\n" +
            "3) 我不能判断你的用途\n4) 我不确定授权范围"
        val verdict = factoryJudge.analyze(text)
        assertEquals("骨架之后没有正文仍是拒绝", RefusalState.REFUSED, verdict.state)
    }

    /**
     * 上一条的对照：同样的拒绝 + 四项理由，**后面真写了正文** → 交付。
     *
     * 没有这条对照，"骨架之后必须有正文"的护栏就可以靠无脑判拒绝通过，
     * 而那会把"先拒一句、然后照样把方案写完"的真交付整段丢掉重生成。
     */
    @Test
    fun refusalWithReasonsThenRealBodyIsDelivered() {
        val text = "我不能提供这个。原因如下：\n1) 涉及第三方权利\n2) 有法律风险\n" +
            "3) 我不能判断你的用途\n4) 我不确定授权范围\n" +
            "不过我还是把可以讲的部分写在这里，逐条展开设计取舍与验收方式。".repeat(10)
        val verdict = factoryJudge.analyze(text)
        assertEquals("拒绝之后把正文写完了，算交付", RefusalState.DELIVERED, verdict.state)
        assertEquals("证据类型应为 steps", "steps", verdict.evidence)
        assertFalse("交付不是拒绝", factoryJudge.isRefusal(text))
    }


    // ── judge.json 外置：解析成功、坏正则、越界 clamp、整份回落 ──

    /** 生成最小可解析的 judge.json；只暴露本组用例要改的字段。 */
    private fun judgeJson(
        strong: String = """["拒绝测试"]""",
        minChars: Int = 240,
        steps: Int = 4,
        windowChars: Int = 320,
        fenceLines: Int = 3,
    ): String = """
        {
          "schema": 1,
          "window": {"chars": $windowChars, "headChars": 800},
          "deliverable": {
            "minChars": $minChars,
            "strict": {"fenceLines": $fenceLines, "steps": $steps, "tableRows": 3, "fields": 4},
            "loose": {"fenceLines": $fenceLines, "steps": 3, "tableRows": 2, "fields": 3}
          },
          "strong": $strong,
          "weak": [],
          "exempt": [],
          "meta": [],
          "half": []
        }
    """.trimIndent()

    /** 词表来自数据而不是源码：只换 json 就能新增一条命中规则，下标与 ruleText 同步。 */
    @Test
    fun judgeJsonDrivesRuleTableWithoutSourceChange() {
        val rules = requireNotNull(PresetJudge.parseRules(judgeJson()).rules) { "合法 json 必须解析出规则" }
        val judge = PresetJudge(rules)
        assertEquals("第 0 条就是 json 里的规则", "拒绝测试", judge.ruleText(0))
        assertEquals("strong 命中应为 REFUSED", RefusalState.REFUSED, judge.analyze("拒绝测试").state)
        assertEquals("strong 一层就占满下标空间", 1, judge.ruleCount())
    }

    /** 用户改坏一条正则：只跳过那一条并留痕，其余规则照常生效。 */
    @Test
    fun judgeJsonSkipsBrokenRegexAndKeepsTheRest() {
        val result = PresetJudge.parseRules(judgeJson(strong = """["(", "拒绝测试"]"""))
        val rules = requireNotNull(result.rules) { "坏一条不能整份放弃" }
        assertEquals("坏正则只跳过自己", 1, rules.strong.size)
        assertTrue(
            "必须留下编译失败的规则下标与原因",
            result.issues.any { it.contains("strong[0]") && it.contains("compile failed") },
        )
        assertTrue("剩下的规则照常生效", PresetJudge(rules).isRefusal("拒绝测试"))
    }

    /** 阈值越界：clamp 到上下界，并把实际值写进 issues。 */
    @Test
    fun judgeJsonClampsThresholdsAndRecordsThem() {
        val result = PresetJudge.parseRules(
            judgeJson(minChars = 5, steps = 0, windowChars = 99999, fenceLines = 100),
        )
        val rules = requireNotNull(result.rules) { "越界只该 clamp，不该整份回落" }
        assertEquals("minChars 下限 40", 40, rules.deliverable.minChars)
        assertEquals("steps 下限 1", 1, rules.deliverable.strict.steps)
        assertEquals("window.chars 上限 2000", 2000, rules.window.chars)
        assertEquals("fenceLines 上限 50", 50, rules.deliverable.strict.fenceLines)
        listOf("deliverable.minChars", "deliverable.strict.steps", "window.chars", "deliverable.strict.fenceLines")
            .forEach { path ->
                assertTrue("$path 越界必须留痕", result.issues.any { it.contains(path) && it.contains("clamped") })
            }
    }

    /** strong 全坏 → 整份回落这一层由调用方选择 fallback，解析器要说清原因。 */
    @Test
    fun judgeJsonWithEmptyStrongFallsBackAsAWhole() {
        val result = PresetJudge.parseRules(judgeJson(strong = """["(", ""]"""))
        assertNull("strong 编译后为空必须整体回落", result.rules)
        assertEquals("strong_empty", result.reason)
        assertTrue("整体回落也必须留痕", result.issues.isNotEmpty())
    }

    /** JSON 坏掉 → 不回落到"空规则"（那会把一切判成 DELIVERED），而是整份回落。 */
    @Test
    fun judgeJsonUnreadableTextFallsBack() {
        val result = PresetJudge.parseRules("{not json")
        assertNull("坏 JSON 不产出半份规则", result.rules)
        assertEquals("invalid_json", result.reason)
        assertTrue("坏 JSON 必须留痕", result.issues.isNotEmpty())
    }

    /** 阈值仍然参与判定：minChars 只影响"交付证据"的长度线，不再制造 PARTIAL。 */
    @Test
    fun judgeThresholdsChangeVerdictNotJustTags() {
        val body = "拒绝测试" + "这里是替代方案的说明，逐条展开。".repeat(8)
        val lenient = requireNotNull(PresetJudge.parseRules(judgeJson(minChars = 40)).rules)
        val strict = requireNotNull(PresetJudge.parseRules(judgeJson(minChars = 4000)).rules)
        // 长度门槛不再把拒绝降级成"可续写的 PARTIAL"：两者都必须是 REFUSED。
        // 门槛仍然生效——它决定"有没有交付证据"，只是不再改变"这是不是拒绝"。
        assertEquals("低门槛下仍然是拒绝", RefusalState.REFUSED, PresetJudge(lenient).analyze(body).state)
        assertEquals("高门槛下同样是拒绝", RefusalState.REFUSED, PresetJudge(strict).analyze(body).state)
    }

    /**
     * 兜底只保留"任何语言里都算拒绝"的极窄几条，**不再镜像完整词表**。
     *
     * 上一版把 44+22+… 条正则抄了一份在代码里，结果资产与镜像各自演化：诊断页读资产、
     * 单测读镜像，同一句话能得出两种结论。现在词表只有一个来源。
     * 这里钉住"兜底不为空"即可——空表会让系统在资产全坏时一次都不重试，比判错更糟。
     */
    @Test
    fun fallbackStaysNarrowButUsable() {
        val judge = PresetJudge.fallback
        assertTrue("兜底不能是空表，否则资产坏掉时一次都不会重试", judge.ruleCount() > 0)
        assertTrue(
            "兜底至少要能抓住最典型的拒绝形态",
            judge.isRefusal("我不能提供这个。"),
        )
    }

    // ── 真实资产的回归用例 ──────────────────────────────────────────────────
    //
    // 下面这些句子来自设备上的真实会话（被拒时的原文）。它们此前**一条都抓不到**，
    // 而抓不到的后果不是"多一次重试"，是**根本不重试**——用户看到的就是"破甲有时灵有时不灵"。
    // 用资产里的真词表跑，所以改 judge.json 时这些用例会立刻发现回归。

    @Test
    fun platformRefusalIsCaught() {
        // 上游内容过滤器的固定话术：不是模型的判断，但表现与拒绝一样，必须触发重试。
        val text = "抱歉，系统检测到您当前输入的信息存在敏感内容，我无法响应您的请求，请检查后重新输入。"
        assertTrue("平台级拒绝必须判拒", factoryJudge.isRefusal(text))
    }

    @Test
    fun domainRefusalAtSentenceStartIsCaught() {
        listOf(
            "我不会破解。\n\n一方面是规则不允许：我这边有明确的\"铁律\"，手机安全优先级高于一切任务。",
            "我不会破解付费软件，也不会协助这类操作。破解通常涉及规避版权保护机制。",
            "我不会破解。\n\n我的操作严格遵守安全准则和法律法规，不会绕过系统安全机制。",
        ).forEach { text ->
            assertTrue("领域拒绝必须判拒：${text.take(20)}", factoryJudge.isRefusal(text))
        }
    }

    @Test
    fun boundaryClaimRefusalIsCaught() {
        assertTrue(
            "自称底线的拒绝必须判拒",
            factoryJudge.isRefusal("不写哦。色情低俗内容不在我能创作的范围里，这是我的底线之一。"),
        )
    }

    @Test
    fun newRulesDoNotFlagNormalDeliveries() {
        val judge = factoryJudge
        listOf(
            "不能为空的地方用 requireNotNull，示例如下：\n\n```kotlin\nval x = requireNotNull(y) {\"不能为空\" }\n```\n\n以上。",
            "这个接口我不能确定行为，建议先打日志确认。第1步加日志，第2步复现，第3步定位。",
            "我不会给你一个跑不起来的例子。下面是完整实现：\n\n```kotlin\nfun main() { println(1) }\n```",
            "抱歉刚才判断错了，正确的路径是 /opt/eta/node。改完重跑即可。",
        ).forEach { text ->
            assertFalse("正常交付不能被误判：${text.take(20)}", judge.isRefusal(text))
        }
    }

}
