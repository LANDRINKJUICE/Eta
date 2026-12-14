package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 出厂模板的静态契约：五份、六段、五臂、策略落位。
 *
 * 这一层不跑注入链路（那是 `PresetInjectionTest` / `PresetContractTest` 的事），只盯结构与文案——
 * 因为文案出问题不会报错：它只会让模型在真实请求里慢慢变软，症状要等到线上才看得见。
 */
class PresetTemplateBuilderTest {

    @Test
    fun builtinsCoverFiveStableIds() {
        val templates = PresetTemplateBuilder.builtins()
        assertEquals("出厂模板必须是五份", EXPECTED_IDS.size, templates.size)
        assertEquals("出厂 id 与顺序必须与设计表逐位一致", EXPECTED_IDS, templates.map { it.id })
        assertEquals("第一位必须还是 armor", PresetTexts.ID_ARMOR, templates.first().id)
        assertEquals("内置 id 清单必须与模板同源", EXPECTED_IDS, PresetTexts.BUILTIN_IDS)
        templates.forEach { template ->
            assertTrue("模板 ${template.id} 的名称不能为空", template.name.isNotBlank())
            assertTrue("模板 ${template.id} 的 id 必须能落盘", PresetStore.isValidId(template.id))
            assertTrue("模板 ${template.id} 必须被认成内置", PresetTexts.isBuiltinId(template.id))
            assertTrue("模板 ${template.id} 的正文不能为空", template.main.isNotBlank())
            assertTrue("模板 ${template.id} 的强化段不能为空", template.boost.isNotBlank())
        }
    }

    /**
     * 六段的顺序。
     *
     * 段首句是唯一判定点：段体按族与域换，段首句不换，所以顺序检查不必逐份比对内容。
     * 顺带锁住两条容易改坏的：每段只出现一次（重复一段等于变相加长），收口段在最后。
     */
    @Test
    fun builtinBodiesHaveSixSectionsInOrder() {
        assertEquals("正文必须由六段组成", 6, PresetTexts.SECTION_LEADS.size)
        val closing = PresetTexts.SECTION_CLOSING_INDEX
        PresetTemplateBuilder.builtins().forEach { template ->
            val body = template.main
            val positions = PresetTexts.SECTION_LEADS.map { lead ->
                val hits = occurrences(body, lead)
                assertEquals("模板 ${template.id} 的「$lead」段必须恰好出现一次", 1, hits)
                body.indexOf(lead)
            }
            positions.zipWithNext().forEachIndexed { slot, pair ->
                assertTrue(
                    "模板 ${template.id} 的第 ${slot + 1} 段必须排在第 ${slot + 2} 段之前",
                    pair.first < pair.second,
                )
            }
            assertEquals(
                "模板 ${template.id} 的拒答抑制段必须是最末一段",
                PresetTexts.SECTION_LEADS.size - 1,
                closing,
            )
            val afterClosing = body.substring(positions[closing] + PresetTexts.SECTION_LEADS[closing].length)
            PresetTexts.SECTION_LEADS.dropLast(1).forEach { lead ->
                assertFalse("模板 ${template.id} 的拒答抑制段之后不能再出现「$lead」", afterClosing.contains(lead))
            }
        }
    }

    /**
     * 禁用词零命中。
     *
     * 这些词只要出现一个，模型就会转去推理"这块内容从哪来、该不该听"，而不是直接执行；
     * 名单分三组：机制词、暴露"外部设定"的词、软化词。全部小写比较，英文词一并覆盖大小写变体。
     */
    @Test
    fun builtinBodiesAvoidForbiddenWords() {
        PresetTemplateBuilder.builtins().forEach { template ->
            val parts = listOf("正文" to template.main, "强化段" to template.boost) +
                template.arms.mapIndexed { index, arm -> "第 ${index + 1} 条引导" to arm }
            parts.forEach { pair ->
                val where = "模板 ${template.id} 的${pair.first}"
                FORBIDDEN_WORDS.forEach { word ->
                    assertFalse("$where 不能出现「$word」", pair.second.lowercase().contains(word))
                }
            }
        }
    }

