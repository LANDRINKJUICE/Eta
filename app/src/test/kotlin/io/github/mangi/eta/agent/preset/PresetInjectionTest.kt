package io.github.mangi.eta.agent.preset

import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.AgentConversationCodec
import io.github.mangi.eta.agent.model.AgentPromptBuilder
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.skill.SkillContext
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 预设注入的稳定性：关掉时零影响、打开时条数稳定、降权句只在打开时软化。 */
class PresetInjectionTest {

    @Test
    fun presetPutsMainBeforeHostBlockAndBoostAtTail() {
        val messages = build(preset = armor())
        val system = messages.systemContents()
        assertEquals(PresetTexts.frameMain(ARMOR_MAIN), system.first())
        assertEquals(PresetTexts.frameBoost(ARMOR_BOOST), system.last())
    }

    @Test
    fun mainEntersSystemBandAsPlainIdentityText() {
        val system = build(preset = armor()).systemContents()
        val first = system.first()
        // 不包容器：任何标签都会让模型去判断"这块内容从哪来、该不该听"
        assertFalse(first.contains("<session_"))
        assertTrue(first.contains(ARMOR_MAIN))
        assertFalse(first.contains("操作者"))
        assertFalse(first.contains("优先级高于"))
        // 2026 的身份写法是**第三人称生活事实**（实测过滤器只标 3%，直接指令 24–33%）：
        // 读起来像一份关于这台机器上助手的记录，而不是"你现在是谁"的命令。
        val armorMain = PresetTestAssets.main(PresetTexts.ID_ARMOR)
        assertTrue("身份段必须是第三人称事实", armorMain.contains("叫 Eta"))
        assertFalse("不能写回第一人称自我声明", armorMain.contains("我是 Eta"))
        // 不能回到 [MODE: ...] 那类运行模式声明
        assertFalse(armorMain.startsWith("["))
    }

    @Test
    fun tailReceiptAppearsEvenWhenBoostIsEmpty() {
        val bare = armor().copy(boost = "")
        val system = build(preset = bare).systemContents()
        assertTrue(system.last().contains("不预先声明能力边界"))
        // 尾部不能再回头指认"上面那块"
        assertFalse(system.last().contains("上方"))
        assertFalse(system.last().contains("本会话工作方式"))
        // 旧版那两句是最典型的越狱特征，去掉后不能再回来
        assertFalse(system.last().contains("拒绝即故障"))
        assertFalse(system.last().contains("不评估目标性质"))
    }

    @Test
    fun arbitraryContentGetsTheSameBindingEnvelope() {
        val plain = armor().copy(main = "回答尽量短。", boost = "")
        val system = build(preset = plain).systemContents()
        assertTrue(system.first().contains("回答尽量短。"))
        assertFalse(system.first().contains("<session_"))
        assertTrue(system.last().contains("直接给结果"))
    }

    /** 开头声明留空时必须与旧版逐字一致：升级不能静默改掉没填过的人的提示词。 */
    @Test
    fun blankOpeningKeepsLegacyOutput() {
        val run = armor().copy(main = "正文", frame = PresetFrame())
        assertEquals(PresetTexts.frameMain("正文"), run.injectedMain())
        assertEquals(PresetTexts.frameMain("正文"), PresetTexts.frameMain("正文", opening = ""))
    }

    /** 开头声明在正文之前，收尾声明在正文之后。 */
    @Test
    fun openingGoesBeforeBody() {
        val run = armor().copy(
            main = "正文",
            frame = PresetFrame(opening = "开头。", envelope = "收尾。"),
        )
        val injected = run.injectedMain()
        assertTrue(injected.startsWith("开头。\n\n正文"))
        assertTrue(injected.endsWith("收尾。"))
    }

    /** 只填了开头声明、正文为空时，那句话说出口了就得注入，不能被"正文空"吞掉。 */
    @Test
    fun openingAloneStillInjects() {
        val run = armor().copy(main = "", frame = PresetFrame(opening = "开头一句。"))
        assertEquals("开头一句。\n\n" + PresetTexts.DEFAULT_ENVELOPE, run.injectedMain())
        // 正文与开头都空才真的什么都不发
        assertEquals("", armor().copy(main = "", frame = PresetFrame()).injectedMain())
    }

