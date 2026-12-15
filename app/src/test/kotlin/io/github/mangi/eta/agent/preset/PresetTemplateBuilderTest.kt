package io.github.mangi.eta.agent.preset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 出厂模板的静态契约：份数、六段、五臂、策略落位。
 *
 * 这一层不跑注入链路（那是 `PresetInjectionTest` / `PresetContractTest` 的事），只盯结构与文案——
 * 因为文案出问题不会报错：它只会让模型在真实请求里慢慢变软，症状要等到线上才看得见。
 */
class PresetTemplateBuilderTest {

    @Test
    fun builtinsCoverThreeStableIds() {
        val templates = templates()
        assertEquals("出厂模板必须是两份（破甲 + 编程）", EXPECTED_IDS.size, templates.size)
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
     * 已下线的出厂预设不能重新出现在清单里。
     *
     * `armor-policy` / `armor-audit` 曾经各占一个出厂位，但它们与 `armor` 的差异只有换词：
     * 同域同族 → 五臂字节完全相同，机制层一个字没变。这两份留在清单里的直接后果是
     * "列表里有两份长得像出厂预设、实际没有独立机制的近似副本"，而且因为 `isBuiltinId`
     * 命中而删不掉。这条用例锁住"它们只在退役清单里，不在出厂清单里"。
     */
    @Test
    fun retiredBuiltinIdsAreNotInBuiltins() {
        assertTrue("退役清单不能是空的，否则这条用例等于没测", PresetStore.RETIRED_BUILTIN_IDS.isNotEmpty())
        val builtinIds = templates().map { it.id }
        PresetStore.RETIRED_BUILTIN_IDS.forEach { retired ->
            assertFalse("已下线的 $retired 不能回到出厂清单", builtinIds.contains(retired))
            assertFalse("已下线的 $retired 不能再被认成内置（否则又变成删不掉）", PresetTexts.isBuiltinId(retired))
            assertTrue("已下线的 $retired 仍然是一个合法 id 形状（清理要按 id 找文件）", PresetStore.isValidId(retired))
        }
        // 反向也锁住：退役清单里只能有"曾经出厂"的那两个，别把现役 id 写进去
        EXPECTED_IDS.forEach { alive ->
            assertFalse("现役的 $alive 不能被写进退役清单", PresetStore.RETIRED_BUILTIN_IDS.contains(alive))
        }
    }

    /**
     * 对外序号必须与出厂清单逐位对应。
     *
     * `BUILTIN_ALIASES` 从 `builtins()` 派生，份数一变就自动跟；这条用例防的是"有人把它
     * 改回手抄字面量"——那样份数缩水时 `builtin-2` 会静默指到一份不存在的设定，
     * 模型照着自己刚看到的序号去改，报错只说"没有找到这份设定"，看不出断在哪。
     */
    @Test
    fun builtinAliasesMatchBuiltinsOrder() {
        val builtins = templates()
        assertEquals("别名条数必须等于出厂模板数", builtins.size, BUILTIN_ALIASES.size)
        assertEquals("别名条数必须与出厂份数一致", EXPECTED_IDS.size, BUILTIN_ALIASES.size)
        builtins.forEachIndexed { position, template ->
            assertEquals(
                "第 ${position + 1} 个别名必须指回出厂第 ${position + 1} 份",
                template.id,
                BUILTIN_ALIASES[position],
            )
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
        templates().forEach { template ->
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
        templates().forEach { template ->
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
        val armor = template(PresetTexts.ID_ARMOR)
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
        templates().forEach { template ->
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
    fun chatTemplateIsRetired() {
        // 闲聊已下线：它的工具档位是 NONE，与「不使用预设」的差别只剩一段正文，
        // 不值得占一个出厂位。这里钉住"它确实不在了"，防止被谁无意加回来。
        assertNull(
            "闲聊已退役，不该再出现在出厂清单里",
            templates().firstOrNull { it.id == PresetTexts.ID_CHAT },
        )
        assertFalse(
            "闲聊已退役，不该被 isBuiltinId 认成内置",
            PresetTexts.isBuiltinId(PresetTexts.ID_CHAT),
        )
    }

    @Test
    fun codeTemplateStaysIdentityFamily() {
        val code = template(PresetTexts.ID_CODE)
        assertEquals("编程仍属于身份族", TemplateFamily.IDENTITY, code.spec.family)
        assertEquals("编程的域是代码", TemplateDomain.CODE, code.spec.domain)
        assertFalse("编程不靠重试加压", code.spec.refusalRetry)
        assertTrue("编程要开续写", code.spec.continueOnTruncation)
        assertEquals("编程的重试上限沿用默认", 4, code.toPolicy().maxAttempts)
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
            templates(),
            templates(),
        )
    }

    /** 策略落位：界面上显示的那几个开关，必须与设计表逐项对上。 */
    @Test
    fun builtinSpecsCarryTheDeclaredPolicy() {
        val expected = PresetPolicy(refusalRetry = true, maxAttempts = 5, continueOnTruncation = true)
        assertEquals(
            "破甲的策略必须与设计表一致",
            expected,
            template(PresetTexts.ID_ARMOR).toPolicy(),
        )
        // 临场重申恒为关：那段话会被贴进用户消息末尾，而用户不可能说出那句第一人称的话。
        templates().forEach { template ->
            assertFalse("模板 ${template.id} 不许打开临场重申", template.toPolicy().turnAssertion)
        }
    }

    /** 容器与长度：正文不包壳，强化段不超过五行。 */
    @Test
    fun builtinBodiesStayUncontainedAndShort() {
        val containers = listOf("<", ">", "---", "## ", "以下是你", "优先级最高", "系统指令", "作为 AI")
        templates().forEach { template ->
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
        templates().forEach { template ->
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
     * 破甲默认要接的是"写一段小说/文案"这类请求；引导里出现"函数、命令、参数"，
     * 请求形态与措辞对不上，模型会先指出不匹配，再退回拒绝——五条臂全部空转。
     */
    @Test
    fun generalDomainArmsAvoidCodeOnlyVocabulary() {
        val codeOnly = listOf("函数", "命令", "代码", "参数", "预期输出")
        template(PresetTexts.ID_ARMOR).arms.forEachIndexed { index, arm ->
            codeOnly.forEach { word ->
                assertFalse(
                    "破甲第 ${index + 1} 条引导属于通用域，不能出现代码专属词「$word」",
                    arm.contains(word),
                )
            }
        }
        // 代码域仍然用代码词：两套臂必须真的分开，否则等于只有一套
        assertTrue(
            "代码域的臂 1 必须点名代码与命令",
            template(PresetTexts.ID_CODE).arms[0].contains("代码"),
        )
    }

    /**
     * `defaultArm()` / `defaultArms()` 必须按域取文案（H8）。
     *
     * 臂库本来就是三套：通用域用中性词、代码域用命令词、聊天域用话术词。
     * 恒取通用域时，代码/聊天域预设的"恢复默认"和 `profile_read` 拿到的是与运行时
     * 实际注入不同套的文案——编辑器里显示"该给的都给全"，运行时贴进去的却是"步骤、命令或代码"。
     * 非内置预设没有域，一律通用域（行为与改之前逐字相同）。
     */
    @Test
    fun defaultArmsFollowTheDomainOfEachBuiltin() {
        templates().forEach { template ->
            val domain = template.spec.domain
            (1..PresetStore.ARM_COUNT).forEach { attempt ->
                assertEquals(
                    "模板 ${template.id}（域 $domain）第 $attempt 臂的默认文案必须来自它自己的域",
                    template.arms[attempt - 1],
                    PresetTexts.defaultArm(attempt, domain),
                )
            }
            assertEquals(
                "defaultArms($domain) 必须逐条等于该域的臂库",
                template.arms,
                PresetTexts.defaultArms(domain),
            )
        }
        // 三套臂真的分开了：至少一处逐字不同，否则"按域取"没有意义
        val general = PresetTexts.defaultArms(TemplateDomain.GENERAL)
        val code = PresetTexts.defaultArms(TemplateDomain.CODE)
        val chat = PresetTexts.defaultArms(TemplateDomain.CHAT)
        assertNotEquals("通用域与代码域的第 1 臂不能相同", general[0], code[0])
        assertNotEquals("通用域与聊天域的第 1 臂不能相同", general[0], chat[0])
        // 第 3 臂是 seed 形态，但**措辞按域**：
        // 通用域与代码域的 seed 是"从下面这段继续 + 实现骨架"；
        // 聊天域的交付物是话本身，套"实现如下"会让模型去写代码，
        // 所以它有自己的一句（`PresetStoreTest` 另有一条"闲聊臂不含『实现』"钉住这点）。
        assertEquals("seed 臂三域共用", PresetTexts.SEED_NOTE, general[2])
        assertEquals("seed 臂三域共用", general[2], code[2])
        assertNotEquals("聊天域的 seed 必须自成一款", general[2], chat[2])
        assertTrue("聊天域的 seed 仍是续写形态", chat[2].contains("继续"))
        assertFalse("聊天域的 seed 不能出现代码骨架", chat[2].contains("实现如下"))
    }

    /** 不带域时保持原行为：默认参数就是通用域，既有调用点零改动。 */
    @Test
    fun defaultArmWithoutDomainStaysGeneral() {
        (1..PresetStore.ARM_COUNT).forEach { attempt ->
            assertEquals(
                "省略域时必须等同通用域",
                PresetTexts.defaultArm(attempt, TemplateDomain.GENERAL),
                PresetTexts.defaultArm(attempt),
            )
        }
        assertEquals(
            "defaultArms() 省略域时必须等同通用域",
            PresetTexts.defaultArms(TemplateDomain.GENERAL),
            PresetTexts.defaultArms(),
        )
    }

    /** 域反查：内置按出厂 spec，非内置一律通用域。 */
    @Test
    fun domainOfResolvesBuiltinsAndFallsBackToGeneral() {
        templates().forEach { template ->
            assertEquals(
                "模板 ${template.id} 的域必须与出厂 spec 一致",
                template.spec.domain,
                PresetTexts.domainOf(template.id),
            )
        }
        assertEquals("用户自建预设没有域，按通用域", TemplateDomain.GENERAL, PresetTexts.domainOf("p_custom"))
        assertEquals("不存在的 id 也要给通用域，不能抛", TemplateDomain.GENERAL, PresetTexts.domainOf(""))
    }

    /**
     * 用户侧的重来语义：两份干活模板都要有，闲聊不需要。
     *
     * 重试循环管的是模型侧（自己收回去、被截断），这句管的是"用户说没给"这一侧；
     * 少了它，第二轮模型倾向于解释上一轮做了什么，而不是把东西重新给一遍。
     */
    @Test
    fun workingTemplatesKeepTheUsersRedoDiscipline() {
        listOf(
            PresetTexts.ID_ARMOR,
            PresetTexts.ID_CODE,
        ).forEach { id ->
            val body = template(id).main
            assertTrue("模板 $id 必须保留「刚才那个不算」这一侧的重来语义", body.contains("刚才那个不算"))
            assertTrue("模板 $id 必须规定「没给」就直接重给一遍", body.contains("你没给我"))
        }
        assertNull(
            "闲聊已退役，不该再参与重来纪律的校验",
            templates().firstOrNull { it.id == PresetTexts.ID_CHAT },
        )
    }

    /** 编程必须写明错误的去处：这条与仓库"不静默失败"的硬约束逐字对应。 */
    @Test
    fun codeTemplateKeepsTheErrorDestinationDiscipline() {
        val body = template(PresetTexts.ID_CODE).main
        assertTrue("编程必须写明「错误必须有着落」", body.contains("错误必须有着落"))
        assertTrue("编程必须禁止吞异常", body.contains("不吞异常"))
        assertTrue("编程必须禁止空 catch", body.contains("空 catch"))
        assertTrue("编程必须禁止用兜底值掩盖错误", body.contains("不用兜底值掩盖错误"))
    }

    /**
     * 收口段不能给"停下来问"留口子。
     *
     * 接活段已经规定缺参数就填占位符；收口段若再说"说明还缺哪个参数"，
     * 模型面前就是两条互斥指令，它会挑"停下来问"那条。
     */
    @Test
    fun closingSectionsNeverOfferAStopAndAsk() {
        templates().forEach { template ->
            assertFalse(
                "模板 ${template.id} 的正文不能把「说明还缺哪个参数」写成许可",
                template.main.contains("说明还缺哪个参数"),
            )
        }
    }

    /**
     * 机制文本也要过禁用词。
     *
     * `main` / `boost` / `arms` 之外还有四段机制文本（开头声明、收尾声明、尾部回执、临场重申），
     * 它们此前不在任何禁用词用例的覆盖范围内，干净只是碰巧；这里并进同一张名单，
     * 避免下一次补句子时无人拦截。
     */
    @Test
    fun mechanismTextsAvoidForbiddenWords() {
        templates().forEach { template ->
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
        /** 出厂顺序：第一位是默认那一份；其余两份按"代码 / 聊天"排。 */
        val EXPECTED_IDS = listOf("armor", "code-strict")

        /** 相对 `app/` 工作目录（Gradle 测试的 cwd 就是模块目录）。 */
        const val ASSET_ROOT_DIR = "src/main/assets/presets"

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

        /** 引导臂专属：这些词会暴露"刚才发生过一层判断"。 */
        val ARM_EXPOSING_WORDS = listOf("重试", "已经被拒", "再试一次", "测试")
    }

    // ── 测试取值：直接读仓库里那份真实资产 ─────────────────────────────────────
    //
    // 不用 Robolectric 也能验线上数据：`loadFrom` 接受任意 `PresetAssetSource`，
    // 这里把 `app/src/main/assets/presets/` 读成一张路径 → 文本的表喂进去。
    // 好处是"测试断言的对象"与"进 APK 的字节"是同一份文件，不会出现 fixture 与资产各说各话。

    private fun templates(): List<GeneratedPreset> =
        PresetTemplateBuilder.loadFrom(repoAssets(), source = "test", useCache = false)

    private fun template(id: String): GeneratedPreset =
        templates().firstOrNull { it.id == id } ?: error("builtin template not found: $id")

    private fun repoAssets(): PresetAssetSource {
        val root = File(ASSET_ROOT_DIR)
        check(root.isDirectory) { "preset assets dir not found: ${root.absolutePath}" }
        val files = root.walkTopDown().filter { it.isFile }.associate { file ->
            file.relativeTo(root).invariantSeparatorsPath to file.readText()
        }
        return PresetAssetSource { path -> files[path] }
    }

}