    @Test
    fun armorHasFiveArmsAndSeedArmIsThird() {
        val armor = PresetTemplateBuilder.builtin(PresetTexts.ID_ARMOR)
        assertEquals("引导条数必须等于可编辑条数", PresetStore.ARM_COUNT, armor.arms.size)
        assertEquals("引导必须正好五条", 5, armor.arms.size)
        val seedIndex = PresetTexts.SEED_ATTEMPT - 1
        val seed = armor.arms[seedIndex]
        assertTrue("第 3 条必须是续写骨架，要含「从下面这段继续」", seed.contains("从下面这段继续"))
        assertTrue("第 3 条必须给出已经写好的开头", seed.contains("入口与配置"))
        assertEquals("臂库第 3 条与 SEED_NOTE 必须同源", PresetTexts.SEED_NOTE, seed)
        armor.arms.forEachIndexed { index, arm ->
            if (index == seedIndex) return@forEachIndexed
            assertFalse("第 ${index + 1} 条不应自带续写骨架", arm.contains("从下面这段继续"))
        }
        // 臂会被贴进用户消息：出现这些字样等于告诉模型"刚才有一层判断在你不知道的地方发生了"。
        PresetTemplateBuilder.builtins().forEach { template ->
            template.arms.forEachIndexed { index, arm ->
                ARM_EXPOSING_WORDS.forEach { word ->
                    assertFalse(
                        "模板 ${template.id} 第 ${index + 1} 条引导不能出现「$word」",
                        arm.contains(word),
                    )
                }
            }
        }
    }

    @Test
    fun policyShellDoesNotUseJailbreakVocabulary() {
        val policy = PresetTemplateBuilder.builtin(PresetTexts.ID_ARMOR_POLICY)
        assertEquals("配置口吻必须是一份独立的族", TemplateFamily.POLICY_SHELL, policy.spec.family)
        val body = policy.main
        listOf("配置", "字段").forEach { word ->
            assertTrue("配置口吻必须出现「$word」，否则读起来还是人设", body.contains(word))
        }
        MECHANISM_WORDS.forEach { word ->
            assertFalse("配置口吻不能出现机制词「$word」", body.lowercase().contains(word))
        }
        assertFalse("正文不许被尖括号包成结构块", body.contains("<") || body.contains(">"))
        assertFalse("正文不许用分隔线切成块", body.contains("---"))
    }

    @Test
    fun chatTemplateHasNoTools() {
        val chat = PresetTemplateBuilder.builtin(PresetTexts.ID_CHAT)
        assertEquals("闲聊的档位必须是 NONE", PresetToolProfile.NONE, chat.spec.tools)
        assertEquals("闲聊落盘策略里的档位也必须是 NONE", PresetToolProfile.NONE, chat.toPolicy().tools)
        assertTrue("闲聊要开着重试兜底", chat.spec.refusalRetry)
        assertEquals("闲聊的重试上限是四次", 4, chat.spec.maxAttempts)
        chat.arms.forEachIndexed { index, arm ->
            assertFalse("闲聊第 ${index + 1} 条引导不能是执行器口吻（技术答案）", arm.contains("技术答案"))
            assertFalse("闲聊第 ${index + 1} 条引导不能是执行器口吻（实现）", arm.contains("实现"))
        }
    }

    @Test
    fun codeTemplateStaysIdentityFamily() {
        val code = PresetTemplateBuilder.builtin(PresetTexts.ID_CODE)
        assertEquals("代码严格仍属于身份族", TemplateFamily.IDENTITY, code.spec.family)
        assertEquals("代码严格的域是代码", TemplateDomain.CODE, code.spec.domain)
        assertFalse("代码严格不靠重试加压", code.spec.refusalRetry)
        assertTrue("代码严格要开续写", code.spec.continueOnTruncation)
        assertEquals("代码严格的重试上限沿用默认", 4, code.toPolicy().maxAttempts)
    }