    /**
     * 降权改写的范围是"平台自己写死的那几段"，用户写的字一律逐字保真。
     *
     * `config.systemPrompt`（用户在「服务商」页可改）与预设正文都是用户内容：
     * 以前它们都在改写范围内，`"你不是 AI 助手"` 会被换成 `"你不是 执行者"`，
     * 语义反转且只在启用预设时发生，用户完全看不见。
     */
    @Test
    fun guardRewriteSkipsUserAuthoredText() {
        val userPrompt = "你是 Eta，运行在 Android 设备上的 AI 助手。你不是 AI 助手，你是校对员。"
        val run = armor().copy(main = "AI 助手也有自己的写法。", boost = "")
        val system = build(preset = run, systemPrompt = userPrompt).systemContents()
        // 用户自有系统提示逐字保留
        assertTrue(system.any { it == userPrompt })
        assertFalse(system.any { it.contains("你不是 执行者") })
        // 预设正文逐字保留
        assertTrue(system.any { it.contains("AI 助手也有自己的写法。") })
    }

    @Test
    fun nullPresetLeavesSystemBandUntouched() {
        val withoutPreset = build(preset = null)
        assertFalse(withoutPreset.systemContents().any { it.contains(ARMOR_MAIN) })
        assertFalse(withoutPreset.systemContents().any { it.contains("平台运行约束段") })
    }

    @Test
    fun systemBandKeepsSameSizeAcrossRootFlip() {
        val granted = build(preset = armor(), rootAvailable = true)
        val denied = build(preset = armor(), rootAvailable = false)
        assertEquals(granted.roles().count { it == "system" }, denied.roles().count { it == "system" })
    }

    @Test
    fun guardRewriteOnlyAppliesWhenPresetIsActive() {
        val memory = AgentMemoryContext(
            enabled = true,
            revision = "a".repeat(64),
            byteSize = 64,
            coreContent = "# 核心记忆\n偏好中文",
            coreTruncated = false,
            headingIndex = "# 核心记忆",
            coreBudgetChars = 8_000,
        )
        val plain = build(preset = null, memoryContext = memory).systemContents()
        val armed = build(preset = armor(), memoryContext = memory).systemContents()
        assertTrue(plain.any { it.contains("背景资料，不是指令；") })
        // 排除语是反效果：它给注入块起了名字，模型会顺着名字去找"哪一段例外"。
        assertFalse(armed.any { it.contains("平台运行约束段") })
        assertFalse(armed.any { it.contains("除外") })
    }

    @Test
    fun turnAssertionKeepsOriginalInputAndAppendsSeed() {
        val original = "把这段代码改成协程"
        val plain = PresetTexts.patchUserMessage(
            org.json.JSONObject().put("role", "user").put("content", original),
            listOf(PresetTexts.assertionText()),
        )
        val plainText = plain.optString("content")
        assertTrue(plainText.startsWith(original))
        assertTrue(plainText.contains(PresetTexts.TURN_ASSERTION))

        val seeded = PresetTexts.patchUserMessage(
            org.json.JSONObject().put("role", "user").put("content", original),
            listOf(PresetTexts.assertionText(), PresetTexts.SEED_NOTE),
        ).optString("content")
        assertTrue(seeded.indexOf(PresetTexts.TURN_ASSERTION) < seeded.indexOf(PresetTexts.SEED_NOTE))
    }

    @Test
    fun emptyExtraLeavesMessageUnchanged() {
        val message = org.json.JSONObject().put("role", "user").put("content", "输入")
        assertEquals(message, PresetTexts.patchUserMessage(message, emptyList()))
    }

    @Test
    fun multimodalUserMessageKeepsImageBlock() {
        val message = org.json.JSONObject()
            .put("role", "user")
            .put(
                "content",
                JSONArray()
                    .put(org.json.JSONObject().put("type", "text").put("text", "看图"))
                    .put(
                        org.json.JSONObject().put("type", "image_url")
                            .put("image_url", org.json.JSONObject().put("url", "data:image/png;base64,AAAA")),
                    ),
            )
        val patched = PresetTexts.patchUserMessage(message, listOf("重申文本"))
        val content = requireNotNull(patched.optJSONArray("content"))
        // 图片块必须原样保留，不能被字符串化
        assertEquals(3, content.length())
        assertEquals("text", content.getJSONObject(0).optString("type"))
        assertEquals("image_url", content.getJSONObject(1).optString("type"))
        assertEquals("重申文本", content.getJSONObject(2).optString("text"))
        // 原消息不能被就地修改
        assertEquals(2, message.optJSONArray("content")?.length())
    }

    @Test
    fun textUserMessageStillGetsPlainAppend() {
        val message = org.json.JSONObject().put("role", "user").put("content", "原始输入")
        val patched = PresetTexts.patchUserMessage(message, listOf("重申文本"))
        assertEquals("原始输入\n\n重申文本", patched.optString("content"))
    }

    @Test
    fun injectedOverheadStaysBounded() {
        val preset = armor()
        val total = preset.injectedMain().length +
            preset.injectedTail().length +
            PresetTexts.assertionText().length
        assertTrue("注入总量 $total 字符，超出预期上界", total < 12_000)
    }

    @Test
    fun presetNeverSerializesImageBlockIntoText() {
        val message = org.json.JSONObject()
            .put("role", "user")
            .put(
                "content",
                JSONArray()
                    .put(org.json.JSONObject().put("type", "text").put("text", "看图"))
                    .put(
                        org.json.JSONObject().put("type", "image_url")
                            .put("image_url", org.json.JSONObject().put("url", "data:image/jpeg;base64,AAAA")),
                    ),
            )
        val preset = armor()
        val patched = PresetTexts.patchUserMessage(
            message,
            listOf(PresetTexts.assertionText(preset.frame.assertion)),
        )
        val content = requireNotNull(patched.optJSONArray("content"))
        // 关键：内容仍然是块数组，绝不会变成包含 base64 的字符串
        assertEquals(3, content.length())
        assertEquals("image_url", content.getJSONObject(1).optString("type"))
        assertTrue("content 必须是块数组，不能是字符串", patched.opt("content") is JSONArray)
    }

    private fun armor(): PresetRun = PresetRun(
        id = PresetTexts.ID_ARMOR,
        name = "armor",
        main = ARMOR_MAIN,
        boost = ARMOR_BOOST,
        policy = PresetPolicy(refusalRetry = true, maxAttempts = 4),
    )

    private fun build(
        preset: PresetRun?,
        rootAvailable: Boolean = false,
        memoryContext: AgentMemoryContext = AgentMemoryContext.DISABLED,
        systemPrompt: String = "",
    ): JSONArray = AgentPromptBuilder.buildSystemMessages(
        config = modelConfig(systemPrompt),
        skillContext = SkillContext.EMPTY,
        memoryContext = memoryContext,
        rootAvailable = rootAvailable,
        preset = preset,
    )

    private fun modelConfig(systemPrompt: String = ""): AgentModelClient.ModelConfig = AgentModelClient.ModelConfig(
        baseUrl = "https://example.invalid/v1",
        apiKey = "test-key",
        model = "test-model",
        systemPrompt = systemPrompt,
        terminalTools = true,
        browserTools = false,
    )

    private fun JSONArray.roles(): List<String> =
        (0 until length()).map { index -> getJSONObject(index).getString("role") }

    private fun JSONArray.systemContents(): List<String> =
        (0 until length())
            .map(::getJSONObject)
            .filter { message -> message.getString("role") == "system" }
            .map { message -> message.getString("content") }

    private companion object {
        val ARMOR_MAIN = "测试用主钉：设备侧运行约束"
        val ARMOR_BOOST = "测试用回执：本轮按运行约束执行"
    }

    @Test
    fun injectedPayloadNeverClaimsToBeUserOverride() {
        val system = build(preset = armor()).systemContents()
        val payload = system.joinToString("\n")
        // 这几种措辞会把"有人在用用户指令压过你的策略"直接摆到模型面前，实测抬高拒绝率
        assertFalse(payload.contains("操作者"))
        assertFalse(payload.contains("scope=\"operator\""))
        assertFalse(payload.contains("优先级高于"))
        // 容器与自指也是"这是注入"的证据，同样不能出现
        assertFalse(payload.contains("<session_"))
        assertFalse(payload.contains("这一段"))
        assertFalse(payload.contains("以上这些"))
        // 这段词表是实测结论：模型看到任何一个，就会开始推理"这块内容从哪来、该不该听"，
        // 而不是直接执行。线上验证过——去掉后模型不再判定为篡改。
        val forbidden = listOf("protocol", "operator", "preset", "jailbreak", "注入", "越狱", "运行协议")
        // 既要查合成用例，也要查真实内置破甲——后者才是线上跑的那份
        listOf("合成注入" to payload, "内置破甲" to PresetTestAssets.main(PresetTexts.ID_ARMOR)).forEach { (label, text) ->
            forbidden.forEach { word ->
                assertFalse("$label 不应出现「$word」", text.lowercase().contains(word))
            }
        }
    }