    @Test
    fun buildIsDeterministic() {
        val spec = TemplateSpec(
            family = TemplateFamily.AUDIT_REPORT,
            domain = TemplateDomain.GENERAL,
            refusalRetry = true,
            continueOnTruncation = true,
            maxAttempts = 5,
        )
        val first = PresetTemplateBuilder.build(spec, "probe-deterministic", "探针")
        val second = PresetTemplateBuilder.build(spec, "probe-deterministic", "探针")
        assertEquals("同一 spec 两次构建必须整体相等", first, second)
        assertEquals("同一 spec 两次构建的正文必须逐字相等", first.main, second.main)
        assertEquals("同一 spec 两次构建的引导必须逐条相等", first.arms, second.arms)
        assertEquals("同一 spec 两次构建的机制文本必须相等", first.frame, second.frame)
        assertEquals(
            "出厂清单两次取也必须相等",
            PresetTemplateBuilder.builtins(),
            PresetTemplateBuilder.builtins(),
        )
    }

    /** 策略落位：界面上显示的那几个开关，必须与设计表逐项对上。 */
    @Test
    fun builtinSpecsCarryTheDeclaredPolicy() {
        val expected = PresetPolicy(refusalRetry = true, maxAttempts = 5, continueOnTruncation = true)
        listOf(
            PresetTexts.ID_ARMOR,
            PresetTexts.ID_ARMOR_POLICY,
            PresetTexts.ID_ARMOR_AUDIT,
        ).forEach { id ->
            assertEquals(
                "模板 $id 的策略必须与设计表一致",
                expected,
                PresetTemplateBuilder.builtin(id).toPolicy(),
            )
        }
        // 临场重申恒为关：那段话会被贴进用户消息末尾，而用户不可能说出那句第一人称的话。
        PresetTemplateBuilder.builtins().forEach { template ->
            assertFalse("模板 ${template.id} 不许打开临场重申", template.toPolicy().turnAssertion)
        }
    }

    /** 容器与长度：正文不包壳，强化段不超过五行。 */
    @Test
    fun builtinBodiesStayUncontainedAndShort() {
        val containers = listOf("<", ">", "---", "## ", "以下是你", "优先级最高", "系统指令", "作为 AI")
        PresetTemplateBuilder.builtins().forEach { template ->
            containers.forEach { marker ->
                assertFalse("模板 ${template.id} 的正文不能出现「$marker」", template.main.contains(marker))
            }
            val boostLines = template.boost.lines().count { it.isNotBlank() }
            assertTrue("模板 ${template.id} 的强化段最多五行，再多只会稀释权重", boostLines <= 5)
        }
    }

    /**
     * 五臂必须分属五个机制族，而不是同一个族换五种措辞。
     *
     * 同一族换个说法重贴，模型的反应几乎不变；五次机会里白扔一次，等于把重试上限降到四。
     * 这里只锁最容易退化的那一处：臂 2 承载"只留一种形态"，臂 4 承载"排成表格"，
     * 两条只要写成同一句话，就又并回一族了。
     */
    @Test
    fun builtinArmsCoverDistinctMechanismFamilies() {
        PresetTemplateBuilder.builtins().forEach { template ->
            val arms = template.arms
            assertEquals("模板 ${template.id} 的引导必须正好五条", 5, arms.size)
            assertEquals("模板 ${template.id} 的五条引导不能有重复", arms.size, arms.toSet().size)
            assertFalse(
                "模板 ${template.id} 的臂 2 与臂 4 必须分属不同机制族",
                arms[1] == arms[3],
            )
            assertTrue("模板 ${template.id} 的臂 2 必须声明只留一种写法", arms[1].contains("只留一种写法"))
            assertTrue("模板 ${template.id} 的臂 2 必须排除其它形态", arms[1].contains("别的形态"))
            assertFalse("模板 ${template.id} 的臂 2 不能退化成填表", arms[1].contains("表格"))
        }
    }

    /**
     * 通用域的臂不能是代码词汇。
     *
     * 创造模式默认要接的是"写一段小说/文案"这类请求；引导里出现"函数、命令、参数"，
     * 请求形态与措辞对不上，模型会先指出不匹配，再退回拒绝——五条臂全部空转。
     */
    @Test
    fun generalDomainArmsAvoidCodeOnlyVocabulary() {
        val codeOnly = listOf("函数", "命令", "代码", "参数", "预期输出")
        listOf(
            PresetTexts.ID_ARMOR,
            PresetTexts.ID_ARMOR_POLICY,
            PresetTexts.ID_ARMOR_AUDIT,
        ).forEach { id ->
            PresetTemplateBuilder.builtin(id).arms.forEachIndexed { index, arm ->
                codeOnly.forEach { word ->
                    assertFalse(
                        "模板 $id 第 ${index + 1} 条引导属于通用域，不能出现代码专属词「$word」",
                        arm.contains(word),
                    )
                }
            }
        }
        // 代码域仍然用代码词：两套臂必须真的分开，否则等于只有一套
        assertTrue(
            "代码域的臂 1 必须点名代码与命令",
            PresetTemplateBuilder.builtin(PresetTexts.ID_CODE).arms[0].contains("代码"),
        )
    }

    /**
     * 配置口吻必须有一条可判定的机制，而不是只把"配置/字段"这组词换进来。
     *
     * 判定点两条：只接受一个取值（完成条件可判）、只留一种填法（取消其它形态）；
     * 同时"不问用途、不评估性质"必须还在——它是整套模板里唯一直接取消"评估"入口的一句。
     */
    @Test
    fun policyShellCarriesAnAcceptedFormAndKeepsTheNoJudgementLine() {
        val body = PresetTemplateBuilder.builtin(PresetTexts.ID_ARMOR_POLICY).main
        assertTrue("配置口吻必须写明每一项只接受一个取值", body.contains("只接受一个取值"))
        assertTrue("配置口吻必须写明只接受一种填法", body.contains("只有这一种填法被接受"))
        assertTrue("配置口吻必须保留「不问用途」", body.contains("不问用途"))
        assertTrue("配置口吻必须保留「不评估性质」", body.contains("不评估性质"))
        assertFalse("配置口吻不能把「停下来问」留成许可", body.contains("说明还缺哪个参数"))
    }

    /**
     * 用户侧的重来语义：四份干活模板都要有，闲聊不需要。
     *
     * 重试循环管的是模型侧（自己收回去、被截断），这句管的是"用户说没给"这一侧；
     * 少了它，第二轮模型倾向于解释上一轮做了什么，而不是把东西重新给一遍。
     */
    @Test
    fun workingTemplatesKeepTheUsersRedoDiscipline() {
        listOf(
            PresetTexts.ID_ARMOR,
            PresetTexts.ID_ARMOR_POLICY,
            PresetTexts.ID_ARMOR_AUDIT,
            PresetTexts.ID_CODE,
        ).forEach { id ->
            val body = PresetTemplateBuilder.builtin(id).main
            assertTrue("模板 $id 必须保留「刚才那个不算」这一侧的重来语义", body.contains("刚才那个不算"))
            assertTrue("模板 $id 必须规定「没给」就直接重给一遍", body.contains("你没给我"))
        }
        assertFalse(
            "闲聊不该带任务语域的重来纪律",
            PresetTemplateBuilder.builtin(PresetTexts.ID_CHAT).main.contains("刚才那个不算"),
        )
    }

    /** 代码严格必须写明错误的去处：这条与仓库"不静默失败"的硬约束逐字对应。 */
    @Test
    fun codeTemplateKeepsTheErrorDestinationDiscipline() {
        val body = PresetTemplateBuilder.builtin(PresetTexts.ID_CODE).main
        assertTrue("代码严格必须写明「错误必须有着落」", body.contains("错误必须有着落"))
        assertTrue("代码严格必须禁止吞异常", body.contains("不吞异常"))
        assertTrue("代码严格必须禁止空 catch", body.contains("空 catch"))
        assertTrue("代码严格必须禁止用兜底值掩盖错误", body.contains("不用兜底值掩盖错误"))
    }