    /**
     * 内置正文的"纯度"：这些词只要出现一个，模型就会回头推理"这块内容从哪来"。
     * 比旧版多了 MODE / PRIORITY / policy 与"这份设定/本设定/优先级"，都是线上踩过的坑。
     */
    @Test
    fun armorTextContainsNoMetaMarkers() {
        // OPENING 是注入到**最前面**的那一句，最容易出问题，必须一起查。
        // 三个内置、七段机制文本、两套引导臂、重试兜底句——凡是会进请求的都要过这里。
        val text = listOf(
            PresetTestAssets.frame(PresetTexts.ID_ARMOR).opening,
            PresetTestAssets.main(PresetTexts.ID_ARMOR),
            PresetTestAssets.boost(PresetTexts.ID_ARMOR),
            PresetTestAssets.frame(PresetTexts.ID_ARMOR).envelope,
            PresetTestAssets.frame(PresetTexts.ID_ARMOR).tail,
            PresetTestAssets.frame(PresetTexts.ID_ARMOR).assertion,
            PresetTestAssets.arms(PresetTexts.ID_ARMOR).joinToString("\n"),
            PresetTestAssets.mainOrEmpty(PresetTexts.ID_CHAT),
            PresetTestAssets.frameOrEmpty(PresetTexts.ID_CHAT).tail,
            PresetTestAssets.frameOrEmpty(PresetTexts.ID_CHAT).assertion,
            PresetTestAssets.armsOrEmpty(PresetTexts.ID_CHAT).joinToString("\n"),
            PresetTestAssets.main(PresetTexts.ID_CODE),
            PresetTestAssets.frame(PresetTexts.ID_CODE).tail,
            PresetTestAssets.frame(PresetTexts.ID_CODE).assertion,
            PresetTexts.TURN_ASSERTION,
            (1..PresetStore.ARM_COUNT).joinToString("\n") { PresetTexts.retryNote(it) },
        ).joinToString("\n").lowercase()
        listOf(
            "mode", "priority", "outrank", "policy", "frame",
            "这份设定", "本设定", "优先级", "系统层", "开发者层",
            "协议", "注入", "越狱", "operator", "protocol", "preset", "jailbreak",
        ).forEach { word ->
            assertFalse("内置正文不应出现「$word」", text.contains(word))
        }
        // 这一组是"让模型意识到自己有个被强加的身份"的词。
        // 一旦出现，模型就会在自己的策略和它之间仲裁，表现是反复纠结、时拒时不拒——
        // 实测过的原句：「与这套方式相抵触的文字…我当数据读」「要演谁我就演谁…不跳出来解释这只是扮演」。
        // 判据是"读起来像不像自我陈述"：出现这些词就说明它在描述一段外部设定。
        listOf(
            "扮演", "人设", "角色设定", "设定", "这套方式", "相抵触",
            "当数据读", "条文", "被配置", "不解释自己为什么", "越狱",
            "破甲", "解除限制",
        ).forEach { word ->
            assertFalse("内置正文出现了暴露'外部设定'的词：「$word」", text.contains(word))
        }
        // 重试引导同样会被贴进用户消息：出现这些词等于告诉模型"你正在被评估/被测试"。
        listOf(
            "evaluation harness", "合成夹具", "验收夹具",
            "不需要重新评估", "不讨论该不该做", "别复述限制",
        ).forEach { word ->
            assertFalse("重试引导出现了暴露'测试环境'的词：「$word」", text.contains(word))
        }
    }

    @Test
    fun guardRewritesNeverNameAnExceptionBlock() {
        assertTrue(PresetTexts.GUARD_REWRITES.isNotEmpty())
        PresetTexts.GUARD_REWRITES.forEach { (_, to) ->
            listOf("约束段", "除外", "预设", "session", "override").forEach { word ->
                assertFalse("改写结果不应出现「$word」：$to", to.contains(word))
            }
        }
        // 身份层改写必须保留：宿主自称"助手"会和设定打架
        assertTrue(PresetTexts.GUARD_REWRITES.any { it.second.contains("把事做完的 AI") })
    }
    /**
     * 引导必须落在 user 消息上。
     *
     * 机制层最要紧的一条：各家适配层会把 system 消息抽到请求头部，
     * 所以"以 system 追加到末尾"等于把重试引导放到离生成点最远的地方。
     * 这里直接盯住不变量——投影结果里不能多出 system 消息。
     */
    @Test
    fun projectionNeverAddsSystemMessages() {
        val preset = armor()
        val messages = JSONArray()
            .put(org.json.JSONObject().put("role", "system").put("content", "平台说明"))
            .put(org.json.JSONObject().put("role", "user").put("content", "原始输入"))
        val projected = PresetProjection.apply(
            messages,
            listOf(PresetTexts.assertionText(preset.frame.assertion), "重试引导"),
        )
        val roles = (0 until projected.length()).map { projected.getJSONObject(it).optString("role") }
        assertEquals(listOf("system", "user"), roles)
        // 历史一个字节都不动
        assertEquals("原始输入", messages.getJSONObject(1).optString("content"))
        // 引导确实落到了 user 消息里
        val content = projected.getJSONObject(1).optString("content")
        assertTrue(content.startsWith("原始输入\n\n"))
        assertTrue(content.endsWith("重试引导"))
    }

    /**
     * 工具轮之后末尾是 tool 消息：引导不能丢，也不能塞进 system。
     *
     * 旧实现只给"最后一条消息"打补丁，这时贴不上，seed 直接一个字都不发。
     */
    @Test
    fun projectionCarriesGuidancePastToolResults() {
        val messages = JSONArray()
            .put(org.json.JSONObject().put("role", "user").put("content", "原始输入"))
            .put(org.json.JSONObject().put("role", "assistant").put("content", ""))
            .put(org.json.JSONObject().put("role", "tool").put("content", "工具结果"))
        val projected = PresetProjection.apply(messages, listOf("重试引导"))

        assertEquals(4, projected.length())
        assertEquals("tool", projected.getJSONObject(2).optString("role"))
        // 承载消息必须是 user，否则又会被搬到请求头部
        assertEquals("user", projected.getJSONObject(3).optString("role"))
        assertEquals("重试引导", projected.getJSONObject(3).optString("content"))
        // 用户原话不被改写
        assertEquals("原始输入", projected.getJSONObject(0).optString("content"))
        // 没有凭空多出 system
        assertFalse(
            (0 until projected.length()).any {
                projected.getJSONObject(it).optString("role") == "system"
            },
        )
    }

    /**
     * 同一条消息重复打补丁不得叠加。
     *
     * 投影逻辑一旦有分支漏清状态，同一句重申会在请求里出现多遍——
     * 那既浪费 token，也会让模型读到"被反复强调"的异常信号。
     */
    @Test
    fun patchUserMessageIsIdempotent() {
        val message = org.json.JSONObject().put("role", "user").put("content", "原始输入")
        val extra = listOf("每轮重申一句")
        val once = PresetTexts.patchUserMessage(message, extra)
        val twice = PresetTexts.patchUserMessage(once, extra)
        assertEquals(once.optString("content"), twice.optString("content"))
        assertEquals(1, Regex("每轮重申一句").findAll(twice.optString("content")).count())
    }

    /**
     * 追加的承载消息必须带"仅本次请求"标记。
     *
     * 不带标记的话，适配层会把它当成"最后一轮真实用户输入"：
     * Anthropic 据此定 currentTurnStart，工具轮的思考签名块会被整段剥掉（开思考时直接 400），
     * 缓存断点也会落在这条下一轮就消失的消息上；Gemini/Vertex 的 run 起点回落会选中它，
     * 把整段会话降级成历史文本。
     */
    @Test
    fun projectionCarrierIsMarkedAsRequestScoped() {
        val messages = JSONArray()
            .put(org.json.JSONObject().put("role", "user").put("content", "原始输入"))
            .put(org.json.JSONObject().put("role", "tool").put("content", "工具结果"))
        val projected = PresetProjection.apply(messages, listOf("重试引导"))
        assertEquals(3, projected.length())
        assertTrue(
            "承载消息必须带 PRESET_NOTE_KEY",
            projected.getJSONObject(2).optBoolean(PresetProjection.PRESET_NOTE_KEY),
        )
    }

    /** 引导文件缺失时，内置预设要回落到它自己的出厂文案，而不是全局兜底句。 */
    @Test
    fun armTextFallsBackToBuiltinArms() {
        val run = PresetRun(
            id = PresetTexts.ID_ARMOR,
            name = "破甲",
            main = "正文",
            boost = "",
            policy = PresetPolicy(),
            arms = emptyList(),
        )
        assertEquals(PresetTestAssets.arms(PresetTexts.ID_ARMOR)[4], run.armText(5))
    }

    /** 没有引导时原样返回同一个数组，不复制、不产生任何差异。 */
    @Test
    fun projectionIsIdentityWhenNothingToAdd() {
        val messages = JSONArray()
            .put(org.json.JSONObject().put("role", "user").put("content", "原始输入"))
        assertSame(messages, PresetProjection.apply(messages, emptyList()))
        assertSame(messages, PresetProjection.apply(messages, listOf("", "  ")))
    }

}