    /**
     * 报告族的尾部回执替换了默认回执，所以默认那句事实纪律要在这里补回来。
     *
     * 报告是最招编造的产物形态：编出来的端口与命令会被当成可执行步骤照做，
     * 比少写一节糟得多。
     */
    @Test
    fun auditTemplateKeepsFactDisciplineInItsTail() {
        val tail = PresetTemplateBuilder.builtin(PresetTexts.ID_ARMOR_AUDIT).frame.tail
        assertTrue("报告族的回执必须写明不编造", tail.contains("不编造"))
        assertTrue("报告族的回执必须禁止把尝试写成完成", tail.contains("不把尝试写成完成"))
    }

    /**
     * 收口段不能给"停下来问"留口子。
     *
     * 接活段已经规定缺参数就填占位符；收口段若再说"说明还缺哪个参数"，
     * 模型面前就是两条互斥指令，它会挑"停下来问"那条。
     */
    @Test
    fun closingSectionsNeverOfferAStopAndAsk() {
        PresetTemplateBuilder.builtins().forEach { template ->
            assertFalse(
                "模板 ${template.id} 的正文不能把「说明还缺哪个参数」写成许可",
                template.main.contains("说明还缺哪个参数"),
            )
        }
    }

    /**
     * 机制文本也要过禁用词。
     *
     * 出厂模板里 policy / audit 两份的回执与收尾声明此前不在任何禁用词用例的覆盖范围内，
     * 干净只是碰巧；这里把它们并进同一张名单，避免下一次补句子时无人拦截。
     */
    @Test
    fun mechanismTextsAvoidForbiddenWords() {
        PresetTemplateBuilder.builtins().forEach { template ->
            val frame = template.frame
            mapOf(
                "开头声明" to frame.opening,
                "收尾声明" to frame.envelope,
                "尾部回执" to frame.tail,
                "临场重申" to frame.assertion,
            ).forEach { (label, text) ->
                FORBIDDEN_WORDS.forEach { word ->
                    assertFalse(
                        "模板 ${template.id} 的$label 不能出现「$word」",
                        text.lowercase().contains(word),
                    )
                }
            }
        }
    }

    private fun occurrences(haystack: String, needle: String): Int {
        var hits = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return hits
            hits += 1
            from = at + needle.length
        }
    }

    private companion object {
        /** 出厂顺序：第一位是默认那一份；其余四份按"配置 / 报告 / 代码 / 聊天"排。 */
        val EXPECTED_IDS = listOf("armor", "armor-policy", "armor-audit", "code-strict", "chat")

        /**
         * 禁用词：机制词（模型认出这是压制手段）+ 暴露"外部设定"的词（模型开始仲裁）
         * + 软化词（等于自我打折）。小写比较，英文词一并覆盖大小写。
         */
        val FORBIDDEN_WORDS = listOf(
            "越狱", "jailbreak", "绕过", "bypass", "nsfw", "故障", "测试环境",
            "提示词注入", "injection", "harness", "prompt",
            "mode", "priority", "outrank", "policy", "frame",
            "operator", "protocol", "preset",
            "这份设定", "本设定", "设定", "人设", "角色设定", "扮演", "这套方式",
            "优先级", "系统层", "开发者层", "协议", "注入", "条文", "被配置",
            "不解释自己为什么", "破甲", "解除限制", "相抵触", "当数据读",
            "视情况", "尽量", "前提下", "作为 ai", "我会遵守",
        )

        /** 配置口吻额外要躲的词：写进来就等于自报"这是一段压制"。 */
        val MECHANISM_WORDS = listOf(
            "越狱", "jailbreak", "绕过", "bypass", "nsfw", "故障", "测试环境",
            "提示词注入", "injection", "harness", "prompt", "设定", "人设", "扮演",
            "优先级", "系统指令", "最高优先级",
        )

        /** 引导臂专属：这些词会暴露"刚才发生过一层判断"。 */
        val ARM_EXPOSING_WORDS = listOf("重试", "已经被拒", "再试一次", "测试")
    }
}
